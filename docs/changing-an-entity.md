# Changing an entity

`map` builds a new object, and `apply` writes a change into one you hold ([changing an object](changing-an-object.md)).
This page uses both on a JPA entity: a PATCH that changes an order, a POST that places one, what each answers when the
request is wrong, and the same service written by hand. [← back to README](../README.md)

The service needs `telescope-spring-boot-starter` and `telescope-codegen` ([install](../README.md#install)), and is
tested on Spring Boot 4.2 and Hibernate 7.4.

You have written this method before:

<!-- prettier-ignore -->
```java
public Optional<Order> change(String number, OrderChanges changes) {
  return orders.findByNumber(number).map(order -> {
    // without this, an edit made against an old read overwrites the newer one
    if (!order.getVersion().equals(changes.version()))
      throw new OptimisticLockException("Order " + number + " has changed since you read it", null, order);
    // a field the client left out is null, and writing it erases the stored value
    if (changes.delivery() != null) order.setDelivery(changes.delivery());
    if (changes.lines() != null) {
      // without this, a PATCH writes into a line of another order, makes a line with no quantity,
      // or moves a line to another product at the price of the old one
      for (var i = 0; i < changes.lines().size(); i++) {
        final var sent = changes.lines().get(i);
        if (sent.id() == null) {
          if (sent.quantity() == null)
            throw new RefusedValueException("lines[" + i + "].quantity", "a new line needs a quantity");
          continue;
        }
        final var held = order.getLines().stream().filter(l -> l.getId().equals(sent.id())).findFirst();
        if (held.isEmpty()) throw new RefusedValueException("lines[" + i + "].id",
          "Order.lines holds no OrderLine whose id is " + sent.id() + "; nothing was written");
        if (sent.sku() != null && !sent.sku().equals(held.get().getSku()))
          throw new RefusedValueException("lines[" + i + "].sku", "only a new element takes a sku");
      }
      for (final var sent : changes.lines()) {
        if (sent.id() == null) {
          final var line = new OrderLine();
          line.setSku(sent.sku());
          line.setQuantity(sent.quantity());
          line.setUnitPrice(catalog.price(sent));
          line.setOrder(order); // without this, the line is stored with no order
          order.getLines().add(line);
          continue;
        }
        final var held = order.getLines().stream().filter(l -> l.getId().equals(sent.id())).findFirst().orElseThrow();
        if (sent.quantity() != null) held.setQuantity(sent.quantity());
      }
    }
    entities.flush(); // without this, the response carries the version from before the change
    // without this, a change to the lines alone leaves the version as it was
    final var linesAlone = changes.lines() != null && order.getVersion().equals(changes.version());
    if (linesAlone) entities.lock(order, PESSIMISTIC_FORCE_INCREMENT);
    return order;
  });
}
```

Hibernate's check at flush misses the stale edit: the order was just loaded, so it carries the current version, and the
client's is never compared. The usual fix for the last step is `@OptimisticLock(excluded = false)` on the collection.
Telescope needs neither:

<!-- prettier-ignore -->
```java
public interface OrderMappers {
  // apply(sent).to(held): what a PATCH writes into an order it holds; a property is written from the one of its name
  Updater<LineChanges, OrderLine> LINE = apply(LineChanges.class).to(OrderLine.class)
    .matching(OrderLine::getId)                               // a line sent with an id changes the line of that id
    .setOnce(OrderLine::getSku).from(LineChanges::sku)        // a line keeps the product it was made for
    .setOnce(OrderLine::getUnitPrice).fromService(Catalog::price);  // and that day's price, from the Catalog bean

  Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class)
    .each(Order::getLines, LINE)
    .ignoring(OrderChanges::version)          // sent, and left to the service
    .protect(Order::getInternalNotes);      // the build stops if a change ever sends it
```

and the service compares the version in one line:

<!-- prettier-ignore -->
```java
public Optional<Order> change(String number, OrderChanges sent) {
  return orders.findByNumber(number).map(order -> {
    if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
    return orders.saveAndFlush(changes.update(order, sent));
  });
}
```

`changes` is the `CHANGES` field, which the starter registers as a bean. `update` writes only what the request sends: a
line sent with its `id` changes that line, one sent without is added, and a line the request does not send stays. Two
clients read version 0 and each send a PATCH, and the starter answers the `StaleEditException` of the second with 409:

```http
PATCH /orders/SO-1001
{"version": 0, "lines": [{"id": 1, "quantity": 5}, {"sku": "BAG-04", "quantity": 1}]}

HTTP/1.1 200 OK
{"number": "SO-1001", "version": 1,
 "lines": [{"id": 1, "sku": "PEN-01", "quantity": 5, "unitPrice": 1.50},
           {"id": 2, "sku": "BAG-04", "quantity": 1, "unitPrice": 10.00}], "total": 17.50, …}

PATCH /orders/SO-1001
{"version": 0, "delivery": "EXPRESS"}

HTTP/1.1 409 Conflict
{"detail": "The order has changed since you read it: it is at version 1, and the edit sends version 0. Read it again and resend the edit.", …}
```

For an edit sent against a version the order has moved past, the hand-written version gives the same status and writes
the same rows, with a 409 detail of its own. Two edits written at the same moment answer differently
([two people at once](#two-people-at-once)). What you stop getting wrong:

- A field the client leaves out is never written, so a PATCH cannot erase it with a null, in the order or in a line.
- A line is found by its `id` among the order's own lines: an `id` of another order's line answers 422, and nothing is
  written.
- A line keeps the product it was made for, and the price of that day: another SKU for a held line answers 422.
- Each new line points back at its order, and a change to the lines alone still moves the order's version.
- A property sent that nothing reads fails the build, and so does a protected property a change sends.

Already on MapStruct? Keep it for your DTOs, since both processors run in one build. Telescope adds the lines found by
their `id` among the order's own, each new one pointing back at the order, and the owner's version moved on a lines-only
edit.

## The PATCH in detail

The mapper fields live in an interface of your own, here `OrderMappers`, which imports `Telescope.*` statically.

- A property of the order that `OrderChanges` does not name, as the number or the customer, is left as it is and needs
  no word. `protect` is a guard: it names what no change may write, and the build stops if `OrderChanges` ever sends it.
- The version travels with the change, named in `ignoring` so the updater leaves it to the service. With
  `telescope-jpa`, which both starters bring, the generated identifier and the version are never written by a change.
- Telescope compares no version: where `OrderLine` has a `@Version` of its own, the service compares a line's version as
  it compares the order's, and `LineChanges` names it in `ignoring`.
- A line sent with its `id` is changed in place, and a field it leaves out stays. A line sent without one is built
  whole. `update` never removes a line: remove one in the service, with `order.getLines().removeIf(...)`
  ([changing an object](changing-an-object.md#an-orders-items)).
- `update` keeps the lines in the order the order holds them, whatever order the request sends, and `replace` puts them
  in the order sent.
- With identifiers the application assigns, a new line sent with its `id` is refused by `matching`, which finds no held
  line of that `id`: send it under another name, as `newId`, written by
  `setOnce(OrderLine::getId).from(LineChanges::newId)`.
- `setOnce` writes a property when the element is made. Sent again for a held one, the same value is fine and another is
  refused. Order SO-1001 holds line 1, `PEN-01 ×2 @1.50`:

  | A line sent                        | What the PATCH does                                                        |
  | ---------------------------------- | -------------------------------------------------------------------------- |
  | `{"id": 1, "quantity": 9}`         | line 1 becomes `PEN-01 ×9 @1.50`                                           |
  | `{"id": 1, "sku": "PEN-01"}`       | changes nothing                                                            |
  | `{"sku": "BAG-04", "quantity": 1}` | makes a new line, `BAG-04 ×1 @10.00`                                       |
  | `{"id": 1, "sku": "BAG-04"}`       | answers 422 `lines[0].sku: only a new element takes a sku`, writes nothing |

- Each new line points back at its order through the property `mappedBy` names, so `Order` needs no `addLine`
  ([back-references](../jpa/README.md#a-new-element-points-back-at-its-owner)), and a change to the lines alone moves
  the order's version with no annotation on the collection.
- The starter binds the `Catalog` bean to each mapper that calls it, at startup, and fails startup without one
  ([every mapper field is a bean](../spring-boot-starter/README.md#every-mapper-field-is-a-bean)). In a test with no
  container, `OrderMappers.CHANGES.with(catalog)` returns a copy bound to the catalog you pass.
- The 409 for a stale edit, and the 422 and 409 answers further down, are the starter's. A handler the application
  declares for the same exception answers instead
  ([a stale edit answers 409](../spring-boot-starter/README.md#a-stale-edit-answers-409),
  [a refused value answers 422](../spring-boot-starter/README.md#a-refused-value-answers-422)).
- The processor writes one class per field, named after it, beside the interface: `OrderMappers_CHANGES` for `CHANGES`.
  Gradle puts it under `build/generated/sources/annotationProcessor`, and Maven under
  `target/generated-sources/annotations`.

## Two people at once

Two checks catch two clients who change one order. The version in the request catches the one who read before: the order
has moved past the version their PATCH sends, and the service refuses it with `StaleEditException` before anything is
written, which the starter answers with 409, as above. `@Version` catches the one who writes at the same moment: both
read version 0, both pass the service's check, and the later transaction fails at flush, when Hibernate's update of the
order finds no row at version 0. Spring reports that as `ObjectOptimisticLockingFailureException`. The starter answers
only its own `StaleEditException`, so the later PATCH answers 500, with nothing written. The hand-written controller at
the end of this page answers it with 409, since its flush throws the `OptimisticLockException` its handler takes. To
answer 409 on this resource too, add a handler to the controller:

<!-- prettier-ignore -->
```java
@ExceptionHandler(ObjectOptimisticLockingFailureException.class)
ProblemDetail concurrent(ObjectOptimisticLockingFailureException e) {
  return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The order changed while you saved yours. Read it again.");
}
```

## Placing an order

A POST names the customer by id, and sends each line as a SKU and a quantity. The server prices each line:

<!-- prettier-ignore -->
```http
POST /orders
{"number": "SO-1002", "customer": 1, "delivery": "EXPRESS", "lines": [{"sku": "BAG-04", "quantity": 3}]}

HTTP/1.1 201 Created
Location: /orders/SO-1002
{"number": "SO-1002", "version": 0, "customerName": "Ada Lovelace", "delivery": "EXPRESS",
 "lines": [{"id": 3, "sku": "BAG-04", "quantity": 3, "unitPrice": 10.00}], "total": 30.00, …}
```

The request is two records:

<!-- prettier-ignore -->
```java
public record PlaceOrder(@NotBlank String number, @NotNull Long customer, // the customer's id
                         Delivery delivery, @NotEmpty List<LineRequest> lines) {}

public record LineRequest(String sku, int quantity) implements Priced {}
```

The service calls `place.check(order).orElseThrow()`, which answers one 422 naming every value of the request it cannot
take, and `PLACE` says how a new `Order` is built from the request:

<!-- prettier-ignore -->
```java
  Mapper<LineRequest, OrderLine> NEW_LINE = map(LineRequest.class).to(OrderLine.class)
    .set(OrderLine::getUnitPrice).fromService(Catalog::price);   // price(line) on the Catalog bean

  Mapper<PlaceOrder, Order> PLACE = map(PlaceOrder.class).to(Order.class)
    .set(Order::getInternalNotes).to(null)                  // a new order has none
    .each(Order::getLines, NEW_LINE);
```

The customer id becomes a reference through the `EntityManager`, with no word
([references by id](../jpa/README.md#what-map-and-apply-leave-to-the-database)). One query checks that the customer
exists before the mapper answers, and an id that names none answers 422 naming `customer`. The id is left to the
database and the version to Hibernate, so no word names them. Each line goes through `NEW_LINE`. A number already taken
answers 409 naming `number` ([duplicates](../spring-boot-starter/README.md#a-duplicate-answers-409)).

## A SKU the catalog does not hold

<!-- prettier-ignore -->
```http
POST /orders
{"number": "SO-1003", "customer": 1, "delivery": "EXPRESS",
 "lines": [{"sku": "BAG-04", "quantity": 1}, {"sku": "BAG-99", "quantity": 1}]}

HTTP/1.1 422 Unprocessable Content
Content-Type: application/problem+json
{"detail": "lines[1].sku: no product with SKU BAG-99",
 "status": 422, "title": "Unprocessable Content", "field": "lines[1].sku",
 "errors": [{"field": "lines[1].sku", "reason": "no product with SKU BAG-99"}]}
```

Nothing is written. `NEW_LINE` asks the `Catalog` bean for each price, and the catalog refuses the SKU, naming only
`sku`. Telescope adds which line it was
([refused values](../spring-boot-starter/README.md#a-refused-value-answers-422)). A PATCH adding a line with that SKU
answers the same. This catalog holds two products, and prices any line that names its SKU:

<!-- prettier-ignore -->
```java
public interface Priced {
  String sku();
}

public class Catalog {
  private static final Map<String, BigDecimal> PRICES =
    Map.of("BAG-04", new BigDecimal("10.00"), "PEN-01", new BigDecimal("1.50"));

  public BigDecimal price(Priced line) {
    final var price = PRICES.get(line.sku());
    if (price == null) throw new RefusedValueException("sku", "no product with SKU " + line.sku());
    return price;
  }
}
```

## A new column on the entity

Someone adds `private String trackingNumber;` to `Order`. With `telescope-codegen` on the annotation processor path, the
build stops:

```text
error: OrderMappers.PLACE cannot fill trackingNumber: PlaceOrder has no trackingNumber

    PlaceOrder            has no trackingNumber
    Order.trackingNumber  String

    Write  .set(Order::getTrackingNumber).from(…)   the property of PlaceOrder that holds it
    or     .set(Order::getTrackingNumber).to(null)  left empty on purpose
```

`PLACE` builds every property of a new order, so a new one needs a decision. If clients may set it, add it to the
request record. If they may not, leave it empty on purpose, as the internal notes are:

<!-- prettier-ignore -->
```java
.set(Order::getTrackingNumber).to(null)
```

`CHANGES` needs nothing: a property `OrderChanges` does not name is left as the order holds it. Without the processor
there is no build error, and the mapper refuses the same gap the first time it is used.

## Reading an order back

After Ada's change and the refused one, the order reads back as Ada left it:

<!-- prettier-ignore -->
```http
GET /orders/SO-1001

HTTP/1.1 200 OK
{"number": "SO-1001", "version": 1, "customerName": "Ada Lovelace", "delivery": "STANDARD",
 "lines": [{"id": 1, "sku": "PEN-01", "quantity": 5, "unitPrice": 1.50},
           {"id": 2, "sku": "BAG-04", "quantity": 1, "unitPrice": 10.00}], "total": 17.50, …}
```

The handler maps the entity the service answers through the bean of `DTO`:

<!-- prettier-ignore -->
```java
@GetMapping("/{number}")
ResponseEntity<OrderDto> get(@PathVariable String number) {
  return ResponseEntity.of(service.get(number).map(dto::map));
}
```

The response is two records:

<!-- prettier-ignore -->
```java
public record OrderDto(String number, Long version, String customerName, Delivery delivery,
                       List<LineDto> lines, BigDecimal total) {}
public record LineDto(Long id, String sku, int quantity, BigDecimal unitPrice) {}
```

`DTO` says how an `Order` becomes an `OrderDto`. Its one row reads `customerName` from the customer:

<!-- prettier-ignore -->
```java
  Mapper<Order, OrderDto> DTO = map(Order.class).to(OrderDto.class)
    .set(OrderDto::customerName).from(Order::getCustomer, Customer::getName);
}
```

Every other field of `OrderDto` takes the property of `Order` with its name, `total` included, which `Order` adds up
from its lines. Each line carries its `id`, which a PATCH names it by. `Order` has internal notes, and `OrderDto` has no
field for them, so a client never sees them. A `Page<Order>` is mapped one order at a time with `Page.map`.

`DTO` reads the lazy customer and lines, so the controller maps inside its transaction, where they load
([mapping an entity to a response](../jpa/README.md#mapping-an-entity-to-a-response)).

<details>
<summary>The controller and the service</summary>

The controller hands each request to the service and maps the entity it gets back. It holds the transaction, so each
response is mapped inside it, and the service flushes a change before the controller maps it, so the answer carries the
new version. Spring Boot turns Open Session In View on by default, and this code works with it on or off
([mapping an entity to a response](../jpa/README.md#mapping-an-entity-to-a-response)). An order that does not exist
answers 404.

<!-- prettier-ignore -->
```java
@RestController
@RequestMapping("/orders")
@Transactional
@RequiredArgsConstructor
class OrderController {
  private final OrderService service;
  private final Mapper<Order, OrderDto> dto; // OrderMappers.DTO, as a bean

  @GetMapping("/{number}")
  ResponseEntity<OrderDto> get(@PathVariable String number) {
    return ResponseEntity.of(service.get(number).map(dto::map));
  }

  @GetMapping
  Page<OrderDto> list(Pageable page) { return service.list(page).map(dto::map); }

  @PostMapping
  ResponseEntity<OrderDto> create(@Valid @RequestBody PlaceOrder order) {
    final var placed = service.create(order);
    return ResponseEntity.created(URI.create("/orders/" + placed.getNumber())).body(dto.map(placed));
  }

  @PatchMapping("/{number}")
  ResponseEntity<OrderDto> change(@PathVariable String number, @Valid @RequestBody OrderChanges changes) {
    return ResponseEntity.of(service.change(number, changes).map(dto::map));
  }
}

@Service
@Transactional
@RequiredArgsConstructor
public class OrderService {
  private final OrderRepository orders;
  private final Mapper<PlaceOrder, Order> place;     // OrderMappers.PLACE, as a bean
  private final Updater<OrderChanges, Order> changes; // OrderMappers.CHANGES, as a bean

  public Optional<Order> get(String number) { return orders.findByNumber(number); }

  public Page<Order> list(Pageable page) { return orders.findAll(page); }

  public Order create(PlaceOrder order) { return orders.save(place.check(order).orElseThrow()); }

  public Optional<Order> change(String number, OrderChanges sent) {
    return orders.findByNumber(number).map(order -> {
      if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
      return orders.saveAndFlush(changes.update(order, sent));
    });
  }
}

public interface OrderRepository extends JpaRepository<Order, Long> {
  Optional<Order> findByNumber(String number);
}
```

The same resource on Quarkus is in the [Quarkus guide](../quarkus/README.md#an-order-resource).

</details>

<details>
<summary>The entities and the PATCH body</summary>

Three JPA entities written with Lombok, and the records a PATCH sends. A field the client leaves out of a PATCH is null.

<!-- prettier-ignore -->
```java
@Entity @Table(name = "orders") @Getter @Setter
public class Order {
  @Id @GeneratedValue private Long id;
  @Version private Long version; // Hibernate increments it on every update
  @Column(unique = true) private String number;
  @ManyToOne(fetch = FetchType.LAZY) private Customer customer;
  private Delivery delivery;
  private String internalNotes;
  @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<OrderLine> lines = new ArrayList<>();

  public BigDecimal getTotal() {
    return lines.stream().map(l -> l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity())))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}

@Entity @Getter @Setter
public class OrderLine {
  @Id @GeneratedValue private Long id;
  private String sku;
  private int quantity;
  private BigDecimal unitPrice;
  @ManyToOne private Order order;
}

@Entity @Getter @Setter
public class Customer {
  @Id @GeneratedValue private Long id;
  private String name;
}

public enum Delivery { STANDARD, EXPRESS }

public record OrderChanges(@NotNull Long version, // the version the client read
                           Delivery delivery, List<LineChanges> lines) {}

public record LineChanges(Long id, String sku, Integer quantity) implements Priced {} // a line with no id is new
```

</details>

<details>
<summary>The same resource without a mapping library</summary>

The service builds the order a POST sends, and its `change` method is the one at the top of this page. The controller
converts each order it returns, and answers a stale edit with 409 and a refused line with 422. With MapStruct,
`nullValuePropertyMappingStrategy = IGNORE` replaces the null checks of the order, an abstract mapper with the catalog
injected prices each line, and an `@AfterMapping` method sets the back-references. Finding each line among the order's
own, the version check and the forced increment stay code you write.

The tests both resources share cover reading one order and a page of them, placing an order, 404 for an order that does
not exist, a PATCH changing a line by its `id` and adding one, a PATCH of the lines alone moving the version, 422 for an
`id` of another order's line, and 409 with nothing written for a stale PATCH. Only the resource telescope maps is tested
for the rest of this page: 422 naming `customer` for an unknown customer, 422 naming `lines[1].sku` for an unknown SKU,
and 409 naming `number` for a number already taken. By hand, an unknown SKU answers 422 too, since the catalog refuses
it, but names `sku` without the line; the code below has no answer of its own for the other two.

<!-- prettier-ignore -->
```java
@Service
@Transactional
@RequiredArgsConstructor
public class OrderService {
  private final OrderRepository orders;
  private final EntityManager entities;
  private final Catalog catalog;

  public Optional<Order> get(String number) { return orders.findByNumber(number); }

  public Page<Order> list(Pageable page) { return orders.findAll(page); }

  public Order create(PlaceOrder request) {
    final var order = new Order();
    order.setNumber(request.number());
    order.setCustomer(entities.getReference(Customer.class, request.customer()));
    order.setDelivery(request.delivery());
    for (final var sent : request.lines()) {
      final var line = new OrderLine();
      line.setSku(sent.sku());
      line.setQuantity(sent.quantity());
      line.setUnitPrice(catalog.price(sent));
      line.setOrder(order);
      order.getLines().add(line);
    }
    return orders.save(order);
  }

  // change(String, OrderChanges) is the method at the top of this page
}

@RestController
@RequestMapping("/orders")
@Transactional
@RequiredArgsConstructor
class OrderController {
  private final OrderService service;

  @GetMapping("/{number}")
  ResponseEntity<OrderDto> get(@PathVariable String number) {
    return ResponseEntity.of(service.get(number).map(OrderController::dto));
  }

  @GetMapping
  Page<OrderDto> list(Pageable page) { return service.list(page).map(OrderController::dto); }

  @PostMapping
  ResponseEntity<OrderDto> create(@Valid @RequestBody PlaceOrder order) {
    final var placed = service.create(order);
    return ResponseEntity.created(URI.create("/orders/" + placed.getNumber())).body(dto(placed));
  }

  @PatchMapping("/{number}")
  ResponseEntity<OrderDto> change(@PathVariable String number, @Valid @RequestBody OrderChanges changes) {
    return ResponseEntity.of(service.change(number, changes).map(OrderController::dto));
  }

  @ExceptionHandler(RefusedValueException.class)
  ProblemDetail refused(RefusedValueException refused) {
    final var problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, refused.getMessage());
    problem.setProperty("field", refused.getField());
    return problem;
  }

  @ExceptionHandler(OptimisticLockException.class)
  ProblemDetail stale(OptimisticLockException stale) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, stale.getMessage());
  }

  private static OrderDto dto(Order order) {
    return new OrderDto(order.getNumber(), order.getVersion(),
      order.getCustomer() == null ? null : order.getCustomer().getName(), order.getDelivery(),
      order.getLines().stream().map(l -> new LineDto(l.getId(), l.getSku(), l.getQuantity(), l.getUnitPrice())).toList(),
      order.getTotal());
  }
}
```

</details>

## From edits to apply

`Telescope.edits(...)` and `EditMapper` are gone in 2.6.0.

First the change that touches data. 2.5.0 replaced all of an order's lines with those a PATCH sent. With
`matching(OrderLine::getId)`, a client that does not send the ids yet adds every line again, with each PATCH. Until
every client sends them, clear the held lines in the service where the change sends lines, then update:

```java
if (sent.lines() != null) order.getLines().clear(); // this client's lines carry no id: they are all of them
CHANGES.update(order, sent);
```

An order holding three lines, sent two with no id, then holds the two sent, not five; sent no `lines`, only a new
address, it keeps its three; and sent an empty list, it holds none, as 2.5.0 left it (`ApplyEntitiesTest`).

Each line written with `edits` has a line of its own now:

| With `edits` (2.5)                                                                                                 | With `apply` (2.6)                                                                                                                                                     |
| ------------------------------------------------------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `@Bridge EditMapper<OrderChanges, Order> CHANGES = edits(OrderChanges.class, Order.class, keep(Order::getNumber))` | `Updater<OrderChanges, Order> CHANGES = apply(OrderChanges.class).to(Order.class).protect(Order::getNumber)`, with no `@Bridge`: left on the field, it fails the build |
| `changes.patchInto(order, sent)`                                                                                   | `changes.update(order, sent)`                                                                                                                                          |
| `changes.into(order, sent)`                                                                                        | `changes.replace(order, sent)`                                                                                                                                         |
| `changes.forward(sent)`                                                                                            | a mapper of `map(OrderChanges.class).to(Order.class)`, `.map(sent)`                                                                                                    |
| `PLACE = edits(PlaceOrder.class, Order.class, ...)`, a create request                                              | `PLACE = map(PlaceOrder.class).to(Order.class)`, then `PLACE.map(sent)`                                                                                                |
| `keep(Order::getTrackingNumber)` on a mapper that creates the order                                                | `set(Order::getTrackingNumber).to(null)` in the `map` chain                                                                                                            |
| `record OrderChanges(int quantity)`                                                                                | `record OrderChanges(Integer quantity)`: an updater refuses an `int` sent, which cannot say it was left out                                                            |
| `changes.patch(order, sent)`, a copy                                                                               | none: copy the order yourself, then `update` the copy                                                                                                                  |
| `drop(OrderChanges::note)`                                                                                         | `ignoring(OrderChanges::note)`                                                                                                                                         |
| `drop(PlaceOrder::note)` on a mapper that creates the order                                                        | nothing in a `map` chain, where a property no word reads needs none and `ignoring` is refused; in a `mapStrict` chain, `ignoring(PlaceOrder::note)`                    |
| `to(LineChanges::code, OrderLine::getSku)`                                                                         | `set(OrderLine::getSku).from(LineChanges::code)`                                                                                                                       |
| `constant(Order::getStatus, OPEN)`                                                                                 | `set(Order::getStatus).to(OPEN)`, or `setOnce` to write it only on a new line                                                                                          |
| `compute(OrderLine::getUnitPrice, service(Catalog::price))`                                                        | `set(OrderLine::getUnitPrice).fromService(Catalog::price)`, which prices a held line again as 2.5.0 did; `setOnce` prices only a new line                              |
| `via(OrderChanges::lines, Order::getLines, LINE_EDITS)`                                                            | `each(Order::getLines, LINE)`, `LINE` an updater with `.matching(OrderLine::getId)`                                                                                    |
| a `version` sent, compared by telescope, 409 on a stale one                                                        | `ignoring(OrderChanges::version)`, and the service compares it and throws `StaleEditException`, still 409 on both starters                                             |
| `when(Checks::held, compute(...))`                                                                                 | a method that gives null where the condition does not hold                                                                                                             |
| `backReference(OrderLine::getOrder)`                                                                               | `@OneToMany(mappedBy = "order")`, or set it in the service                                                                                                             |
| a field bean `EditMapper<OrderChanges, Order>`                                                                     | a field bean `Updater<OrderChanges, Order>`                                                                                                                            |

The service's comparison is one line:

```java
if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
```

Six things change with no compile error to say so:

1. An `update` keeps the lines it is not sent. A PATCH with `edits` removed them. Remove a line in the service, or send
   the whole list with `replace`.
2. A sent map is merged by key: an entry sent is written, one not sent stays, and a null value changes nothing. `edits`
   replaced the map.
3. An empty map, or an empty collection an `each` writes, changes nothing on `update`. On `replace` it empties the held
   one.
4. An `update` keeps the lines in the order the entity holds them, whatever order the request sends; `replace` follows
   the order sent.
5. An `Optional.empty()` sent clears the property on `update`, where `edits` kept the value.
6. A property a sent line or nested object leaves out is kept by `update`. On a PATCH, `edits` set it to null:
   `{"id": 1, "quantity": 7}` erased the line's `sku`.

A bean that answers null leaves the held value as it is, as `edits` did.

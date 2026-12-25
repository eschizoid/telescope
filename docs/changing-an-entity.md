# Changing an entity

A chain builds a new object. This page writes a request into a JPA entity you already hold: a PATCH that changes an
order, a POST that places one, what each answers when the request is wrong, and the same service written by hand.
[← back to README](../README.md)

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
      order.getLines().clear(); // setLines(...) would fail the flush, because of orphanRemoval
      for (final var sent : changes.lines()) {
        final var line = new OrderLine();
        line.setSku(sent.sku());
        line.setQuantity(sent.quantity());
        line.setUnitPrice(catalog.price(sent));
        line.setOrder(order); // without this, the line is stored with no order
        order.getLines().add(line);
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
// edits(sent, written, rows): a row is the rule for one property; others are written from the one of their name
// @Bridge: the processor writes plain Java for this field; without the processor, the field runs as written
@Bridge public static final EditMapper<OrderChanges, Order> EDITS = edits(OrderChanges.class, Order.class,
    keep(Order::getNumber, Order::getCustomer, Order::getInternalNotes)); // a PATCH never writes these
// EDITS finds LINE by its pair, LineRequest to OrderLine, and converts each line through it
@Bridge public static final EditMapper<LineRequest, OrderLine> LINE = edits(LineRequest.class, OrderLine.class,
    compute(OrderLine::getUnitPrice, service(Catalog::price))); // writes unitPrice: price(line) on the Catalog bean
```

and one call in the service:

<!-- prettier-ignore -->
```java
public Optional<Order> change(String number, OrderChanges changes) {
  return orders.findByNumber(number).map(order -> orders.saveAndFlush(edits.patchInto(order, changes)));
}
```

`edits` is the `EDITS` field, which the starter registers as a bean. `patchInto` writes only what the request sends,
after comparing its `version` with the `@Version` field of `Order`, matched by name. Two clients read version 0 and each
send a PATCH, and the starter answers telescope's refusal of the second with 409:

```http
PATCH /orders/SO-1001
{"version": 0, "delivery": "EXPRESS"}

HTTP/1.1 200 OK
{"number": "SO-1001", "version": 1, "delivery": "EXPRESS", …}

PATCH /orders/SO-1001
{"version": 0, "lines": [{"sku": "PEN-01", "quantity": 3}]}

HTTP/1.1 409 Conflict
{"detail": "The order has changed since you read it: it is at version 1, and the edit sends version 0. Read it again and resend the edit.", …}
```

The hand-written version gives both the same status and writes the same rows, with a 409 detail of its own. Only
telescope answers an unknown SKU or customer with 422. What you stop getting wrong:

- A field of the order the client leaves out is never written, so a PATCH cannot erase it with a null.
- When the request carries the version, a stale one is refused before anything is written.
- Each new line points back at its order, and a change to the lines alone still moves the order's version.
- A property added to `Order` fails the build until `EDITS` writes it or `keep` names it:

```text
error: In the rows of @Bridge field OrderMappers.EDITS: … an edit writes target property 'trackingNumber', and nothing fills it … or keep it with keep(...) when no edit may change it.
```

Already on MapStruct? Keep it for your DTOs, since both processors run in one build. Telescope adds the client's version
checked first, the lines refilled with their back-reference, and the owner's version moved on a lines-only edit.

## The PATCH in detail

The mapper fields live in a class of your own, here `OrderMappers`, which imports `Telescope.*` and `Mapping.*`
statically.

- The version is compared only when the request has a property with the name of the entity's `@Version` field. A request
  type with none compiles, and nothing is compared
  ([version checks](../jpa/README.md#a-version-the-client-sends-is-checked)).
- These lines carry no id, so a PATCH that sends lines clears the list and refills it. With `telescope-jpa`, which both
  starters bring, each new line points back at its order through the property `mappedBy` names, so `Order` needs no
  `addLine` ([back-references](../jpa/README.md#a-new-element-points-back-at-its-owner)), and a change to the lines
  alone moves the order's version with no annotation on the collection.
- When the elements a client sends carry their `@Id`, `telescope-jpa` merges the collection instead: an element that did
  not change issues no SQL, a changed one issues exactly one UPDATE, and only a removed or a new element costs a DELETE
  or an INSERT. A repeated id, or a generated id the entity does not hold, is refused before anything is written. The
  list and each element in it are written whole, by a PATCH too: an element the client leaves out is removed, and a
  field it leaves out of an element is set to null.
- The starter binds the `Catalog` bean to each mapper whose rows call it at startup, and fails startup without one
  ([every mapper field is a bean](../spring-boot-starter/README.md#every-mapper-field-is-a-bean)). In a test with no
  container, `OrderMappers.EDITS.with(catalog)` returns a copy bound to the catalog you pass, and an unbound mapper
  refuses the call, naming the row ([rows that call a service](type-conversion.md#rows-that-call-a-service)).
- The 409 for a stale edit, and the 422 and 409 answers further down, are the starter's. A handler the application
  declares for the same exception answers instead
  ([a stale edit answers 409](../spring-boot-starter/README.md#a-stale-edit-answers-409),
  [a refused value answers 422](../spring-boot-starter/README.md#a-refused-value-answers-422)).
- The processor writes one class per field, named after its pair, in the package of the class that declares the field:
  `OrderChangesToOrderBridge` for `EDITS`. Gradle puts it under `build/generated/sources/annotationProcessor`, and Maven
  under `target/generated-sources/annotations` ([codegen](codegen.md#a-generated-mapper-declared-on-its-field-bridge)).

## Placing an order

A POST names the customer by id, and sends each line as a SKU and a quantity. The server prices each line:

<!-- prettier-ignore -->
```http
POST /orders
{"number": "SO-1002", "customer": 1, "delivery": "EXPRESS", "lines": [{"sku": "BAG-04", "quantity": 3}]}

HTTP/1.1 201 Created
Location: /orders/SO-1002
{"number": "SO-1002", "version": 0, "customerName": "Ada Lovelace", "delivery": "EXPRESS",
 "lines": [{"sku": "BAG-04", "quantity": 3, "unitPrice": 10.00}], "total": 30.00}
```

The request is two records:

<!-- prettier-ignore -->
```java
public record PlaceOrder(@NotBlank String number, @NotNull Long customer, // the customer's id
                         Delivery delivery, @NotEmpty List<LineRequest> lines) {}

public record LineRequest(String sku, int quantity) {}
```

The service calls `place.forward(order)`, and `PLACE` says how a new `Order` is built from the request:

<!-- prettier-ignore -->
```java
@Bridge public static final EditMapper<PlaceOrder, Order> PLACE = edits(PlaceOrder.class, Order.class,
    keep(Order::getInternalNotes));
```

The customer id becomes a reference through the `EntityManager`, with no row
([references by id](../jpa/README.md#a-reference-sent-by-identifier-is-written-as-a-reference)). One query checks that
the customer exists before anything is written, and an id that names none answers 422 naming `customer`. The id is left
to the database and the version to Hibernate, so no row names them ([edit mappers](type-conversion.md#which-factory)).
Each line goes through `LINE`. A number already taken answers 409 naming `number`
([duplicates](../spring-boot-starter/README.md#a-duplicate-answers-409)). When the body a client sends differs from the
type the service takes, the handler maps it with a mapper of its own before it calls the service.

## A SKU the catalog does not hold

<!-- prettier-ignore -->
```http
POST /orders
{"number": "SO-1003", "customer": 1, "delivery": "EXPRESS",
 "lines": [{"sku": "BAG-04", "quantity": 1}, {"sku": "BAG-99", "quantity": 1}]}

HTTP/1.1 422 Unprocessable Content
Content-Type: application/problem+json
{"detail": "lines[1].sku: no product with SKU BAG-99",
 "status": 422, "title": "Unprocessable Content", "field": "lines[1].sku"}
```

Nothing is written. `LINE` asks the `Catalog` bean for each price, and the catalog refuses the SKU, naming only `sku`.
Telescope adds which line it was ([refused values](../spring-boot-starter/README.md#a-refused-value-answers-422)). This
catalog holds two products:

<!-- prettier-ignore -->
```java
public class Catalog {
  private static final Map<String, BigDecimal> PRICES =
    Map.of("BAG-04", new BigDecimal("10.00"), "PEN-01", new BigDecimal("1.50"));

  public BigDecimal price(LineRequest line) {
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
error: In the rows of @Bridge field OrderMappers.PLACE: Deep map PlaceOrder → Order: an edit writes target property 'trackingNumber', and nothing fills it: no row writes it and the source has no property of its name. Add a row that writes 'trackingNumber', add it to PlaceOrder, or keep it with keep(...) when no edit may change it.
error: In the rows of @Bridge field OrderMappers.EDITS: Deep map OrderChanges → Order: an edit writes target property 'trackingNumber', and nothing fills it: no row writes it and the source has no property of its name. Add a row that writes 'trackingNumber', add it to OrderChanges, or keep it with keep(...) when no edit may change it.
```

An edit mapper accounts for every property of the entity it writes into, so a new one needs a decision. If clients may
set it, add it to the request record. If they may not, add it to the `keep` row of `EDITS`, which leaves the property as
the entity holds it:

<!-- prettier-ignore -->
```java
keep(Order::getNumber, Order::getCustomer, Order::getInternalNotes, Order::getTrackingNumber)
```

`PLACE` needs the same entry in its own `keep`. Without the processor there is no build error, and the mapper refuses
the same gap when its class loads ([codegen](codegen.md#a-generated-mapper-declared-on-its-field-bridge)).

## Reading an order back

After Ada's change and the refused one, the order reads back as Ada left it:

<!-- prettier-ignore -->
```http
GET /orders/SO-1001

HTTP/1.1 200 OK
{"number": "SO-1001", "version": 1, "customerName": "Ada Lovelace", "delivery": "EXPRESS",
 "lines": [{"sku": "PEN-01", "quantity": 2, "unitPrice": 1.50}], "total": 3.00}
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
public record LineDto(String sku, int quantity, BigDecimal unitPrice) {}
```

`DTO` says how an `Order` becomes an `OrderDto`. Its one row reads `customerName` from the customer:

<!-- prettier-ignore -->
```java
@Bridge public static final Mapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class,
    to(path(Order::getCustomer, Customer::getName), OrderDto::customerName));
```

Every other field of `OrderDto` takes the property of `Order` with its name, `total` included, which `Order` adds up
from its lines. `Order` has internal notes, and `OrderDto` has no field for them, so a client never sees them. A
`Page<Order>` is mapped one order at a time with `Page.map`.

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
  private final EditMapper<PlaceOrder, Order> place;   // OrderMappers.PLACE, as a bean
  private final EditMapper<OrderChanges, Order> edits; // OrderMappers.EDITS, as a bean

  public Optional<Order> get(String number) { return orders.findByNumber(number); }

  public Page<Order> list(Pageable page) { return orders.findAll(page); }

  public Order create(PlaceOrder order) { return orders.save(place.forward(order)); }

  public Optional<Order> change(String number, OrderChanges changes) {
    return orders.findByNumber(number).map(order -> orders.saveAndFlush(edits.patchInto(order, changes)));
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

Three JPA entities written with Lombok, and the record a PATCH sends. A field the client leaves out of a PATCH is null.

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
                           Delivery delivery, List<LineRequest> lines) {}
```

</details>

<details>
<summary>The same resource without a mapping library</summary>

The service builds the order a POST sends, and its `change` method is the one at the top of this page. The controller
converts each order it returns and answers a stale edit with 409. With MapStruct,
`nullValuePropertyMappingStrategy = IGNORE` replaces the null checks, an abstract mapper with the catalog injected
prices each line, and an `@AfterMapping` method sets the back-references. The version check before anything is written
and the forced increment stay code you write.

The tests both resources share cover reading one order and a page of them, placing an order, 404 for an order that does
not exist, a PATCH, a PATCH of the lines alone moving the version, and 409 with nothing written for a stale PATCH. Only
the resource telescope maps is tested for the rest of this page: 422 naming `customer` for an unknown customer, 422
naming `lines[1].sku` for an unknown SKU, and 409 naming `number` for a number already taken. The code below has none of
those answers.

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

  @ExceptionHandler(OptimisticLockException.class)
  ProblemDetail stale(OptimisticLockException stale) {
    return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, stale.getMessage());
  }

  private static OrderDto dto(Order order) {
    return new OrderDto(order.getNumber(), order.getVersion(),
      order.getCustomer() == null ? null : order.getCustomer().getName(), order.getDelivery(),
      order.getLines().stream().map(l -> new LineDto(l.getSku(), l.getQuantity(), l.getUnitPrice())).toList(),
      order.getTotal());
  }
}
```

</details>

<p align="center">
  <img src="img/logo.png" alt="telescope, the typed mapping layer for Java services" width="320" />
</p>

# telescope

[![JVM 21+](https://img.shields.io/badge/JVM-21%2B-brightgreen.svg?&logo=openjdk)](https://openjdk.org/projects/jdk/21/)
[![Build](https://github.com/eschizoid/telescope/actions/workflows/ci.yaml/badge.svg)](https://github.com/eschizoid/telescope/actions/workflows/ci.yaml)
[![Codecov](https://codecov.io/gh/eschizoid/telescope/graph/badge.svg?token=a235ea8b-e6dc-45c6-8fea-e5050940c5d4)](https://codecov.io/gh/eschizoid/telescope)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.eschizoid/telescope-core.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.eschizoid/telescope-core)
[![Javadoc](https://javadoc.io/badge2/io.github.eschizoid/telescope-core/javadoc.svg?color=purple)](https://javadoc.io/doc/io.github.eschizoid/telescope-core)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)

**Telescope maps your requests into your entities, and your entities into your DTOs.**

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
  return orders.findByNumber(number).map(order -> edits.patchInto(order, changes));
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

## Getting started

A Spring Boot service needs two dependencies, and [Install](#install) has Maven and the other modules:

```kotlin
implementation("io.github.eschizoid:telescope-spring-boot-starter:2.5.0")
annotationProcessor("io.github.eschizoid:telescope-codegen:2.5.0")
```

It needs Java 21 or later, and is tested on Spring Boot 4.2 and Hibernate 7.4.

## The PATCH in detail

The mapper fields live in a class of your own, here `OrderMappers`, which imports `Telescope.*` and `Mapping.*`
statically.

- The version is compared only when the request has a property with the name of the entity's `@Version` field. A request
  type with none compiles, and nothing is compared
  ([version checks](jpa/README.md#a-version-the-client-sends-is-checked)).
- These lines carry no id, so a PATCH that sends lines clears the list and refills it. With `telescope-jpa`, which both
  starters bring, each new line points back at its order through the property `mappedBy` names, so `Order` needs no
  `addLine` ([back-references](jpa/README.md#a-new-element-points-back-at-its-owner)), and a change to the lines alone
  moves the order's version with no annotation on the collection.
- When the elements a client sends carry their `@Id`, `telescope-jpa` merges the collection instead: an element that did
  not change issues no SQL, a changed one issues exactly one UPDATE, and only a removed or a new element costs a DELETE
  or an INSERT. A repeated id, or a generated id the entity does not hold, is refused before anything is written. The
  list and each element in it are written whole, by a PATCH too: an element the client leaves out is removed, and a
  field it leaves out of an element is set to null.
- The starter binds the `Catalog` bean to each mapper whose rows call it at startup, and fails startup without one
  ([every mapper field is a bean](spring-boot-starter/README.md#every-mapper-field-is-a-bean)). In a test with no
  container, `OrderMappers.EDITS.with(catalog)` returns a copy bound to the catalog you pass, and an unbound mapper
  refuses the call, naming the row ([rows that call a service](docs/type-conversion.md#rows-that-call-a-service)).
- The 409 for a stale edit, and the 422 and 409 answers further down, are the starter's. A handler the application
  declares for the same exception answers instead
  ([a stale edit answers 409](spring-boot-starter/README.md#a-stale-edit-answers-409),
  [a refused value answers 422](spring-boot-starter/README.md#a-refused-value-answers-422)).
- The processor writes one class per field, named after its pair, in the package of the class that declares the field:
  `OrderChangesToOrderBridge` for `EDITS`. Gradle puts it under `build/generated/sources/annotationProcessor`, and Maven
  under `target/generated-sources/annotations`
  ([codegen](docs/codegen.md#a-generated-mapper-declared-on-its-field-bridge)).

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
([references by id](jpa/README.md#a-reference-sent-by-identifier-is-written-as-a-reference)). One query checks that the
customer exists before anything is written, and an id that names none answers 422 naming `customer`. The id is left to
the database and the version to Hibernate, so no row names them ([edit mappers](docs/type-conversion.md#which-factory)).
Each line goes through `LINE`. A number already taken answers 409 naming `number`
([duplicates](spring-boot-starter/README.md#a-duplicate-answers-409)). When the body a client sends differs from the
type the service takes, `@TelescopeRequestBody(from = PlaceOrderV2.class)` reads and validates the body as that type and
maps it before the handler runs.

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
Telescope adds which line it was ([refused values](spring-boot-starter/README.md#a-refused-value-answers-422)). This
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
the same gap when its class loads ([codegen](docs/codegen.md#a-generated-mapper-declared-on-its-field-bridge)).

## Reading an order back

After Ada's change and the refused one, the order reads back as Ada left it:

<!-- prettier-ignore -->
```http
GET /orders/SO-1001

HTTP/1.1 200 OK
{"number": "SO-1001", "version": 1, "customerName": "Ada Lovelace", "delivery": "EXPRESS",
 "lines": [{"sku": "PEN-01", "quantity": 2, "unitPrice": 1.50}], "total": 3.00}
```

The handler returns the entity, and the annotation names the type the client receives:

<!-- prettier-ignore -->
```java
// returns the entity; the client receives the OrderDto the annotation names
@TelescopeGetMapping(value = "/{number}", to = OrderDto.class)
ResponseEntity<Order> get(@PathVariable String number) { return ResponseEntity.of(service.get(number)); }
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
@Bridge public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class,
    to(path(Order::getCustomer, Customer::getName), OrderDto::customerName));
```

Every other field of `OrderDto` takes the property of `Order` with its name, `total` included, which `Order` adds up
from its lines. `Order` has internal notes, and `OrderDto` has no field for them, so a client never sees them. A
`Page<Order>` is mapped one order at a time ([mapped responses](spring-boot-starter/README.md#mapped-responses)).

`DTO` reads the lazy customer and lines, so they are loaded inside the controller's transaction. Each mapped handler is
resolved at startup: two mappers for one pair, or a response type that shares no property name with the entity, fails
startup with the method named. With springdoc or SmallRye OpenAPI on the classpath, the API document shows `OrderDto`,
not the entity.

<details>
<summary>The controller and the service</summary>

The controller hands each request to the service and returns the entity it gets back. It holds the transaction, so each
response is mapped inside it, after a flush. Spring Boot turns Open Session In View on by default, and this code works
with it on or off ([in a transaction](spring-boot-starter/README.md#in-a-transaction)). An order that does not exist
answers 404.

<!-- prettier-ignore -->
```java
@RestController
@RequestMapping("/orders")
@Transactional
@RequiredArgsConstructor
class OrderController {
  private final OrderService service;

  @TelescopeGetMapping(value = "/{number}", to = OrderDto.class)
  ResponseEntity<Order> get(@PathVariable String number) { return ResponseEntity.of(service.get(number)); }

  @TelescopeGetMapping(to = OrderDto.class)
  Page<Order> list(Pageable page) { return service.list(page); }

  @TelescopePostMapping(to = OrderDto.class)
  ResponseEntity<Order> create(@Valid @RequestBody PlaceOrder order) {
    final var placed = service.create(order);
    return ResponseEntity.created(URI.create("/orders/" + placed.getNumber())).body(placed);
  }

  @TelescopePatchMapping(value = "/{number}", to = OrderDto.class)
  ResponseEntity<Order> change(@PathVariable String number, @Valid @RequestBody OrderChanges changes) {
    return ResponseEntity.of(service.change(number, changes));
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
    return orders.findByNumber(number).map(order -> edits.patchInto(order, changes));
  }
}

public interface OrderRepository extends JpaRepository<Order, Long> {
  Optional<Order> findByNumber(String number);
}
```

At startup the starter logs which mapper each mapped body goes through
([which mapper each body uses](spring-boot-starter/README.md#which-mapper-each-body-uses)):

```text
Mapped bodies and the mapper each converts through:
  GET /orders OrderController#list → OrderMappers.DTO (Order → OrderDto, generated)
  POST /orders OrderController#create → OrderMappers.DTO (Order → OrderDto, generated)
  GET /orders/{number} OrderController#get → OrderMappers.DTO (Order → OrderDto, generated)
  PATCH /orders/{number} OrderController#change → OrderMappers.DTO (Order → OrderDto, generated)
```

The same resource on Quarkus is in the [Quarkus guide](quarkus/README.md#an-order-resource).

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

## A mapper names only what differs

A mapper is a `static final` field on any class, often the type it converts.

```java
public record Invoice(String id, Customer customer, long totalCents, String internalNote) {
  @Bridge
  static final ForwardMapper<Invoice, InvoiceDto> DTO = mapperForward(
    Invoice.class,
    InvoiceDto.class,
    // a renamed field
    to(Invoice::id, InvoiceDto::number),
    // a field read through a nested object
    to(path(Invoice::customer, Customer::email), InvoiceDto::billTo),
    // a field built from the whole invoice
    compute(InvoiceDto::total, Money::format),
    // a field left out on purpose
    drop(Invoice::internalNote)
  );
}

InvoiceDto dto = Invoice.DTO.forward(invoice);
```

Fields with the same name on both sides map without a row, nested records included. The generated conversion calls
`id()`, `customer().email()` and `Money.format(invoice)` directly. Leave the processor off the build and the same field
runs the same rows at run time instead, with the same result.

Each kind of difference between the two types has one row.

| What differs                                | Row                                                              |
| ------------------------------------------- | ---------------------------------------------------------------- |
| a field has another name                    | `to(Order::customerName, OrderDto::fullName)`                    |
| a field has another type                    | `to(Order::placedAt, OrderDto::placedOn, IsoDate.class)`         |
| a field lives inside a nested object        | `to(path(Order::customer, Customer::city), OrderDto::city)`      |
| a field is built from the source            | `compute(OrderDto::label, Labels::of)`                           |
| a field is the same literal every time      | `constant(OrderDto::tenant, "production")`                       |
| a field falls back to a default             | `toOrElse(Order::region, OrderDto::region, "EMEA")`              |
| a date or number is written as text         | `toFormatted(Order::shipDate, OrderDto::shipDate, "dd.MM.yyyy")` |
| a field converts through a mapper you wrote | `via(Order::lines, OrderDto::lines, LineMapper.class)`           |
| a source field is left out                  | `drop(Order::internalNote)`                                      |

`Telescope.mapper(...)` returns a two-way `Mapper`. It runs its rows in reverse on `backward`, and it refuses, when it
is built, a field on either side that no row and no same-named field accounts for. `Telescope.mapperForward(...)`
returns a one-way `ForwardMapper`, which leaves a target field it can't fill at its null value. `Telescope.edits(...)`
returns an `EditMapper`, whose rows run from what an edit sends into what it writes: it is strict on both sides,
`keep(...)` names a target field no edit writes, and it has no `backward`. All three take the same rows.

| The job                                                                   | The factory     |
| ------------------------------------------------------------------------- | --------------- |
| what a client sees of an entity or a service value                        | `mapperForward` |
| two types that convert both ways, where the round trip is the point       | `mapper`        |
| writing into an entity or another target, new or held: create, PUT, PATCH | `edits`         |

| Call                           | What it does                                                        |
| ------------------------------ | ------------------------------------------------------------------- |
| `forward(source)`              | builds the target from the source                                   |
| `backward(target)`             | builds the source from the target, the same rows run in reverse     |
| `patch(base, partial)`         | returns a new object with only the fields the partial sets          |
| `into(existing, source)`       | writes the source into an object you already hold                   |
| `patchInto(existing, partial)` | on an `EditMapper`, writes into it only the fields the partial sets |

A mapper is a value you can hold, pass around and ask questions of. `explain()` lists the fields it pairs, converts or
skips, and `trace(input)` shows the same for one input, with its values.
[docs/type-conversion.md](docs/type-conversion.md) covers every row and [docs/introspection.md](docs/introspection.md)
covers both questions.

## Generated or at run time

The same mapper field runs two ways, and the call site is the same either way.

- **Generated.** With `telescope-codegen` on the annotation processor path, `@Bridge` on a `static final` mapper field
  makes the processor compile the field's rows into plain Java. The field then runs that code.
- **At run time.** Without the processor, or without `@Bridge`, the field builds the mapper from its rows when the class
  loads. Nothing is generated and no build step is needed.

You can start with the runtime mapper and add `@Bridge` where a hot loop needs the speed. A test suite runs the same
inputs through both and fails when they give different results, and a compile-time verifier reports at build time what
the runtime mapper would refuse.

[docs/codegen.md](docs/codegen.md) has the rules.

## Performance

A generated mapper runs in MapStruct's time and allocates what MapStruct allocates. The runtime mapper, which needs no
build step, adds a few nanoseconds per call.

| Shape                             | MapStruct | telescope, generated | telescope, runtime |
| --------------------------------- | --------: | -------------------: | -----------------: |
| flat, 5 fields, forward           |   4.56 ns |      4.58 ns (1.00×) |     8.16 ns (1.8×) |
| one nested record, forward        |   6.99 ns |      7.03 ns (1.01×) |     9.35 ns (1.3×) |
| three levels with lists, forward  |   53.6 ns |      50.4 ns (0.94×) |    64.3 ns (1.20×) |
| three levels with lists, backward |   56.6 ns |      49.9 ns (0.88×) |    63.4 ns (1.12×) |
| a 100-entry `Set` field, forward  |  1,213 ns |     1,197 ns (0.99×) |   1,293 ns (1.07×) |
| a 100-entry `Map` field, forward  |  1,251 ns |     1,271 ns (1.02×) |   1,343 ns (1.07×) |

The figures are JMH results from CI against MapStruct 1.6.3 on JDK 25.
[docs/perf-mapstruct-comparison.md](docs/perf-mapstruct-comparison.md) has the method, every run and its controls, and
the [`Benchmarks`](.github/workflows/benchmarks.yaml) workflow reproduces them.

## Coming from MapStruct

| MapStruct                                                  | telescope                                                        |
| ---------------------------------------------------------- | ---------------------------------------------------------------- |
| `@Mapping(source = "customerName", target = "fullName")`   | `to(Order::customerName, OrderDto::fullName)`                    |
| `@Mapping(source = "customer.city", target = "city")`      | `to(path(Order::customer, Customer::city), OrderDto::city)`      |
| `@Mapping(target = "tenant", constant = "production")`     | `constant(OrderDto::tenant, "production")`                       |
| `@Mapping(target = "label", expression = "java(...)")`     | `compute(OrderDto::label, Labels::of)`                           |
| `@Mapping(target = "region", defaultValue = "EMEA")`       | `toOrElse(Order::region, OrderDto::region, "EMEA")`              |
| `@Mapping(target = "shipDate", dateFormat = "dd.MM.yyyy")` | `toFormatted(Order::shipDate, OrderDto::shipDate, "dd.MM.yyyy")` |
| `@Mapping(target = "total", numberFormat = "$#.00")`       | `toFormattedNumber(Order::total, OrderDto::total, "$#.00")`      |
| `@Mapping(target = "internalNote", ignore = true)`         | `drop(Order::internalNote)`                                      |
| `@Mapper(uses = LineMapper.class)`                         | `via(Order::lines, OrderDto::lines, LineMapper.class)`           |
| `@InheritInverseConfiguration` on a second method          | `backward(...)` on the same mapper                               |
| `@MappingTarget` to update an existing bean                | `into(existingBean, source)`                                     |
| `unmappedTargetPolicy = ReportingPolicy.ERROR`             | the default for `Telescope.mapper(...)`                          |

The two can share a build. A MapStruct update with `nullValuePropertyMappingStrategy = IGNORE` skips the fields a
request leaves out, and `unmappedTargetPolicy = ERROR` fails the build on an unmapped property, as an edit mapper does.
What is not one setting there is the client's version checked before anything is written, the lines refilled with their
back-reference, and the owner's version moved when only its lines change. Both annotation processors run over one source
set in [`examples/mapstruct-vs-telescope`](examples/mapstruct-vs-telescope/README.md), so you can keep MapStruct for
your DTOs and use telescope for the writes.

A MapStruct mapper names its fields in strings inside annotations, because Java annotations only accept constants. Its
processor checks those strings when it compiles, but a plain IDE rename doesn't update them. Telescope keeps the mapping
out of the annotation, so every field is a method reference the compiler checks.

MapStruct still covers a few cases telescope doesn't, such as `@SubclassMapping` across an open class hierarchy rather
than a sealed one. The [full comparison](docs/mapstruct-comparison.md) and the
[migration guide](docs/mapstruct-migration.md) cover both tools in detail, and
[docs/mapstruct-parity.md](docs/mapstruct-parity.md) scores every MapStruct feature against telescope's equivalent.

## Install

The two Gradle lines under [Getting started](#getting-started) are what the order service needs: the starter brings
`telescope-core` and `telescope-jpa`, and the processor generates the mappers and runs the build-time checks. On Maven:

```xml
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-spring-boot-starter</artifactId>
  <version>2.5.0</version>
</dependency>
```

A project without Spring Boot or Quarkus depends on `telescope-core` and the same processor:

```kotlin
implementation("io.github.eschizoid:telescope-core:2.5.0")
annotationProcessor("io.github.eschizoid:telescope-codegen:2.5.0")
```

```xml
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-core</artifactId>
  <version>2.5.0</version>
</dependency>
```

On Maven, the processor goes in the compiler plugin's `annotationProcessorPaths`; the
[starter's guide](spring-boot-starter/README.md#install) has that setup. Everything is on Maven Central under
`io.github.eschizoid`, and you add a module for each layer you want telescope to reach.

| Artifact                        | Add it for                                                                                                                                    | Guide                                  |
| ------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------- |
| `telescope-core`                | mappers, typed paths and the annotations; the one dependency you always add                                                                   | [docs/](docs/type-conversion.md)       |
| `telescope-codegen`             | the annotation processor behind `@Bridge`, `@FromJson`, `@FromMap` and the mapper verifier                                                    | [docs/codegen.md](docs/codegen.md)     |
| `telescope-spring-boot-starter` | mapped responses and request bodies on Spring MVC, a mapper registry, every mapper field a bean                                               | [guide](spring-boot-starter/README.md) |
| `telescope-quarkus`             | mapped responses and request bodies on Quarkus 4 REST, a mapper registry, every mapper field a bean; it brings `telescope-quarkus-deployment` | [guide](quarkus/README.md)             |
| `telescope-jackson`             | JSON read straight into a type, and mappers as Jackson 3 converters                                                                           | [guide](jackson/README.md)             |
| `telescope-jpa`                 | lazy collections, proxies and merge by `@Id` on JPA entities; both starters bring it                                                          | [guide](jpa/README.md)                 |
| `telescope-lombok`              | typed navigators for Lombok `@Data`, `@Value` and `@Builder` classes                                                                          | [guide](lombok/README.md)              |

Everything runs in a GraalVM native image, and generated mappers and binders need no reflection configuration there;
[docs/native-image.md](docs/native-image.md) has the details.

## Typed paths, the part underneath

A mapper is built from paths, and a path works on its own too. A path points at data anywhere inside a nested structure.
You can read through it, or rebuild the whole structure with one change, without mutating anything.

```java
static final Telescope<Company, String> EMAILS = traverse(
  Company::departments,
  Department::teams,
  Team::users,
  User::email
);

Company lowered = EMAILS.update(company, String::toLowerCase); // a new Company, every email lowercased

List<String> all = EMAILS.toList(company);
```

`traverse` steps into each collection its accessors hold and through every other property. Several edits fold into one
pass with `Telescope.all(over(...))`, and paths also go through `Optional`, `Map` values and sealed interfaces
([navigation](docs/navigation.md), [effects](docs/effects.md)).

## Documentation

| Layer                     | Guide                                                                  | Covers                                                                        |
| ------------------------- | ---------------------------------------------------------------------- | ----------------------------------------------------------------------------- |
| REST endpoint and service | [spring-boot-starter/README.md](spring-boot-starter/README.md)         | mapped responses and request bodies, springdoc, the registry and beans        |
|                           | [quarkus/README.md](quarkus/README.md)                                 | mapped responses and request bodies, SmallRye OpenAPI, the registry and beans |
|                           | [jackson/README.md](jackson/README.md)                                 | JSON straight into a type, `@FromJson`, mappers as Jackson converters         |
| Inside the service        | [docs/type-conversion.md](docs/type-conversion.md)                     | mappers, rows and structural conversion                                       |
|                           | [docs/codegen.md](docs/codegen.md)                                     | `@Bridge`, `@FromMap`, navigators, Lombok and JPMS                            |
|                           | [docs/introspection.md](docs/introspection.md)                         | `explain()`, `trace()` and logging                                            |
|                           | [docs/navigation.md](docs/navigation.md)                               | every path operation, containers, sealed cases, filters and multi-edit        |
|                           | [docs/effects.md](docs/effects.md)                                     | updates inside async, validated, either and optional results                  |
| Service and entity        | [docs/pojos.md](docs/pojos.md)                                         | beans, write strategies, `into`, adders and back-references                   |
|                           | [jpa/README.md](jpa/README.md)                                         | lazy collections, proxies and merge by `@Id` on JPA entities                  |
| Coming from MapStruct     | [docs/mapstruct-comparison.md](docs/mapstruct-comparison.md)           | the two tools side by side                                                    |
|                           | [docs/mapstruct-migration.md](docs/mapstruct-migration.md)             | moving one mapper at a time, and running both together                        |
|                           | [docs/mapstruct-parity.md](docs/mapstruct-parity.md)                   | every MapStruct feature and its telescope equivalent                          |
| Running it                | [docs/perf-mapstruct-comparison.md](docs/perf-mapstruct-comparison.md) | benchmark method, environment and every result                                |
|                           | [docs/native-image.md](docs/native-image.md)                           | what a GraalVM native image needs                                             |

[`examples/demo/`](examples/demo/README.md) is a fuller order service that runs on Spring Boot, on Quarkus and as a
GraalVM native image from the same mappers. The design decisions are recorded in [docs/adr/](docs/adr/).

## Constraints

- **Method references, not lambdas.** `.field(User::name)` works and `.field(u -> u.name())` is refused, because a
  lambda carries no field name. `.fieldByName(String)` is the late-bound escape hatch, and its name says so.
- **Exact matching.** Fields pair by exact name, with no fuzzy matching. Without a row, a field converts between types
  that hold the same value: a primitive and its wrapper, an `Optional` and a nullable value, nested records or beans,
  containers whose elements convert, enums with the same constant names, and a `String` against a number, an enum or a
  boolean. Narrowing, and text against a date or time, take a row.
- **Records and JavaBeans-style POJOs.** Records rebuild through the canonical constructor. POJOs rebuild through a
  builder, an all-args constructor or setters, in that order, and `writeBean(...)` picks one.
- **Nulls are uniform.** A null in the middle of a path focuses nothing, and a mapper maps `null` to `null`.

## Build and test

```bash
./gradlew build   # every module, the starters and the examples
./gradlew check   # what CI runs: every test suite, the formatting gate, and the suites rerun on the native-image code path
```

Telescope's classes target Java 21, and CI builds every module on JDK 25.

## License

Telescope is licensed under Apache 2.0. See [LICENSE](LICENSE).

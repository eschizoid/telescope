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

**Services that just map.** The typed mapping layer for Java REST services: JSON, service and JPA entity in one model.

A Java service carries its data in three shapes, the JSON at its REST edge, the types it works with and the JPA entities
it stores, and the hard parts between them are written by hand: the PATCH that changes only what the client sent, the
stale version refused before anything is written, the managed collection refilled in place. Telescope writes each
crossing once, as method references the compiler checks, and an annotation processor turns it into plain Java.

The example is an order service on Spring Boot. A client places an order for a customer it names by id, changes its
delivery, sends the same change again, asks for an order that does not exist, and orders a product the catalog does not
hold:

<!-- prettier-ignore -->
```http
POST /orders
{"number": "SO-1002", "customer": 1, "delivery": "EXPRESS",
 "lines": [{"sku": "BAG-04", "quantity": 3, "unitPrice": 99}]}

HTTP/1.1 201 Created
Location: /orders/SO-1002
{"number": "SO-1002", "version": 0, "customerName": "Ada Lovelace", "delivery": "EXPRESS",
 "lines": [{"sku": "BAG-04", "quantity": 3, "unitPrice": 10}], "total": 30}

PATCH /orders/SO-1002
{"version": 0, "delivery": "STANDARD"}

HTTP/1.1 200 OK
{"number": "SO-1002", "version": 1, "customerName": "Ada Lovelace", "delivery": "STANDARD", …}

PATCH /orders/SO-1002
{"version": 0, "delivery": "STANDARD"}

HTTP/1.1 409 Conflict
Content-Type: application/problem+json
{"detail": "The order has changed since you read it: it is at version 1, and the edit sends version 0. Read it again and resend the edit.",
 "status": 409, "title": "Conflict", "heldVersion": 1, "sentVersion": 0}

GET /orders/SO-9999

HTTP/1.1 404 Not Found

POST /orders
{"number": "SO-1003", "customer": 1, "delivery": "EXPRESS",
 "lines": [{"sku": "BAG-99", "quantity": 1}]}

HTTP/1.1 422 Unprocessable Content
Content-Type: application/problem+json
{"detail": "lines[0].sku: no product with SKU BAG-99",
 "status": 422, "title": "Unprocessable Content", "field": "lines[0].sku"}
```

Telescope priced the line from the catalog, so the client's `unitPrice: 99` came back as `10`, turned customer id `1`
into `"Ada Lovelace"`, refused the replayed PATCH before anything was written, and named the field the catalog refused.
That takes 44 lines with telescope against 72 by hand, and both pass the same tests
([the same resource without a mapping library](#without-a-mapping-library)).

The code below gives those answers, and apart from the products `Catalog` looks prices up in, it is all the code. Four
mapper fields say how the requests, the entities and the response relate:

<!-- prettier-ignore -->
```java
import static io.github.eschizoid.telescope.Telescope.*;
import static io.github.eschizoid.telescope.mapping.Mapping.*;

public final class OrderMappers {
  // POST: a new Order, its customer sent by id
  @Bridge public static final EditMapper<PlaceOrder, Order> PLACE = edits(PlaceOrder.class, Order.class,
      keep(Order::getInternalNotes));

  // PATCH: what a client may change on an Order
  @Bridge public static final EditMapper<OrderChanges, Order> EDITS = edits(OrderChanges.class, Order.class,
      keep(Order::getNumber, Order::getCustomer, Order::getInternalNotes));

  // each line the client sends, priced from the Catalog bean
  @Bridge public static final EditMapper<LineDto, OrderLine> LINE = edits(LineDto.class, OrderLine.class,
      compute(OrderLine::getUnitPrice, service(Catalog::price)),
      drop(LineDto::unitPrice)); // a price the client sends is ignored

  @Bridge public static final ForwardMapper<Order, OrderDto> DTO = mapperForward(Order.class, OrderDto.class,
      to(path(Order::getCustomer, Customer::getName), OrderDto::customerName));
}

@Service
@RequiredArgsConstructor
public class Catalog {
  private final ProductRepository products;

  public BigDecimal price(LineDto line) {
    return products.bySku(line.sku()).map(Product::getPrice)
      .orElseThrow(() -> new RefusedValueException("sku", "no product with SKU " + line.sku()));
  }
}
```

The controller hands each request to the service and returns the entity it gets back, and its annotations name the type
the client receives. The service owns the transaction, and the repository finds and stores orders:

<!-- prettier-ignore -->
```java
@RestController
@RequestMapping("/orders")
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

The types it maps between are three JPA entities written with Lombok, the bodies a POST and a PATCH send, and the DTO
the client receives. The order adds up its own total from its lines, so the DTO's `total` maps by name with no row:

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

public record PlaceOrder(@NotBlank String number, @NotNull Long customer, // the customer's id
                         Delivery delivery, @NotEmpty List<LineDto> lines) {}

public record OrderChanges(@NotNull Long version, // the version the client read
                           Delivery delivery, List<LineDto> lines) {}

public record OrderDto(String number, Long version, String customerName, Delivery delivery,
                       List<LineDto> lines, BigDecimal total) {}
public record LineDto(String sku, int quantity, BigDecimal unitPrice) {}
```

<details>
<summary>The same resource on Quarkus</summary>

The entities, records and mapper fields are the same, and `Catalog` is an `@ApplicationScoped` bean. Quarkus closes the
session when the transaction ends and has no Open Session In View, so the resource holds the transaction and each
response is mapped inside it.

<!-- prettier-ignore -->
```java
@ApplicationScoped
public class OrderRepository implements PanacheRepository<Order> {
  public Optional<Order> findByNumber(String number) { return find("number", number).firstResultOptional(); }
}

@ApplicationScoped
@RequiredArgsConstructor
public class OrderService {
  private final OrderRepository orders;
  private final EditMapper<PlaceOrder, Order> place;
  private final EditMapper<OrderChanges, Order> edits;

  public Optional<Order> get(String number) { return orders.findByNumber(number); }

  public List<Order> list(int page) { return orders.findAll().page(page, 20).list(); }

  public Order create(PlaceOrder order) {
    final var placed = place.forward(order);
    orders.persist(placed);
    return placed;
  }

  public Optional<Order> change(String number, OrderChanges changes) {
    return orders.findByNumber(number).map(order -> edits.patchInto(order, changes));
  }
}

@Path("/orders")
@Transactional
@RequiredArgsConstructor
public class OrderResource {
  private final OrderService service;

  @GET
  @Path("/{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order get(@PathParam("number") String number) {
    return service.get(number).orElseThrow(NotFoundException::new);
  }

  @GET
  @TelescopeResponse(to = OrderDto.class)
  public List<Order> list(@QueryParam("page") @DefaultValue("0") int page) { return service.list(page); }

  @POST
  @TelescopeResponse(to = OrderDto.class)
  public RestResponse<Order> create(@Valid PlaceOrder order) {
    final var placed = service.create(order);
    return RestResponse.ResponseBuilder.<Order>created(URI.create("/orders/" + placed.getNumber()))
      .entity(placed)
      .build();
  }

  @PATCH
  @Path("/{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order change(@PathParam("number") String number, @Valid OrderChanges changes) {
    return service.change(number, changes).orElseThrow(NotFoundException::new);
  }
}
```

</details>

That is the whole resource. Each handler returns the entity the service hands back, or 404 for an order that does not
exist, and the starter maps the body. Every `to = OrderDto.class` sends the body through `DTO`, found by its pair at
startup: one order, or a `Page` of them row by row. A field of `OrderDto` that shares a name with one of `Order` is
filled from it, so the client sees what `OrderDto` declares and no internal notes
([mapped responses](spring-boot-starter/README.md#mapped-responses)). At startup the starter logs which mapper each
mapped body goes through ([which mapper each body uses](spring-boot-starter/README.md#which-mapper-each-body-uses)):

```text
Mapped bodies and the mapper each converts through:
  GET /orders OrderController#list → OrderMappers.DTO (Order → OrderDto, generated)
  POST /orders OrderController#create → OrderMappers.DTO (Order → OrderDto, generated)
  GET /orders/{number} OrderController#get → OrderMappers.DTO (Order → OrderDto, generated)
  PATCH /orders/{number} OrderController#change → OrderMappers.DTO (Order → OrderDto, generated)
```

- The service owns the transaction, and the response is mapped once it has committed, so it carries the version the
  commit wrote. The lazy customer and lines load through Open Session In View, which Spring Boot turns on by default;
  setting `spring.jpa.open-in-view=true` yourself silences the warning Spring Boot logs about it at startup. With it
  off, a response that reads them fails: a POST or a PATCH is committed, but the client gets 500, so it cannot tell the
  write succeeded. Put `@Transactional` on the controller too, and each response is mapped inside the transaction
  ([in a transaction](spring-boot-starter/README.md#in-a-transaction)).
- `place.forward` builds a new `Order` from the request. The customer, sent as an id, becomes a reference through the
  `EntityManager` the starter bound to `PLACE`, with no row
  ([references by id](jpa/README.md#a-reference-sent-by-identifier-is-written-as-a-reference)), the id is left to the
  database and the version to Hibernate ([edit mappers](docs/type-conversion.md#which-factory)). One query checks the
  customer exists before anything is written, and an id that names none answers 422 naming `customer` and the id.
- `patchInto` writes only what the client sent, here the delivery and the lines, never what the `keep` row names, and
  returns the order it wrote into. A stale `version` is refused with 409 before anything is written, and a change to the
  lines alone moves the order's version on ([version checks](jpa/README.md#a-version-the-client-sends-is-checked)).
- Each line, posted or patched, goes through `LINE`, found by its pair, and is priced by the `Catalog` bean the starter
  bound to `PLACE` and `EDITS` at startup, which fails without one
  ([rows that call a service](docs/type-conversion.md#rows-that-call-a-service)). The `RefusedValueException` the
  catalog throws for an unknown SKU names `sku`, and telescope adds where the line was, so the client reads
  `lines[0].sku` ([refused values](spring-boot-starter/README.md#a-refused-value-answers-422)). A second order with a
  number already taken answers 409 naming `number`, read from the unique constraint Hibernate reports
  ([duplicates](spring-boot-starter/README.md#a-duplicate-answers-409)).
- A new line is pointed at its order through the property `mappedBy` names before Hibernate inserts it, so `Order` needs
  no `addLine` and no row says how ([back-references](jpa/README.md#a-new-element-points-back-at-its-owner)).
- Every field is a method reference and the processor compiles each mapper into plain Java, so a typo fails the build,
  and so does a field added to an entity or a request that `PLACE`, `EDITS` or `LINE` does not account for
  ([codegen](docs/codegen.md#a-generated-mapper-declared-on-its-field-bridge)).

<a id="without-a-mapping-library"></a>

The same resource written without a mapping library is below. Counted as this page shows them, leaving out blank lines,
comment-only lines and imports, the mapper fields, the service and the controller above are 44 lines; the hand-written
service and controller are 72. The entities, records, repository and `Catalog` are the same in both and not counted. The
hand-written resource compiles, and the tests of the resource's answers run against both:

<details>
<summary>The same resource without a mapping library</summary>

The service writes each field a PATCH sends, refuses a stale version before anything is written, refills the lines
pointing each at its order, and moves the version on when only the lines change. It flushes and locks the order for that
last step because Hibernate does not move an owner's version for a change to an inverse collection, one `mappedBy`
names, unless `@OptimisticLock(excluded = false)` is on it. The controller converts each order it returns and answers a
stale edit with 409. MapStruct would take over the DTO assembly and the null-checked setters, but not the version check,
refilling the lines with their back-references, the catalog pricing or the forced version bump.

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
    request.lines().forEach(line -> order.getLines().add(line(line, order)));
    return orders.save(order);
  }

  public Optional<Order> change(String number, OrderChanges changes) {
    return orders.findByNumber(number).map(order -> {
      if (!order.getVersion().equals(changes.version())) throw new OptimisticLockException(
        "Order " + number + " is at version " + order.getVersion() + ", and the edit sends " + changes.version(),
        null, order);
      if (changes.delivery() != null) order.setDelivery(changes.delivery());
      if (changes.lines() != null) {
        order.getLines().clear();
        changes.lines().forEach(line -> order.getLines().add(line(line, order)));
        // Hibernate moves the version on for the order's own columns, not for its lines.
        entities.flush();
        if (order.getVersion().equals(changes.version())) entities.lock(order, PESSIMISTIC_FORCE_INCREMENT);
      }
      return order;
    });
  }

  private OrderLine line(LineDto sent, Order order) {
    final var line = new OrderLine();
    line.setSku(sent.sku());
    line.setQuantity(sent.quantity());
    line.setUnitPrice(catalog.price(sent)); // never the price the client sent
    line.setOrder(order);
    return line;
  }
}

@RestController
@RequestMapping("/orders")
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

## What you stop writing

| Today, by hand or with a second tool                                    | With telescope                                                                                       |
| ----------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------- |
| a PATCH handler full of `if (x != null) entity.setX(x)`                 | `edits.patchInto(entity, changes)`                                                                   |
| comparing the version the client read with the entity's before writing  | the same call: a stale PATCH answers 409, and nothing is written                                     |
| clearing and refilling a `@OneToMany` list, setting each back-reference | the same call, with each back-reference set from `mappedBy`                                          |
| a `LazyInitializationException` when a mapper touches a lazy collection | a collection only copied is never loaded, and one the DTO converts is read while the session is open |
| deleting and reinserting every child row to change one of them          | with ids on the elements, the changed row gets one UPDATE and the others are left alone              |
| a controller that converts every return value to a DTO                  | `@TelescopeGetMapping(to = OrderDto.class)` on a handler returning the entity                        |
| a 200 full of nulls because an annotation names the wrong DTO           | the application fails at startup, with the method named                                              |
| field names as strings in mapper annotations                            | method references the compiler checks and the IDE renames                                            |
| a reflective mapper for convenience, a generated one for speed          | one mapper that runs both ways, tested to give the same result                                       |

## What one mapper gives you

A hand-written converter does one thing, which is to turn an `Order` into an `OrderDto`. A generated mapper method does
the same. When the service later needs the reverse direction, a PATCH, an update of the entity it already holds, or the
same conversion at the REST layer, each one is more code, and each copy has to be kept in step with the others by hand.

A telescope mapper is a list of typed rows that the library can read, so one field answers every question a service asks
about that pair of types.

| From one mapper field                                            | You get                                                                                                                          |
| ---------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------- |
| `forward` and `backward`                                         | both directions from the same rows, so there is no second mapper to keep in step                                                 |
| an edit mapper's `patchInto` and `patch`                         | a partial update that writes only what the client sent, with computed values run on the way in                                   |
| `into`                                                           | an update of the entity JPA already manages, with its collections refilled in place or merged by `@Id`                           |
| `@TelescopeGetMapping(to = ...)`, `@TelescopeResponse(to = ...)` | request and response bodies mapped on Spring MVC and Quarkus REST, and the wire type in the OpenAPI document                     |
| `TelescopeModule`                                                | Jackson reading and writing the domain type in its wire shape                                                                    |
| the processor and the verifier                                   | plain Java with no reflection, and a build that fails when a two-way mapper's type gains a field and nobody has said how it maps |
| `explain()` and `trace(input)`                                   | the mapper's own account of which fields it pairs, converts or skips                                                             |

All of them read the same rows, so they cannot drift apart. When you rename a field in the IDE, the conversion, the
partial update and the response body follow, or the build fails.

## One request, three hops

A client changes an order that has not been paid. The body carries the version the client read, and names only what
changes: the delivery, and a new list of lines.

```bash
curl -X PATCH localhost:8080/orders/SO-1001 -H 'Content-Type: application/json' \
  -d '{"version":3,"delivery":"EXPRESS","lines":[{"sku":"BAG-04","quantity":3}]}'
```

The request crosses the REST layer, the service and the entity, and the response crosses them again on the way out. The
code at the top does all three, and this section takes them one at a time.

### In: the handler takes the type the service works with

Spring's Jackson reads the body into `OrderChanges`, and the handler hands it to the service. The handler returns the
entity the service hands back, and `@TelescopePatchMapping` names the type the client receives. On Quarkus REST,
`@TelescopeResponse` beside the JAX-RS annotations does the same.

Every mapped method is resolved when the application starts. Two mappers for one pair, a mapper that cannot be resolved,
or a DTO that shares no property name with the type it maps fails startup with the method named. With springdoc or
SmallRye OpenAPI on the classpath, the API document shows `OrderDto`, the type the client receives, and not the entity.
When the wire type differs from the type the service works with, `@TelescopeRequestBody(from = PlaceOrderV2.class)`, on
either framework, reads and validates the body as the wire type and maps it before the handler runs.

[`telescope-jackson`](jackson/README.md) works inside Jackson in both directions. `@FromJson` generates a binder for
JSON that comes from outside and has to be checked strictly: it reads the text straight into a record with no
reflection, honours Jackson's own annotations, and refuses a wrong value by its path and position. `TelescopeModule`
makes Jackson read and write a domain type in its wire shape, through a mapper you name.

```java
@FromJson
public record ImportedOrder(@JsonProperty("customer_email") String customerEmail, List<ImportedLine> lines) {}

public record ImportedLine(String sku, String quantity) {} // the feed sends every value as text

ImportedOrder imported = ImportedOrderFromJson.BINDER.read(body);

// a quantity sent as a number: 'lines[0].quantity' got 2, not a String, at line 1, column 74

JsonMapper json = JsonMapper.builder().addModule(TelescopeModule.of(CustomerCards.CARDS)).build();
// json.writeValueAsString(customer) writes the customer as its CustomerCard
```

### Through: the service changes the managed entity in place

`edits.patchInto(order, changes)` stands in for the code every service writes by hand:

```java
if (changes.delivery() != null) order.setDelivery(changes.delivery());
if (changes.lines() != null) {
  order.getLines().clear(); // never setLines(...): Hibernate tracks this list
  for (final var line : changes.lines()) {
    final var priced = catalog.line(line); // priced from the catalog bean
    priced.setOrder(order); // and pointed back at its order, or Hibernate stores no foreign key
    order.getLines().add(priced);
  }
}
// and one more branch for each field anyone adds later, if they remember
```

With `telescope-jpa` on the classpath, mapping an entity never loads a lazy collection the mapping only copies, and a
lazy Hibernate proxy is read as the entity it stands for. A collection or an association the response type converts is
read, so it has to be read while a persistence context is open. When the handler holds the transaction, the starters map
its response inside it. When a service holds it, as in the Spring code at the top, the response is mapped after the
commit, in the persistence context Open Session In View keeps open for the request
([mapped responses in a transaction](spring-boot-starter/README.md#in-a-transaction)). Both starters bring it.

The lines in this example carry no id, so a PATCH replaces them. When the elements a client sends do carry their `@Id`,
`telescope-jpa` merges the collection: an element that did not change issues no SQL, a changed one issues exactly one
UPDATE, and only a removed or a new element costs a DELETE or an INSERT. A repeated id, or a generated id the entity
does not hold, is refused before anything is written.

### Out: the entity leaves as the public DTO

The starter maps the entity the handler returned through `DTO`, where Spring MVC writes the body. The client receives
the new lines and the recomputed total, with the customer's name read from another entity:

```text
{"number":"SO-1001","version":4,"customerName":"Ada Lovelace","delivery":"EXPRESS",
 "lines":[{"sku":"BAG-04","quantity":3,"unitPrice":15.00}],"total":45.00}
```

The code is condensed from [`examples/demo/`](examples/demo/README.md), an order service that runs on Spring Boot, on
Quarkus and as a GraalVM native image from the same mappers. Its README walks the rest of the service the same way: an
older API version the mobile app still calls, a partner feed where every value is text, and an invoice built from
several objects. To try it, run `./gradlew :examples:demo:spring:bootRun` and send the PATCH above.

| Hop                       | What telescope does there                                                                                                                                          | Guide                                                                                                                      |
| ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------- |
| REST endpoint and service | maps response and request bodies on Spring MVC and Quarkus REST, documents the wire type in OpenAPI, binds JSON to a type, registers mappers as Jackson converters | [Spring Boot starter](spring-boot-starter/README.md), [Quarkus](quarkus/README.md), [telescope-jackson](jackson/README.md) |
| Inside the service        | typed rows on a mapper field, run as `forward`, `backward`, `patch` or `into`                                                                                      | [docs/type-conversion.md](docs/type-conversion.md), [docs/codegen.md](docs/codegen.md)                                     |
| Service and entity        | `into` and `patchInto` update a managed entity in place, merge its collections by `@Id`, and never load what is lazy                                               | [docs/pojos.md](docs/pojos.md), [telescope-jpa](jpa/README.md)                                                             |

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

A MapStruct mapper names its fields in strings inside annotations, because Java annotations only accept constants. Its
processor checks those strings when it compiles, but a plain IDE rename doesn't update them. Telescope keeps the mapping
out of the annotation, so every field is a method reference the compiler checks.

MapStruct still covers a few cases telescope doesn't, such as `@SubclassMapping` across an open class hierarchy rather
than a sealed one. The [full comparison](docs/mapstruct-comparison.md) and the
[migration guide](docs/mapstruct-migration.md) cover both tools in detail, and
[docs/mapstruct-parity.md](docs/mapstruct-parity.md) scores every MapStruct feature against telescope's equivalent.

## Install

```kotlin
// Gradle (Kotlin DSL)
dependencies {
  implementation("io.github.eschizoid:telescope-core:2.4.0")
  annotationProcessor("io.github.eschizoid:telescope-codegen:2.4.0") // optional: generated mappers
}
```

```xml
<!-- Maven -->
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-core</artifactId>
  <version>2.4.0</version>
</dependency>
```

On Maven, the processor goes in the compiler plugin's `annotationProcessorPaths`; [docs/codegen.md](docs/codegen.md) has
that setup. Everything is on Maven Central under `io.github.eschizoid`, and you add a module for each layer you want
telescope to reach.

| Artifact                        | Add it for                                                                                                                                    | Guide                                  |
| ------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------- |
| `telescope-core`                | mappers, typed paths and the annotations; the one dependency you always add                                                                   | [docs/](docs/type-conversion.md)       |
| `telescope-codegen`             | the annotation processor behind `@Bridge`, `@FromJson`, `@FromMap` and the mapper verifier                                                    | [docs/codegen.md](docs/codegen.md)     |
| `telescope-spring-boot-starter` | mapped responses and request bodies on Spring MVC, a mapper registry, every mapper field a bean                                               | [guide](spring-boot-starter/README.md) |
| `telescope-quarkus`             | mapped responses and request bodies on Quarkus 4 REST, a mapper registry, every mapper field a bean; it brings `telescope-quarkus-deployment` | [guide](quarkus/README.md)             |
| `telescope-jackson`             | JSON read straight into a type, and mappers as Jackson 3 converters                                                                           | [guide](jackson/README.md)             |
| `telescope-jpa`                 | lazy collections, proxies and merge by `@Id` on JPA entities; both starters bring it                                                          | [guide](jpa/README.md)                 |
| `telescope-lombok`              | typed navigators for Lombok `@Data`, `@Value` and `@Builder` classes                                                                          | [guide](lombok/README.md)              |

The startup refusal of an endpoint whose types share no property name, and the OpenAPI document on Quarkus REST, arrive
with the release after 2.3.0. Everything runs in a GraalVM native image, and generated mappers and binders need no
reflection configuration there; [docs/native-image.md](docs/native-image.md) has the details.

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

`traverse` steps into each collection its accessors hold and through every other property, so the path above is
`Telescope.of(Company.class).each(Company::departments).each(Department::teams).each(Team::users).field(User::email)`
written short. Without telescope, the same update rebuilds every record on the way down, with nested `stream().map(...)`
calls and constructors that pass every untouched field through by hand. Several edits on the same structure fold into
one pass:

```java
Telescope<Company, Company> normalize = Telescope.all(
  over(EMAILS, String::toLowerCase),
  over(Company::name, String::strip)
);

Company cleaned = normalize.apply(company);
```

Paths also go through `Optional`, `Map` values and sealed interfaces, work on POJOs through `Telescope.ofBean(...)`, and
run an update inside a `CompletableFuture`, `Optional`, `Either` or `Validated` result.
[docs/navigation.md](docs/navigation.md) and [docs/effects.md](docs/effects.md) have the details.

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

The design decisions are recorded in [docs/adr/](docs/adr/).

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

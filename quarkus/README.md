# telescope-quarkus

> Most examples on this page show the older form of a mapper, `mapperForward(...)` and `@Bridge` fields. New mappers are
> written as `map(...).to(...)`, which [mappers](../docs/mapping.md) explains, and are beans with no annotation, as
> [every mapper field is a bean](#every-mapper-field-is-a-bean) shows.

`telescope-quarkus` is a Quarkus 4 extension for the [telescope](../README.md) mappers an application defines. Every
`@Bridge` mapper field of the application is a CDI bean of the field's own type; see
[Every mapper field is a bean](#every-mapper-field-is-a-bean). It answers telescope's refusals on Quarkus REST; see
[Mapping in a resource](#mapping-in-a-resource). Both are the Quarkus counterparts of the
[Spring Boot starter](../spring-boot-starter/README.md)'s.

The extension's build steps ship in `telescope-quarkus-deployment`, which Quarkus resolves on its own from the runtime
jar's extension descriptor. An application adds only `telescope-quarkus`, and needs no annotation to switch it on and no
entry in `application.properties`.

## Install

The module is built against Quarkus 4.0.1 and needs Java 21 or later. It supports Quarkus 4 only: 2.3.0 is the last
release of `telescope-quarkus` built for Quarkus 3. A Quarkus 4.0.1 native build needs Mandrel: the feature it generates
calls a builder method Mandrel 25.0.5.1 has and Oracle GraalVM 25.0.4 lacks, which is Quarkus 4's requirement rather
than telescope's.

```kotlin
// Gradle
dependencies {
    implementation("io.github.eschizoid:telescope-quarkus:2.5.0")
}
```

```xml
<!-- Maven -->
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-quarkus</artifactId>
  <version>2.5.0</version>
</dependency>
```

The artifact brings in `telescope-core` and `io.quarkus:quarkus-arc`, and it imports the Quarkus 4.0.1 platform BOM to
set the `quarkus-arc` version. Your application's own Quarkus BOM normally sets the Quarkus versions you get. The
answers to telescope's refusals are registered where the application has `quarkus-rest`.

## Mapping in a resource

A resource method maps what its service answers by calling the bean of a mapper field, and declares the type it answers,
so Quarkus REST, SmallRye OpenAPI and a native image see the type the client receives:

```java
@GET
@Path("/{number}")
@Transactional
public OrderV2Dto get(@PathParam("number") String number) {
  return v2.map(desk.get(number)); // v2 is the bean of OrderMappers.V2
}
```

A list maps with `stream().map(v2::map)`, a `RestResponse` takes the mapped value as its entity, a `Uni` maps with
`.map(v2::map)`, and a request body is read as the type the client sends and mapped by the method before it calls the
service. Quarkus closes the session with the transaction and has no Open Session In View, so a response type that reads
a lazy property is mapped inside `@Transactional`, after a flush when it shows the version:
[mapping an entity to a response](../jpa/README.md#mapping-an-entity-to-a-response) says where, and why.

In any application the build registers telescope's service providers, which a Quarkus native image finds only when
registered, and the method references a `@Bridge` field's rows decode, so every `@Bridge` field runs its generated
bridge there, and it registers the generated bridge holders of the application's classes, which
`Telescope.mapperForward` finds by name. A class of the application's own whose method references telescope reads at run
time, such as one building a mapper with `Telescope.mapper(...)` outside a `@Bridge` field, is the application's to
register: list it under `lambdaCapturingTypes` in a `META-INF/native-image/<group>/<artifact>/serialization-config.json`
that also holds a `types` array, `{"types": [], "lambdaCapturingTypes": [{"name": "com.example.OrderMappers"}]}`.
Quarkus 4 refuses `@RegisterForReflection(lambdaCapturingTypes = ...)`, and its `@LambdaDescriptor` names one declaring
method, which a reference in a static initializer does not have. Quarkus walks the nested records of a type it registers
through its Jandex index, so the DTOs a resource method names, when they live in a module that carries no index, need it
indexed, for example with `quarkus.index-dependency`.

## An order resource

The order resource of [changing an entity](../docs/changing-an-entity.md), on Quarkus. Its entities, records and mapper
fields are the same, and `Catalog` is a CDI bean of the application. Quarkus closes the session when the transaction
ends and has no Open Session In View, so the resource holds the transaction and maps each response inside it, and the
service flushes a change before the resource maps it, so the answer carries the new version.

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
  private final Mapper<PlaceOrder, Order> place;
  private final Updater<OrderChanges, Order> changes;

  public Optional<Order> get(String number) { return orders.findByNumber(number); }

  public List<Order> list(int page) { return orders.findAll().page(page, 20).list(); }

  public Order create(PlaceOrder order) {
    final var placed = place.map(order);
    orders.persist(placed);
    return placed;
  }

  public Optional<Order> change(String number, OrderChanges sent) {
    final var changed = orders.findByNumber(number).map(order -> {
      if (!order.getVersion().equals(sent.version())) throw new StaleEditException(order, order.getVersion(), sent.version());
      return changes.update(order, sent);
    });
    orders.flush();
    return changed;
  }
}

@Path("/orders")
@Transactional
@RequiredArgsConstructor
public class OrderResource {
  private final OrderService service;
  private final Mapper<Order, OrderDto> dto; // OrderMappers.DTO, as a bean

  @GET
  @Path("/{number}")
  public OrderDto get(@PathParam("number") String number) {
    return dto.map(service.get(number).orElseThrow(NotFoundException::new));
  }

  @GET
  public List<OrderDto> list(@QueryParam("page") @DefaultValue("0") int page) {
    return service.list(page).stream().map(dto::map).toList();
  }

  @POST
  public RestResponse<OrderDto> create(@Valid PlaceOrder order) {
    final var placed = service.create(order);
    return RestResponse.ResponseBuilder.<OrderDto>created(URI.create("/orders/" + placed.getNumber()))
      .entity(dto.map(placed))
      .build();
  }

  @PATCH
  @Path("/{number}")
  public OrderDto change(@PathParam("number") String number, @Valid OrderChanges changes) {
    return dto.map(service.change(number, changes).orElseThrow(NotFoundException::new));
  }
}
```

The same requests answer as they do on Spring, a stale PATCH with 409, an unknown SKU or customer with 422 and a taken
number with 409.

## Every mapper field is a bean

A mapper written as `map(...).to(...)` needs no annotation. As soon as `telescope-codegen` compiles it, the extension
registers it as a bean of its own type, and a resource takes it by injection:

```java
interface OrderMappers {
  Mapper<Order, PickList> PICK_LIST = map(Order.class).to(PickList.class);
}

@ApplicationScoped
class Checkouts {

  private final Mapper<Order, PickList> toPickList; // OrderMappers.PICK_LIST

  Checkouts(Mapper<Order, PickList> toPickList) {
    this.toPickList = toPickList;
  }
}
```

Mappers kept in a module of their own need no setting: the provider `telescope-codegen` lists in that module's
`META-INF/services` is enough, with no Jandex index, `beans.xml` or `quarkus.index-dependency`. Ask for such a mapper by
its type: it has a bean only where an injection point of the application names its type, with no wildcard, directly,
through `Instance` or as an `@All List`, and with no qualifier but its name. So the mappers of a library that the
application never injects register no bean, are never built and look up none of their services, and
`@Any Instance<Mapper<?, ?>>` or `Arc.container().select(...)` finds the application's own mappers alone. Its bean takes
the name of the field as its class writes it only where no mapper of the application already has that name, else its
binary name, so a library never renames the application's beans.

[Mappers](../docs/mapping.md#beans-and-testing-without-a-container) shows one that asks a bean of yours. The rest of
this section is the older form, a `@Bridge` field.

For every `@Bridge` field of a class in the application's index, the extension registers one synthetic `@Singleton` bean
of the field's declared type, and for a field of a module the application does not index, as one of mappers kept in a
module of their own, where an injection point of the application asks for its type. A resource takes it by injection:

```java
@Path("/orders")
public class OrderResource {

  private final Orders orders;
  private final EditMapper<OrderChanges, Order> edits; // OrderMappers.EDITS, bound to the Catalog bean

  OrderResource(Orders orders, EditMapper<OrderChanges, Order> edits) {
    this.orders = orders;
    this.edits = edits;
  }
}
```

- The deployment reads the fields from the providers the `@Bridge` processor generated, and the bean reads the field's
  value through its provider, so nothing is scanned or read reflectively. A `private` field has no bean, since no
  provider can read it.
- Put `telescope-codegen` on the annotation processor path: the processor writes the provider that records the field,
  and a field it never compiled has no bean.
- A field whose rows call no service is a bean holding the field's own value, created when something first uses it, so a
  field nothing injects costs nothing beyond its bean's metadata, whatever the field's type.
- The bean is `@Named` after the field as its class writes it, `OrderMappers.EDITS`, where no other field of the
  application gives that name, and by its class's binary name, `shop.OrderMappers.EDITS`, where one does, as two classes
  named `OrderMappers` in two packages do. It also injects by its type alone. A bean of the same type the application
  produces as well stands beside it, so an injection point of that type with no qualifier fails the build with ArC's
  ambiguity error, which lists both beans; `@Named("OrderMappers.EDITS")` picks the field's. Remove the producer of your
  own; the field's bean is the same mapper.
- A CDI bean has one name, so the short name lasts only while it is unique: once another class of the same simple name
  declares a field of the same name, the bean is named `shop.OrderMappers.EDITS` and an injection point
  `@Named("OrderMappers.EDITS")` fails the build. Where that can happen, qualify by the full name.
- Two `map(...).to(...)` fields of one pair, a receipt for the shop and one for the warehouse, are two beans, each
  `@Named` after its field and injected by that name. An injection point of the pair with no name fails the build with
  ArC's ambiguity error, naming both.

### Choosing a mapper by class

Inject the mapper you need whenever the types are known when you write the code. When the class is only known at run
time, as in an outbox publisher handed any event, take every `Mapper` bean, field beans included, keep those whose
target is a message the application publishes, here a type implementing its own `Message` interface, and index them by
source class. The filter is what lets a receipt and a pick list, both from `Order`, live beside the publisher:

```java
@Singleton
public class Publisher {

  private final Map<Class<?>, Mapper<?, ?>> bySource;

  Publisher(@Any Instance<Mapper<?, ?>> mappers) {
    bySource = mappers
      .stream()
      .filter((mapper) -> Message.class.isAssignableFrom(mapper.targetClass()))
      .collect(Collectors.toMap(Mapper::sourceClass, Function.identity()));
  }

  public Message messageOf(Object event) {
    final var mapper = bySource.get(event.getClass());
    if (mapper == null) throw new IllegalArgumentException("No message from " + event.getClass().getName());
    return Message.class.cast(forward(mapper, event));
  }

  private static <A> Object forward(Mapper<A, ?> mapper, Object event) {
    return mapper.map(mapper.sourceClass().cast(event));
  }
}
```

Two mappers from one source class to a message fail the publisher when it is built, with the `IllegalStateException` of
`Collectors.toMap`, which names the class, and an event no mapper turns into a message is refused by name.
`PublisherTest` and `PublisherDuplicateTest` in [`tests`](tests/) run this class.

### A mapper with no bean

A mapper `telescope-codegen` did not compile has no bean, and neither has an older-form field without `@Bridge`, so an
injection point asking for its type fails the build. ArC would report `Unsatisfied dependency` with no word of
`@Bridge`; when no bean has a type assignable to the point's mapper type, the extension fails the build first, with a
report that says why:

```text
No bean of type EditMapper<OrderChanges, Order> for parameter 'edits' of shop.OrderResource constructor: telescope registers a bean for each mapper field marked @Bridge that telescope-codegen compiled, and none was registered for OrderChanges → Order. Mark the static final field holding it with @Bridge, and put telescope-codegen on the annotation processor path of the module that compiles it.
```

A field's bean has the field's own type, so when a `@Bridge` field of the pair is declared as another of `TwoWayMapper`,
`Mapper` and `EditMapper`, the report names it, and several such fields together by bean name, saying to pick one with
`@Named` and its bean name when two share a type:

```text
No bean of type TwoWayMapper<Order, OrderDto> for parameter 'dtos' of shop.OrderResource constructor: the @Bridge field shop.OrderMappers.DTO converts Order → OrderDto, and its bean is of type Mapper<Order, OrderDto>. Inject Mapper<Order, OrderDto>, or declare shop.OrderMappers.DTO as a TwoWayMapper<Order, OrderDto>.
```

A point some bean's type is assignable to, wildcards included, is left to ArC, whatever its qualifiers.

### Which path each field runs

A `@Bridge` field on the runtime path logs one `WARNING` naming the field and why. Starting the JVM, or the native
executable, with `-Dtelescope.require-generated=true` turns that into a failure for every mapper field on the runtime
path, with or without `@Bridge`, naming the field, the pair and the fix. It is a JVM switch, not an extension setting,
since a class is initialised once, often before configuration is read, and a dev-mode restart could not turn it off.
With it set, the extension initialises before the startup event the classes the processor recorded and the class each
registered provider declares its field in, and a refused field there fails startup rather than the first request. The
build registers those classes for reflection, the class alone. A class the processor never ran on is in neither, so it
is refused when it is first initialised, as is a field without `@Bridge` in any other class. A static mapper field in a
test class is refused too, so set it in production JVM flags or in a test task of its own. In a native executable a
field is refused only when the processor's record names its pair and no provider is found for it. See
[Which path a mapper runs](../docs/codegen.md#which-path-a-mapper-runs).

### Rows that call a service

A row can call a bean of the application, `compute(OrderLine::getUnitPrice, service(Catalog::price))`, while the mapper
field stays a `static final` declaration. The bean of a field whose rows call a service, its own or through a mapper it
converts through, holds the field's mapper bound to the container's bean of each service, and is created when the
application starts.

- The service beans the fields call are kept from removal. No bean of a service type, or two, fails startup naming the
  field, the row and the service. A service only a mapper built at run time needs is the application's to keep with
  `@Unremovable`.
- The field's bean holds the service bean the container hands it at startup, once. A normal-scoped service, such as
  `@RequestScoped` or `@ApplicationScoped`, is handed as its client proxy, so each call reaches the current instance. A
  `@Dependent` service is created once, for the field's bean, and lives as long as it does; every call goes through that
  one instance.

Outside a container, `OrderMappers.EDITS.with(catalog)` returns the bound copy a test needs.

With `telescope-jpa`, an edit mapper that writes a `@ManyToOne` sent by identifier as a reference needs an
`EntityManager` the same way, and its bean is bound to the Hibernate ORM extension's `EntityManager` of the default
persistence unit; see [telescope-jpa](../jpa/README.md). No qualifier picks another unit yet, so an application whose
units are all named is refused at startup with that bean unsatisfied, and a field whose entities only a named unit
manages is refused when its bean is built, naming the entity the default unit does not manage.

## A stale edit answers 409

An edit mapper with telescope-jpa compares the version a request sends with the one the entity it writes into holds, and
refuses a stale edit with telescope-jpa's `StaleEditException` before writing anything, as
[telescope-jpa's README](../jpa/README.md) shows. In an application with Quarkus REST, the extension answers that
exception `409 Conflict`, with an `application/problem+json` body whose `detail` names the kind of entity and both
versions, and whose `heldVersion` and `sentVersion` properties carry the two versions. The entity's identifier and the
name of its version property belong to the database, so they stay in the exception's message, which is what a log shows:

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "The order line has changed since you read it: it is at version 4, and the edit sends version 3. Read it again and resend the edit.",
  "heldVersion": 4,
  "sentVersion": 3
}
```

Quarkus REST takes the exception mapper of the closest exception type whatever its priority, so a mapper for the
exception itself would answer in place of one the application declares for a class it extends. The extension therefore
registers its mapper only where the application's index declares no concrete `ExceptionMapper` class, and no
`@ServerExceptionMapper` method outside a resource class, for `StaleEditException`, `OptimisticLockException`,
`PersistenceException`, `RuntimeException`, `Exception` or `Throwable`; where it declares one, that one answers. An
abstract base mapper is not one, and neither is a `@ServerExceptionMapper` a resource class declares, which answers that
resource's methods alone. A mapper another extension registers through its build items is not consulted. Nothing else is
mapped: an `OptimisticLockException` the application or Hibernate raises, which is how a concurrent commit between the
check and the flush surfaces, is answered as Quarkus REST answers any exception no mapper takes, 500, unless the
application maps it.

## A refused value answers 422

A row's function refuses a value it cannot accept by throwing core's `RefusedValueException`, naming the property of
what it is handed, and an edit mapper with telescope-jpa refuses a reference sent by identifier that names no entity the
same way, before anything is written. As the refusal travels out of the mapper, each level names where the request sent
the value: the property of the source holding it, and the position of an element in a list or the key of a value in a
map. In an application with Quarkus REST, the extension answers it `422 Unprocessable Content`, with an
`application/problem+json` body whose `detail` is the refusal's message, whose `field` property is that path, and whose
`errors` lists each value refused with its `field` and `reason`:

```java
public BigDecimal price(LineDto line) {
  return products
    .bySku(line.sku())
    .map(Product::getPrice)
    .orElseThrow(() -> new RefusedValueException("sku", "no product with SKU " + line.sku()));
}
```

```json
{
  "type": "about:blank",
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "lines[0].sku: no product with SKU BAG-99",
  "field": "lines[0].sku",
  "errors": [{ "field": "lines[0].sku", "reason": "no product with SKU BAG-99" }]
}
```

A change that refuses several values answers once, with no `field`: `detail` says how many and where, and `errors` lists
each.

A path names each property by its Java name, as the request's class names it, not by the name Jackson writes where the
two differ; an application that needs the JSON name maps the refusal itself. A set and an `Optional` add no position.

## A duplicate answers 409

A write that breaks a unique constraint is refused by the database at the flush, which is after the edit. In an
application with Quarkus REST and Hibernate ORM, the extension answers it `409 Conflict`, with an
`application/problem+json` body whose `detail` names the property and whose `field` property is its name, where
Hibernate reports which constraint failed and telescope-jpa read that constraint from Hibernate's mapping as one
covering the columns of one property of one entity: a unique constraint or index a `@Table` declares, read from the
mapping, or one the database named itself, as it names the constraint of a `@Column(unique = true)`, read from the
database's catalog of unique indexes the first time a refusal names a constraint the mapping does not:

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "number: another order has this number",
  "field": "number"
}
```

The property is the entity's, and names what the request sent where the edit mapper pairs the two by name; nothing
checks that an edit wrote it. A constraint over several properties, a column two entities of one table map, a name
another persistence unit gives another property, one Hibernate does not name, one another persistence provider reports,
and every other refusal of a write, a foreign key or a column that may not be null among them, is answered as it was
before, 500 unless the application maps it.

Both answers apply at every endpoint of the application: a `persist` of a duplicate in a resource, which answers 500
without the extension, answers 409, whether the database refuses it at a flush or at the commit. Both come from
`TelescopeRefusalMapper`, which finds the refusal among the causes of what reaches the resource and throws on anything
it cannot place, as Quarkus REST throws on an exception no mapper takes, so that exception is answered as it was before.
Quarkus REST takes the exception mapper of the closest exception type whatever its priority, so the extension registers
it for `RefusedValueException` and for the persistence API's `PersistenceException`, which Hibernate's refusal reaches a
resource wrapped in at a flush and at a commit alike, each only where the application's index declares no concrete
`ExceptionMapper`, and no `@ServerExceptionMapper` outside a resource class, for that exception or a class it extends.
Declaring a mapper is how an application keeps an answer of its own: one of `PersistenceException` keeps the duplicate,
one of `RuntimeException` both, and one of a subclass of `RefusedValueException` the application throws answers that
subclass, though an edit carries it as the cause of the refusal it names; the extension finds it among the causes and
hands it to that mapper. A refusal the application wraps in an exception of another kind is not looked for.

## What the module does not include

The module has no `telescope.default-write-strategy` setting.

The extension is tested in [`tests`](tests/), where each test class boots a Quarkus REST application with
`QuarkusExtensionTest`: one for the beans of the `@Bridge` fields, one for two mappers of one pair, one for mapping an
entity inside and outside a transaction, and one for each refusal. The
[order-service demo](../examples/demo/quarkus/README.md) checks the wiring end to end: its `@QuarkusTest` starts the app
and calls its endpoints, and the native-image workflow makes the same calls on the app built as a native executable.

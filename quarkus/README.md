# telescope-quarkus

`telescope-quarkus` is a Quarkus 4 extension for the [telescope](../README.md) mappers an application defines. It adds a
registry, `TelescopeMapperRegistry`, that finds a `Mapper<A, B>` by its source class and target class, and it maps
request and response bodies on Quarkus REST: a resource method returns its domain type and `@TelescopeResponse` names
the type the client receives; see [Mapped request and response bodies](#mapped-request-and-response-bodies). Both are
the Quarkus counterparts of the [Spring Boot starter](../spring-boot-starter/README.md)'s. Every `@Bridge` mapper field
of the application is a CDI bean of the field's own type; see
[Every mapper field is a bean](#every-mapper-field-is-a-bean). With [`telescope-jackson`](../jackson/README.md) in the
application, it installs that module's `TelescopeModule` in the `JsonMapper` Quarkus builds; see [Jackson](#jackson).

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
set the `quarkus-arc` version. Your application's own Quarkus BOM normally sets the Quarkus versions you get. The mapped
bodies need `quarkus-rest` with a JSON provider such as `quarkus-rest-jackson`, which a REST application has already,
and validate as read when `quarkus-hibernate-validator` is present.

## Example

You register a mapper with a CDI producer method or producer field that supplies it. `Mapper` is a final class with no
public constructor, so a class of your own can't be a `Mapper` bean. The example uses `@Singleton`, which gives one
shared instance with no proxy object in front of it.

```java
@ApplicationScoped
public class MapperProducers {

  @Produces
  @Singleton
  Mapper<Order, OrderEntity> orderEntityMapper() {
    return Telescope.mapper(Order.class, OrderEntity.class);
  }

  @Produces
  @Singleton
  Mapper<Order, OrderDto> orderDtoMapper() {
    return Telescope.mapper(Order.class, OrderDto.class);
  }
}
```

When the target type is known where you write the code, inject the mapper directly, for example
`@Inject Mapper<Order, OrderDto> orderDtoMapper`. The registry is for code that only learns the source class at run
time. The converter below takes any source object and looks up the mapper for that object's class and the requested
target class:

```java
@ApplicationScoped
public class Converter {

  @Inject
  TelescopeMapperRegistry registry;

  public <B> B convert(Object source, Class<B> targetClass) {
    @SuppressWarnings("unchecked")
    Mapper<Object, B> mapper = (Mapper<Object, B>) registry.get(source.getClass(), targetClass);
    return mapper.forward(source);
  }
}
```

The lookup uses the exact class. A subclass of `Order`, or a proxy class that wraps one, does not find the
`Mapper<Order, OrderDto>`.

## Mapped request and response bodies

A resource method returns the type its service gives it, and `@TelescopeResponse` beside `@GET` names the type the
client receives. Quarkus REST writes the mapped value; a Java caller of the method still receives what it returned.

```java
@GET
@Path("/{number}")
@TelescopeResponse(to = OrderV2Dto.class)
public Order get(@PathParam("number") String number) {
  return desk.get(number);
}
```

A body parameter annotated `@TelescopeRequestBody(from = ...)` is read as the type the client sends, validated as read
when it carries `@Valid`, and mapped to the parameter's type before the method runs. A violation is the usual `400`
naming the wire type's fields. A `TelescopeRequest<S, T>` parameter carries the body as read and as mapped, and takes
both types from its type arguments.

```java
@POST
@TelescopeResponse(to = OrderV2Dto.class)
public RestResponse<Order> place(@TelescopeRequestBody(from = PlaceOrderV2.class) @Valid PlaceOrder command) {
  final var order = desk.place(command);
  return RestResponse.ResponseBuilder.<Order>created(URI.create("/v2/orders/" + order.getNumber()))
    .entity(order)
    .build();
}
```

| Body     | Shapes                                                                                                                                                            |
| -------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| response | `S`, `List<S>`, `Collection<S>`, `Set<S>`, `Optional<S>`, a `RestResponse` of one of those, and a `Uni`, `CompletionStage` or `CompletableFuture` of any of these |
| request  | `T`, `List<T>`, `Collection<T>`, `Set<T>`, or `TelescopeRequest<S, T>`                                                                                            |

A resource method that runs in a transaction, `@Transactional` on the method or on its class, has its response mapped
inside that transaction, before it commits: the persistence contexts joined to it are flushed, then the value is mapped
while they are still open. A response type that reads a lazy collection or a lazy `@ManyToOne` reads it there, and it
carries what the commit writes, such as the version the flush increments. An interceptor bound to every resource class
that routes a mapped method does it, at a priority inside the one of `@Transactional`. A transaction marked for rollback
is not flushed, and a method that runs in no transaction has its response mapped where it is written. A transaction
begun in the method body, with `QuarkusTransaction` or by calling a `@Transactional` service, has ended by the time the
method returns, so its response is mapped after it. Quarkus closes the session with the transaction and has no Open
Session In View, so a response type that reads a lazy field then fails with a `LazyInitializationException`. Put
`@Transactional` on the method or its class instead, and a service it calls joins that transaction.

An asynchronous method's response is mapped inside its transaction only where the value arrives on a thread that holds
the transaction, and otherwise after the transaction. `@Transactional` keeps the transaction of a method returning a
`Uni` or a `CompletionStage` open until the value arrives, and commits it then, but suspends it from the calling thread
when the method returns, and the persistence contexts can be flushed and read only on a thread that holds it. A value
already there when the method returns is mapped inside the transaction, as is the value of a `Uni` wherever it arrives,
since Quarkus propagates the transaction along a Mutiny pipeline, and of a stage made with
`ThreadContext.withContextCapture`. A plain `CompletionStage` carries no context, so the value of one that another
thread completes after the method has returned is mapped after the transaction, where it is written. It carries what the
commit wrote, but a response type that reads a lazy field the method did not load fails with a
`LazyInitializationException`, and the client gets 500 for a change that was committed. Whether a stage another thread
completes, one from `CompletableFuture.supplyAsync` for example, is already done when the method returns depends on
timing, so such a response can read its lazy fields in tests and fail under load. Load what the response reads in the
method, with a `join fetch` for example, or return a `Uni`.

The mapper for each pair is found the way the Spring starter finds it: the `Mapper` bean the registry holds for it, else
the bean of the `@Bridge` field declaring the pair, else `Telescope.mapperForward`, which takes a generated `@Bridge` or
the same-name forward mapping. A same-name forward mapping where no property of the target is named like a property of
the source is refused, since every body would carry only defaults; a pair where some property pairs maps, and leaves the
others at their defaults. `@TelescopeResponse` names its type with `to`, and `@TelescopeRequestBody` its wire type with
`from`; the build refuses one that leaves it out.

Nothing at the resource method names the mapper, so when the application starts the extension logs one block at `INFO`
under `io.github.eschizoid.telescope.quarkus.rest.TelescopeEndpoints`, one line per mapped body, and only where the
application has one:

```text
Mapped bodies and the mapper each converts through:
  GET /orders OrderResource#list → OrderMappers.DTO (Order → OrderDto, generated)
  POST /orders OrderResource#create → OrderMappers.DTO (Order → OrderDto, generated)
  GET /orders/{number} OrderResource#get → OrderMappers.DTO (Order → OrderDto, generated)
  PATCH /orders/{number} OrderResource#change → OrderMappers.DTO (Order → OrderDto, generated)
```

For the same application the lines match the
[Spring starter's](../spring-boot-starter/README.md#which-mapper-each-body-uses), which lists what each mapper name
means, except where the two routers treat a path differently: Quarkus REST ignores a trailing slash, so the line has
none, where Spring MVC writes the path as declared. The path is the one Quarkus REST serves the method under, through
every sub-resource locator above it, without the root path, `quarkus.rest.path` or an `@ApplicationPath`. The handler is
the resource class routing the method, also for a method an interface or a base class declares, and a request body names
its parameter, as `OrderResource#place(command)`. A `Mapper` bean of the application's own is named by its `@Named`
value, else by its producer, as `bean OrderConfig#orderDto`. Inject `TelescopeEndpoints`, in
`io.github.eschizoid.telescope.quarkus.rest`, to ask the same from a test: `all()` lists each body as an
`EndpointMapper` record, sorted by path, then HTTP method, then handler, and `toString()` is the block. The bean is in
every application, and lists nothing in one without Quarkus REST.

The build reads the annotations from the Jandex index and refuses a misconfigured method with the method named, for
example a bare `Response`, which names no entity type (return `RestResponse<S>`), or a `Multi`, whose elements are
written as they arrive (return `Uni<List<S>>`). The mappers are resolved once, at startup, and one that cannot be
resolved fails the application with the method named. In dev and test mode the build runs when the application boots, so
every refusal is a boot failure there.

The build registers each type a body is read or written as for reflection, and the generated bridge of each pair, so a
native image writes an `OrderV2Dto` that no resource signature names with no reflection configuration of the
application's own. In any application, mapped bodies or not, it also registers telescope's service providers, which a
Quarkus native image finds only when registered, and the method references a `@Bridge` field's rows decode, so every
`@Bridge` field runs its generated bridge there. A class of the application's own whose method references telescope
reads at run time, such as one building a mapper with `Telescope.mapper(...)` outside a `@Bridge` field, is the
application's to register: list it under `lambdaCapturingTypes` in a
`META-INF/native-image/<group>/<artifact>/serialization-config.json` that also holds a `types` array,
`{"types": [], "lambdaCapturingTypes": [{"name": "com.example.OrderMappers"}]}`. Quarkus 4 refuses
`@RegisterForReflection(lambdaCapturingTypes = ...)`, and its `@LambdaDescriptor` names one declaring method, which a
reference in a static initializer does not have. A field whose provider a native image does not hold has no bean, so the
startup block lists its pair as the `same-name mapping` there. Quarkus walks a registered type's nested records through
its Jandex index, so DTOs in a module that carries no index need it indexed, for example with
`quarkus.index-dependency`, as any registration does.

With `quarkus-smallrye-openapi` in the application, `/q/openapi` documents each mapped endpoint with the type the client
sees: the success response with the response's wire type, and the request body with the type it is read as, the
`TelescopeRequest` first type argument included. A `List`, `Collection` or `Set` body is an array of it, a `Set` one of
unique items, and `Optional`, `RestResponse`, `Uni`, `CompletionStage` and `CompletableFuture` document the wire type
itself, and a body `required = false` names is documented as not required. The wire type's schema is added to the
document's components, under the document's own name where it already describes the type, and otherwise under a name of
its own where another class of the same simple name already has one. The build finds each operation by its resource
method, so a method declared on an interface, on a sub-resource under each of its locators, or under `quarkus.rest.path`
is documented too, whatever classes or profiles the application's own scan is narrowed to. A method that names a schema
for its body itself, in `@APIResponse`, `@APIResponses`, `@APIResponseSchema`, `@RequestBody` or `@RequestBodySchema`,
keeps it, and a method in a class the application's `mp.openapi.scan.*` settings leave out of its document stays out. To
build the wire schemas the build scans the resource classes holding mapped methods a second time, which costs build time
only, reading the configuration the default document reads: a schema setting only a named additional document makes is
not applied to its wire schemas. An application without SmallRye OpenAPI is unaffected.

## An order resource

The order resource of the [root README](../README.md), on Quarkus. Its entities, records and mapper fields are the same,
and `Catalog` is a CDI bean of the application. Quarkus closes the session when the transaction ends and has no Open
Session In View, so the resource holds the transaction and each response is mapped inside it.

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

The same requests answer as they do on Spring, a stale PATCH with 409, an unknown SKU or customer with 422 and a taken
number with 409.

## What the module contains

The module adds these public types:

- `TelescopeMapperRegistry` holds the `Mapper<?, ?>` beans in the application, keyed by its source class and target
  class.
- `TelescopeProducer` is an `@ApplicationScoped` bean with a producer method that builds the registry as an
  `@ApplicationScoped` bean. The method receives the `Mapper` beans through an `@Any Instance<Mapper<?, ?>>` injection,
  whose handles also name each bean.
- `TelescopeConfig` is a `@ConfigMapping(prefix = "telescope")` interface that holds the `telescope.registry.fail-fast`
  setting.
- `TelescopeResponse`, `TelescopeRequestBody` and `TelescopeRequest`, in `io.github.eschizoid.telescope.quarkus.rest`,
  declare the mapped bodies, and `TelescopeEndpoints`, a bean in every application, lists the mapper each one converts
  through.
- `TelescopeModuleCustomizer`, in `io.github.eschizoid.telescope.quarkus.jackson`, names the mappers telescope-jackson's
  module carries.

The jar includes a pre-built `META-INF/jandex.idx`. Quarkus reads that index to find the producer, so the jar needs no
`beans.xml` and Quarkus does not warn that the archive has no Jandex index.

## Registry methods

| Method                     | Result                                                                                         |
| -------------------------- | ---------------------------------------------------------------------------------------------- |
| `get(source, target)`      | The mapper for the pair. On a missing pair it throws or returns `null`, as set by `fail-fast`. |
| `find(source, target)`     | An `Optional` holding the mapper, empty on a missing pair, whatever `fail-fast` says.          |
| `contains(source, target)` | `true` when a mapper is registered for the pair.                                               |
| `size()`                   | The number of registered mappers.                                                              |

`get` and `find` throw `NullPointerException` when either class is `null`. The registry is built when the bean is first
used, and its contents do not change after that.

## Configuration

The registry reads its setting from Quarkus configuration:

| Property                       | Default | Effect                                                                                                              |
| ------------------------------ | ------- | ------------------------------------------------------------------------------------------------------------------- |
| `telescope.registry.fail-fast` | `true`  | When `true`, `get` throws `IllegalArgumentException` for a pair with no mapper. When `false`, `get` returns `null`. |

To make `get` return `null`, add the line below to `application.properties`:

```properties
telescope.registry.fail-fast=false
```

The setting changes only what `get` does for a missing pair. Duplicate pairs fail either way, and `find` and `contains`
behave the same either way.

## Two mappers for the same pair

Each source and target pair can have only one mapper. If two `Mapper` beans share a pair, building the registry throws
`IllegalStateException` with a message that starts `Duplicate Mapper for type pair` and names both beans. Qualifiers
don't help, because `@Any` collects `Mapper` beans whatever their qualifiers. A `Mapper` field's bean is one of them, so
a producer of your own that returns the field is a second `Mapper` for the pair: remove it. Keep one `Mapper` bean per
pair, and either declare the other with `@DefaultBean` and inject it by its qualifier, wrap it in your own type, or
build it where it's used.

ArC resolves the whole set of `Mapper` beans at once, across every pair. A `@DefaultBean` mapper is dropped whenever any
other `Mapper` bean exists, so a `@DefaultBean` mapper that is alone on its pair is missing from the registry too.
`@Alternative` doesn't help either: once an alternative is present, every `Mapper` bean that is not one is dropped.

## Replacing the registry

`TelescopeProducer` is not a default bean, so a second plain producer of `TelescopeMapperRegistry` makes the injection
ambiguous and Quarkus fails at build time. To supply your own registry, annotate your producer method with
`@Alternative` and `@Priority`, which makes CDI choose it over the one in this module.

## Every mapper field is a bean

For every `@Bridge` field of a class in the application's index, the extension registers one synthetic `@Singleton` bean
of the field's declared type. A resource takes it by injection:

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
  field nothing injects costs nothing beyond its bean's metadata. A `Mapper` field's bean is created when the registry
  is, since the registry takes every `Mapper` bean.
- The bean is `@Named` after the field as its class writes it, `OrderMappers.EDITS`, where no other field of the
  application gives that name, and by its class's binary name, `shop.OrderMappers.EDITS`, where one does, as two classes
  named `OrderMappers` in two packages do. It also injects by its type alone. A bean of the same type the application
  produces as well stands beside it, so an injection point of that type with no qualifier fails the build with ArC's
  ambiguity error, which lists both beans; `@Named("OrderMappers.EDITS")` picks the field's. Remove the producer of your
  own; the field's bean is the same mapper.
- A CDI bean has one name, so the short name lasts only while it is unique: once another class of the same simple name
  declares a field of the same name, the bean is named `shop.OrderMappers.EDITS` and an injection point
  `@Named("OrderMappers.EDITS")` fails the build. Where that can happen, qualify by the full name.
- A `Mapper<A, B>` field's bean joins the registry, so a `Mapper` bean of your own for the same pair fails startup, as
  two `Mapper` beans for one pair do. A mapped body whose pair a field declares converts through the field's bean. Two
  fields for one pair, which only two separate compilations can declare, fail startup naming both where a body maps the
  pair.

### A mapper with no bean

A field without `@Bridge`, or one in a module whose build lost `telescope-codegen`, has no bean, so an injection point
asking for its type fails the build. ArC would report `Unsatisfied dependency` with no word of `@Bridge`; when no bean
has a type assignable to the point's mapper type, the extension fails the build first, with a report that says why:

```text
No bean of type EditMapper<OrderChanges, Order> for parameter 'edits' of shop.OrderResource constructor: telescope registers a bean for each mapper field marked @Bridge that telescope-codegen compiled, and none was registered for OrderChanges → Order. Mark the static final field holding it with @Bridge, and put telescope-codegen on the annotation processor path of the module that compiles it.
```

A field's bean has the field's own type, so when a `@Bridge` field of the pair is declared as another of `Mapper`,
`ForwardMapper` and `EditMapper`, the report names it, and several such fields together by bean name, saying to pick one
with `@Named` and its bean name when two share a type:

```text
No bean of type Mapper<Order, OrderDto> for parameter 'dtos' of shop.OrderResource constructor: the @Bridge field shop.OrderMappers.DTO converts Order → OrderDto, and its bean is of type ForwardMapper<Order, OrderDto>. Inject ForwardMapper<Order, OrderDto>, or declare shop.OrderMappers.DTO as a Mapper<Order, OrderDto>.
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
`application/problem+json` body whose `detail` is the refusal's message and whose `field` property is that path:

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
  "field": "lines[0].sku"
}
```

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

Both answers apply at every endpoint of the application, not only to the ones whose bodies the extension maps: a
`persist` of a duplicate in a plain resource, which answered 500 before, answers 409 too, whether the database refuses
it at a flush or at the commit. Both come from `TelescopeRefusalMapper`, which finds the refusal among the causes of
what reaches the resource and throws on anything it cannot place, as Quarkus REST throws on an exception no mapper
takes, so that exception is answered as it was before. Quarkus REST takes the exception mapper of the closest exception
type whatever its priority, so the extension registers it for `RefusedValueException` and for the persistence API's
`PersistenceException`, which Hibernate's refusal reaches a resource wrapped in at a flush and at a commit alike, each
only where the application's index declares no concrete `ExceptionMapper`, and no `@ServerExceptionMapper` outside a
resource class, for that exception or a class it extends. Declaring a mapper is how an application keeps an answer of
its own: one of `PersistenceException` keeps the duplicate, one of `RuntimeException` both, and one of a subclass of
`RefusedValueException` the application throws answers that subclass, though an edit carries it as the cause of the
refusal it names; the extension finds it among the causes and hands it to that mapper. A refusal the application wraps
in an exception of another kind is not looked for.

## Jackson

Quarkus 4 builds its `JsonMapper` on Jackson 3, the Jackson [`telescope-jackson`](../jackson/README.md) is written for.
With `telescope-jackson` in the application beside the Quarkus Jackson extension, which `quarkus-rest-jackson` brings,
the extension adds a `TelescopeModule` to that `JsonMapper`, so Jackson reads and writes a domain type in the wire shape
a mapper converts it from. The module carries only the mappers a `TelescopeModuleCustomizer` bean adds, highest
`@Priority` first. A `Mapper` bean is not a JSON converter on its own: a mapper between an entity and a DTO would
otherwise change how every such entity is written.

```java
@Produces
@Singleton
TelescopeModuleCustomizer wireShapes() {
  return (module) -> module.add(ContactMappers.WIRE);
}
```

`TelescopeModule` beans of your own, qualified or not, replace the one the customizers build, and each of them is added.
Mapped responses and request bodies are unaffected: they map between the types they name, and the module maps only the
domain types it carries. In a native image, register each wire type for reflection with `@RegisterForReflection`: the
build registers the types a resource method names, and the wire type is named only by its mapper.

## What the module does not include

The module has no `telescope.default-write-strategy` setting.

The tests in this module are unit tests of `TelescopeMapperRegistry`, which is plain Java with no CDI dependency, and a
`@QuarkusComponentTest` class that runs `TelescopeProducer` in an ArC container. The mapped bodies are tested in
[`tests`](tests/), where each test class boots a Quarkus REST application with `QuarkusExtensionTest`: one for the
return shapes, one for the request bodies and their validation, one for the places a mapper comes from, one for the
beans of the `@Bridge` fields, one for the Jackson module, and one for each refusal. The
[order-service demo](../examples/demo/quarkus/README.md) checks the wiring end to end: its `@QuarkusTest` starts the app
and calls its mapped endpoints, and the native-image workflow makes the same calls on the app built as a native
executable.

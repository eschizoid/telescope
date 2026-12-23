# telescope-spring-boot-starter

The Spring Boot starter for [telescope](../README.md) collects every `Mapper<A, B>` bean in the application context into
a `TelescopeMapperRegistry`, so a service can look a mapper up by its source and target class. It also registers every
`@Bridge` mapper field as a bean of the field's own type, which you inject like any other. In a Spring MVC application,
`@TelescopeGetMapping` and its siblings map a controller's response to a DTO, and `@TelescopeRequestBody` maps a request
body to the type the handler takes, with no mapper at the endpoint.

The starter is compiled and tested against Spring Boot 4.2.1 and needs Java 21 or later. It registers itself through
Spring Boot's autoconfiguration, so there is no `@Enable...` annotation to add.

## Install

Add the starter as a dependency. Add `telescope-codegen` as an annotation processor when you use `@Bridge`. The registry
on its own needs only the starter. Use the same telescope version for both artifacts.

```kotlin
// Gradle
dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.1"))
    implementation("io.github.eschizoid:telescope-spring-boot-starter:2.5.0")
    annotationProcessor("io.github.eschizoid:telescope-codegen:2.5.0")
}
```

The `platform(...)` line imports Spring Boot's dependency versions, and you can leave it out when your build already
applies the Spring Boot plugin or imports the same BOM.

```xml
<!-- Maven -->
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-spring-boot-starter</artifactId>
  <version>2.5.0</version>
</dependency>
```

In Maven, put the processor on the compiler plugin's processor path:

```xml
<build>
  <plugins>
    <plugin>
      <groupId>org.apache.maven.plugins</groupId>
      <artifactId>maven-compiler-plugin</artifactId>
      <version>3.14.0</version>
      <configuration>
        <annotationProcessorPaths>
          <path>
            <groupId>io.github.eschizoid</groupId>
            <artifactId>telescope-codegen</artifactId>
            <version>2.5.0</version>
          </path>
        </annotationProcessorPaths>
      </configuration>
    </plugin>
  </plugins>
</build>
```

The starter brings in `telescope-core` and `spring-boot-autoconfigure` as `api` dependencies, so you do not declare them
yourself.

## The mapper registry

The autoconfiguration creates one `TelescopeMapperRegistry` bean and fills it with every `Mapper` bean the context
holds. The registry indexes each mapper by its `sourceClass()` and `targetClass()`. A generic service can then convert a
value whose class it learns at run time, without a `switch` over every known pair:

```java
@Configuration
class MapperConfig {

  @Bean
  Mapper<Order, OrderEntity> orderMapper() {
    return Telescope.mapper(Order.class, OrderEntity.class);
  }

  @Bean
  Mapper<Order, OrderDto> orderDtoMapper() {
    return Telescope.mapper(Order.class, OrderDto.class);
  }
}

@Service
class OrderConverter {

  private final TelescopeMapperRegistry registry;

  OrderConverter(TelescopeMapperRegistry registry) {
    this.registry = registry;
  }

  <A, B> B convert(A source, Class<B> targetClass) {
    @SuppressWarnings("unchecked")
    Mapper<A, B> mapper = (Mapper<A, B>) registry.get(source.getClass(), targetClass);
    return mapper.forward(source);
  }
}
```

When a service only ever needs one pair, inject `Mapper<Order, OrderEntity>` directly, because Spring already resolves
generic beans by type. The registry is for lookups where the pair is not known until run time.

### Registry methods

| Method                      | Returns                                                                                                |
| --------------------------- | ------------------------------------------------------------------------------------------------------ |
| `get(sourceClass, target)`  | The mapper. A missing pair throws `IllegalArgumentException`, or returns `null` when fail-fast is off. |
| `find(sourceClass, target)` | An `Optional` holding the mapper, empty for a missing pair whatever the fail-fast setting.             |
| `contains(source, target)`  | Whether a mapper is registered for the pair. It never throws.                                          |
| `size()`                    | The number of mappers in the registry.                                                                 |

The message for a missing pair names both classes and tells you to define a `@Bean Mapper<Source, Target>`.

### Two mappers for the same pair

The pair must identify one mapper. When two `Mapper` beans share a source and target class, building the registry throws
`IllegalStateException`, so the application context fails to start. The message names the pair. Qualifiers don't help,
because the registry collects every `Mapper` bean. Keep one `Mapper` bean per pair, and wrap the other in your own type
or build it where it's used. A bean declared with `@Bean(defaultCandidate = false)` also stays out of the registry, and
you inject it by its qualifier.

### Replacing the registry

The registry bean is `@ConditionalOnMissingBean`. When you declare your own `@Bean TelescopeMapperRegistry`, for example
one that wraps the default with logging or metrics, the starter does not create its own. The autoconfiguration is also
`@ConditionalOnClass(Telescope.class)`, which always holds because the starter depends on `telescope-core`.

## Every mapper field is a bean

For every `@Bridge` field, the starter registers one singleton bean of the field's declared type, so a class takes a
mapper the way it takes its repository, by constructor injection:

```java
@RestController
@RequiredArgsConstructor
class OrderController {

  private final OrderRepository orders;
  private final ForwardMapper<Order, OrderDto> dtos; // OrderMappers.DTO
  private final EditMapper<OrderChanges, Order> edits; // OrderMappers.EDITS, bound to the Catalog bean
}
```

- The bean is found from the provider the `@Bridge` processor generated for the field, which `ServiceLoader` lists; the
  field's value is read through the provider, so nothing is scanned or read reflectively. A field the processor never
  saw has no bean, and neither has a `private` field, which no provider can read.
- A field whose rows call no service is a bean holding the field's own value, built only when something injects it, so a
  field nothing injects costs nothing beyond its definition. A `Mapper` field's bean is built when the registry is,
  since the registry takes every `Mapper` bean.
- The bean is named after the field as its class writes it, `OrderMappers.EDITS`, where no other field of the
  application gives that name, and by its class's binary name, `shop.OrderMappers.EDITS`, where one does, as two classes
  named `OrderMappers` in two packages do. The binary name is always an alias of the bean, so
  `@Qualifier("shop.OrderMappers.EDITS")` picks it whatever other fields the application holds.
- The field's bean is an ordinary bean of its type. A bean of the same type the application declares as well, such as a
  `@Bean ForwardMapper<Order, OrderDto>` returning the field, stands beside it: an injection point of that type with no
  qualifier fails with Spring's own ambiguity error, which names both beans, and the field's name picks the field's.
  Remove the bean of your own; the field's is the same mapper.
- A `Mapper<A, B>` field's bean joins the registry under its pair, so a `Mapper` bean of your own for the same pair
  fails startup, as two `Mapper` beans for one pair do, and the message names both beans.
- A mapped response or request body whose pair a field declares converts through the field's bean. Two fields for one
  pair, which only two separate compilations can declare, fail startup naming both where a body maps the pair.
- Each bean's definition calls a static factory method with the field's binary name as a string, so Spring AOT writes
  code for it whatever the access of the field's class, the bound beans of fields whose rows call a service included.

### A mapper with no bean

A field without `@Bridge`, or one in a module whose build lost `telescope-codegen`, has no bean, so an injection point
asking for its type fails startup. When no bean at all has the injection point's type, the starter's failure analysis
says why, in place of Spring Boot's generic missing bean report:

```text
Parameter 1 of constructor in shop.OrderController required a bean of type 'io.github.eschizoid.telescope.conversion.EditMapper<shop.OrderChanges, shop.Order>' that could not be found.

telescope registers a bean for each mapper field marked @Bridge that telescope-codegen compiled, and none was registered for OrderChanges → Order.

Action:

Mark the static final field holding the EditMapper<OrderChanges, Order> with @Bridge, and put telescope-codegen on the annotation processor path of the module that compiles it.
```

A field's bean has the field's own type, so when a `@Bridge` field of the pair is declared as another of `Mapper`,
`ForwardMapper` and `EditMapper`, the report names it, and several such fields together by bean name, saying to pick one
with `@Qualifier` and its bean name when two share a type:

```text
Parameter 0 of constructor in shop.OrderController required a bean of type 'io.github.eschizoid.telescope.conversion.Mapper<shop.Order, shop.OrderDto>' that could not be found.

The @Bridge field shop.OrderMappers.DTO converts Order → OrderDto, and its bean is of type ForwardMapper<Order, OrderDto>.

Action:

Inject ForwardMapper<Order, OrderDto>, or declare shop.OrderMappers.DTO as a Mapper<Order, OrderDto>.
```

Two beans of the type, or a bean whose qualifier does not match, are reported by Spring Boot as before.

### Which path each field runs

A `@Bridge` field on the runtime path logs one `WARNING` naming the field and why. Starting the JVM with
`-Dtelescope.require-generated=true` turns that into a failure for every mapper field on the runtime path, with or
without `@Bridge`, naming the field, the pair and the fix. It is a JVM switch, not a starter setting, since a class is
initialised once, often before the context reads its configuration. With it set, the starter initialises, before any
bean is built, the classes the processor recorded and the class each registered provider declares its field in, so a
refused field there fails startup rather than the first request. A class the processor never ran on is in neither, so it
is refused when it is first initialised, as is a field without `@Bridge` in any other class. In a native image the
listed classes are not registered for reflection, so the startup initialisation can pass them over there, and they are
refused at their first initialisation. A static mapper field in a test class is refused too, so set it in production JVM
flags or in a test task of its own. See [Which path a mapper runs](../docs/codegen.md#which-path-a-mapper-runs).

### Rows that call a service

A row can call a bean of the application, `compute(OrderLine::getUnitPrice, service(Catalog::price))`, while the mapper
field stays a `static final` declaration. The bean of a field whose rows call a service, its own or through a mapper it
converts through, holds the field's mapper bound to the context's bean of each service.

- Each such bean is built with the other singletons at startup. No bean of a service type, or two with none `@Primary`,
  fails startup naming the field, the row and the service.
- A mapper bean the application declares itself and leaves unbound fails startup, when a mapped body converts through
  it, with the method and the row named.
- The field's bean holds the service bean the context hands it at startup, once. A `@RequestScope` or `@SessionScope`
  bean is handed as its scoped proxy, so each call reaches the instance of the current request or session. A `prototype`
  bean is created once, for the field's bean, and every call goes through that one instance; a service that has to be
  new per call is the wrong shape for a row, and belongs in a `@RequestScope` bean.

Outside a container, `OrderMappers.EDITS.with(catalog)` returns the bound copy a test needs.

## A stale edit answers 409

An edit mapper with telescope-jpa compares the version a request sends with the one the entity it writes into holds, and
refuses a stale edit with telescope-jpa's `StaleEditException` before writing anything, as
[telescope-jpa's README](../jpa/README.md) shows. The starter answers that exception `409 Conflict`, with a
`ProblemDetail` whose `detail` names the kind of entity and both versions, and whose `heldVersion` and `sentVersion`
properties carry the two versions. The entity's identifier and the name of its version property belong to the database,
so they stay in the exception's message, which is what a log shows:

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

The answer comes from `TelescopeStaleEdits`, an exception resolver registered in a servlet web application where the
persistence API is on the class path, and ordered after the resolver that runs the application's `@ExceptionHandler`
methods. Any handler the application declares that takes the exception therefore answers instead, in a controller or in
an advice, whatever order the advice declares: one for `StaleEditException` or any class it extends,
`OptimisticLockException`, `PersistenceException` and `Exception` included, so an application with an
`@ExceptionHandler(Exception.class)` keeps answering a stale edit its own way. The resolver handles that exception
alone, also where another layer wrapped it, as persistence exception translation in a `@Repository` does. An
`OptimisticLockException` the application raises, or the `ObjectOptimisticLockingFailureException` Spring translates a
stale UPDATE at flush into, which is how a concurrent commit between the check and the flush surfaces, is answered as
Spring answers any exception no handler takes, 500, unless the application maps it.

## A refused value answers 422

A row's function refuses a value it cannot accept by throwing core's `RefusedValueException`, naming the property of
what it is handed, and an edit mapper with telescope-jpa refuses a reference sent by identifier that names no entity the
same way, before anything is written. As the refusal travels out of the mapper, each level names where the request sent
the value: the property of the source holding it, and the position of an element in a list or the key of a value in a
map. The starter answers it `422 Unprocessable Content`, with a `ProblemDetail` whose `detail` is the refusal's message
and whose `field` property is that path:

```java
public BigDecimal price(LineRequest line) {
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

A write that breaks a unique constraint is refused by the database at the flush, which is after the edit. The starter
answers it `409 Conflict`, with a `ProblemDetail` whose `detail` names the property and whose `field` property is its
name, where Hibernate reports which constraint failed and telescope-jpa read that constraint from Hibernate's mapping as
one covering the columns of one property of one entity: a unique constraint or index a `@Table` declares, read from the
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

Both answers apply at every endpoint of the application, not only to the ones whose bodies the starter maps: a
`repository.save` of a duplicate in a plain controller, which answered 500 before, answers 409 too. They come from
`TelescopeRefusals`, an exception resolver ordered, as `TelescopeStaleEdits` is, after the resolver that runs the
application's `@ExceptionHandler` methods, so a handler the application declares for the exception or any class it
extends, `DataIntegrityViolationException` for a duplicate among them, answers instead, whatever order its advice
declares; declaring one is how an application keeps an answer of its own. Each is found also where another layer wrapped
it, as Spring's exception translation wraps the duplicate.

## Mapped responses

A controller can return what its service produced and let the starter write the response DTO. Replace `@GetMapping` with
`@TelescopeGetMapping` and name the response type. No mapper is injected, imported or called:

```java
@RestController
class UserRestController {

  private final UserService service;

  UserRestController(UserService service) {
    this.service = service;
  }

  @TelescopeGetMapping(value = "/api/v1/users/{id}", to = UserRestDto.class)
  UserDto user(@PathVariable String id) {
    return service.findUser(id); // the client receives a UserRestDto
  }

  @TelescopeGetMapping(value = "/api/v1/users", to = UserRestDto.class)
  List<UserDto> users() {
    return service.findAll(); // a List<UserRestDto>
  }

  @TelescopePostMapping(value = "/api/v1/users", to = UserRestDto.class)
  ResponseEntity<UserDto> create(@RequestBody CreateUser request) {
    UserDto created = service.create(request);
    return ResponseEntity.created(URI.create("/api/v1/users/" + created.id())).body(created); // status and headers kept
  }
}
```

`@TelescopePostMapping`, `@TelescopePutMapping`, `@TelescopePatchMapping` and `@TelescopeDeleteMapping` do the same for
the other verbs and take every attribute of the Spring annotation they replace.

### Which mapper is used

The mapper for the pair is found once, at startup, in this order:

1. a `Mapper` bean for the pair, which the registry holds;
2. the bean of the `@Bridge` field declaring the pair;
3. a generated `@Bridge`, or else a same-name forward mapping.

A response DTO whose components match the source by name needs no mapper at all. A source component the DTO leaves out
is ignored. A DTO component with no source counterpart is `null` in the last step, and a DTO none of whose components
has one fails startup there, naming the method, the pair and the components on each side, because every body would hold
only defaults. Give a renamed component a row on a `@Bridge` field:

```java
@Bridge
static final ForwardMapper<UserDto, UserRestDto> REST = mapperForward(
  UserDto.class,
  UserRestDto.class,
  to(UserDto::fullName, UserRestDto::name)
);
```

A mapped response always names its type with `to`; one that leaves it out fails startup with the method named.

### Which mapper each body uses

Nothing at the handler names the mapper, so once every handler is resolved the starter logs one block at `INFO` under
`io.github.eschizoid.telescope.spring.web.TelescopeEndpoints`, one line per mapped response and request body, and only
where the application has one. For the order resource of the [top-level README](../README.md):

```text
Mapped bodies and the mapper each converts through:
  GET /orders OrderController#list → OrderMappers.DTO (Order → OrderDto, generated)
  POST /orders OrderController#create → OrderMappers.DTO (Order → OrderDto, generated)
  GET /orders/{number} OrderController#get → OrderMappers.DTO (Order → OrderDto, generated)
  PATCH /orders/{number} OrderController#change → OrderMappers.DTO (Order → OrderDto, generated)
```

Each line gives the HTTP method, `*` for a handler whose `@RequestMapping` names none, and the path the handler
declares, as Spring MVC matches it and without the context path, then the controller class and the method, the concrete
class also for a method an interface or a base class declares, and for a request body the parameter it is read into, as
`OrderController#create(order)`. After the arrow comes the mapper, whose kind `EndpointMapper.Kind` names:

| The line names                | Kind        | When                                                                                    |
| ----------------------------- | ----------- | --------------------------------------------------------------------------------------- |
| `OrderMappers.DTO`            | `FIELD`     | the bean of the `@Bridge` field declaring the pair, by the bean's name                  |
| `bean orderMapper`            | `BEAN`      | a `Mapper` bean of the application's own, by the bean's name                            |
| `a Mapper the registry holds` | `REGISTRY`  | a `Mapper` a `TelescopeMapperRegistry` the application built itself holds, with no name |
| `OrderBridge`                 | `BRIDGE`    | the generated bridge of a `@Bridge` on a class, which a pair with no bean falls back to |
| `same-name mapping`           | `SAME_NAME` | the runtime mapping that pairs properties by name, where nothing else maps the pair     |

In brackets come the pair, `generated` where the mapper runs a generated bridge and `runtime` where it runs the runtime
mapper, which a `@Bridge` field's bean also does when the bridge on the class path was generated from other rows than
the field holds, and the services a field's bean is bound to, as `bound to Catalog`. Raise the logger's level to `WARN`
to leave the block out.

Inject `TelescopeEndpoints` to ask the same from a test or a debugger: `all()` lists each body as an `EndpointMapper`
record holding the line's parts, sorted by path, then HTTP method, then handler, and `toString()` is the block.

```java
@Test
void everyOrderResponseRunsTheGeneratedDto(@Autowired TelescopeEndpoints endpoints) {
  assertThat(endpoints.all())
    .filteredOn((endpoint) -> endpoint.target() == OrderDto.class)
    .extracting(EndpointMapper::kind, EndpointMapper::name, EndpointMapper::runs)
    .containsOnly(tuple(EndpointMapper.Kind.FIELD, "OrderMappers.DTO", OpticNode.Runs.GENERATED));
}
```

### Return types

| The method returns          | The client receives                                                   |
| --------------------------- | --------------------------------------------------------------------- |
| `S`                         | `T`                                                                   |
| `List<S>` / `Collection<S>` | `List<T>`, in order                                                   |
| `Set<S>`                    | `Set<T>`, in iteration order                                          |
| `Optional<S>`               | `Optional<T>`                                                         |
| `Page<S>`                   | `Page<T>`, with the paging kept                                       |
| `ResponseEntity` of any row | the same entity, status and headers kept, with its body mapped by row |

`null`, an empty `Optional` and a `ResponseEntity` with no body are written as they are, and so is a body of another
type, such as the `ProblemDetail` that `ResponseEntity.of(problem).build()` returns. Any other return type fails startup
with the method named, and so does a handler on a `@Controller` that is not a `@RestController` and has no
`@ResponseBody`.

### What stays the same

Only the HTTP response is mapped. A Java caller of the method, a test or another bean, still receives the `UserDto` it
returned. `ResponseBodyAdvice`, `@JsonView` and content negotiation see the response type, as if the method had declared
it. With springdoc on the classpath, the API documentation shows the response type, in the default document and in every
`GroupedOpenApi` group.

### In a transaction

A handler that runs in a transaction, `@Transactional` on the method or on its class, has its response mapped inside
that transaction, before it commits: the persistence context is flushed, then the value is mapped while it is still
open. A response type that reads a lazy collection or a lazy `@ManyToOne` reads it there, with `spring.jpa.open-in-view`
off, and it carries what the commit writes, such as the version the flush increments and the identifiers of new
elements. A read-only transaction is not flushed, nor one marked for rollback, so the response carries no version the
database will not hold. The handler still returns the entity; only the body Spring MVC writes is the mapped value. A
mapped handler cannot be asynchronous: a `CompletableFuture`, `DeferredResult` or `Callable` return type is refused at
startup, as is every generic type but the shapes a mapped response takes, a reactive one included, so its value is
always there while its transaction is, and is mapped on the thread that holds it.

```java
@Transactional
@TelescopePatchMapping(value = "/orders/{number}", to = OrderDto.class)
Order change(@PathVariable String number, @Valid @RequestBody OrderChanges changes) {
  return edits.patchInto(orders.findByNumber(number), changes); // OrderDto reads the lazy lines in the transaction
}
```

The starter adds its advice to the controller's transaction proxy, immediately inside the transaction interceptor,
whatever order `@EnableTransactionManagement` declares. Where it cannot, the response is mapped after the transaction
ends, where Spring MVC writes it, and a lazy association the response type reads needs the persistence context open past
the transaction. At startup each mapped handler that declares a transaction and cannot be advised is logged at `WARN`
under `io.github.eschizoid.telescope.spring.web.TransactionalResponses`, with the reason: its proxy is frozen, or its
transaction is woven rather than applied by a proxy, as with `@EnableTransactionManagement(mode = AdviceMode.ASPECTJ)`.

A transaction the handler begins in its own body, with a `TransactionTemplate` or by calling a `@Transactional` service,
has ended by the time the handler returns, so the response is mapped after it, and nothing is logged, since it cannot be
seen from outside the method. The value is then mapped in the persistence context Open Session In View keeps open for
the request, which Spring Boot turns on by default (`spring.jpa.open-in-view`): a lazy association the response type
reads is loaded there, and the version is the one the service's commit wrote. Spring Boot logs a warning at startup
while the property is left to its default; setting `spring.jpa.open-in-view=true` yourself silences it. With it off,
that read fails with a `LazyInitializationException` after the service has committed: a POST or a PATCH is written, but
the client gets 500, so it cannot tell the write succeeded. Put `@Transactional` on the handler too, so the transaction
spans the method and the mapping.

```java
@Service
@Transactional
class OrderService {

  Order change(String number, OrderChanges changes) {
    return edits.patchInto(orders.findByNumber(number), changes);
  }
}

@TelescopePatchMapping(value = "/orders/{number}", to = OrderDto.class)
Order change(@PathVariable String number, @Valid @RequestBody OrderChanges changes) {
  return service.change(number, changes); // OrderDto reads the lazy lines through Open Session In View
}
```

A page of entities is mapped one at a time, so a response type that reads a lazy association reads it per entity:
mapping a page of orders whose `OrderDto` names each order's customer and lines loads each order's lines with a query of
its own, and each customer the first time an order of the page names it. Fetch what the response reads in the
repository's query, with a fetch join or an entity graph, when that matters.

### On the module path

On the module path, open the package that holds your controllers and the types they return and map to every module, with
an unqualified `opens`. Spring invokes the handler, Jackson writes the response type, and telescope's runtime mapper
reads the source. The `opens ... to io.github.eschizoid.telescope.internal` that
[docs/codegen.md](../docs/codegen.md#jpms--modular-consumers) describes covers only the last of the three.

```java
module com.acme.app {
  requires io.github.eschizoid.telescope.spring;
  requires spring.web;

  opens com.acme.api;
}
```

Spring's jars are automatic modules, which declare no dependencies, so a `java -m` launch may need
`--add-modules ALL-MODULE-PATH` to bring in the modules they load, such as commons-logging.

## Mapped request bodies

The same idea works on the way in. Replace `@RequestBody` with `@TelescopeRequestBody`, name the type the client sends,
and the handler receives the type it works with:

```java
@TelescopePostMapping(value = "/api/v1/users", to = UserRestDto.class)
ResponseEntity<UserDto> create(@TelescopeRequestBody(from = CreateUserRestRequestDtoV1.class) @Valid UserDto user) {
  UserDto created = service.create(user);
  return ResponseEntity.created(URI.create("/api/v1/users/" + created.id())).body(created);
}
```

The body is read as `CreateUserRestRequestDtoV1` by Spring's own `@RequestBody` machinery, so content negotiation,
`RequestBodyAdvice`, a `415` for an unsupported content type and a `400` for malformed JSON all behave as before.
`@Valid` validates the body as read, against the constraints on the wire DTO, and a failure is the usual `400`
(`MethodArgumentNotValidException`) before anything is mapped. The parameter may be `T`, `List<T>`, `Collection<T>` or
`Set<T>`; a `null` element stays `null`.

When the handler needs the body as sent as well, for example to log a field the domain type does not carry, take a
`TelescopeRequest`. Its type arguments name both types, so it needs no annotation:

```java
@PostMapping("/api/v1/users/audit")
UserDto audit(@Valid TelescopeRequest<CreateUserRestRequestDtoV1, UserDto> request) {
  log.info("client {}", request.original().clientRef());
  return service.create(request.mapped());
}
```

The mapper is found at startup in the same order as for responses.

`required = false` lets a request without a body reach the handler as `null`; by default a missing body is a `400`.
These fail startup with the parameter named:

- no `from` on the plain form;
- `from` on a `TelescopeRequest`, whose first type argument is the wire type;
- a `TelescopeRequest` without two concrete type arguments;
- a parameter type other than `T`, `List<T>`, `Collection<T>` or `Set<T>`;
- `@RequestBody` next to `@TelescopeRequestBody`;
- a pair with no mapper or generated bridge where no component of the parameter's type is named like one of the wire
  type.

With springdoc on the classpath, the operation's request body shows the wire type, and no query parameter is derived
from the handler's argument.

## Jackson

With [`telescope-jackson`](../jackson/README.md) on the classpath, the starter installs a `TelescopeModule` in Spring
Boot's `JsonMapper`, so Jackson reads and writes a domain type in the wire shape a mapper converts it from. The module
carries only the mappers a `TelescopeModuleCustomizer` bean adds, in `@Order` order. A `Mapper` bean is not a JSON
converter on its own: a mapper between an entity and a DTO would otherwise change how every such entity is written.

```java
@Bean
TelescopeModuleCustomizer wireShapes() {
  return (module) -> module.add(ContactMappers.WIRE);
}
```

A `TelescopeModule` bean of your own replaces the starter's. Mapped responses and request bodies are unaffected: they
map between the types they name, and the module maps only the domain types it carries.

## Configuration

| Property                           | Default | Effect                                                                                                                  |
| ---------------------------------- | ------- | ----------------------------------------------------------------------------------------------------------------------- |
| `telescope.registry.fail-fast`     | `true`  | When `true`, `registry.get(...)` throws `IllegalArgumentException` for a missing pair. When `false`, it returns `null`. |
| `telescope.default-write-strategy` | none    | Bound by `TelescopeProperties`, but nothing reads it yet, so setting it has no effect.                                  |

`fail-fast` changes only what `get` does. `find` and `contains` behave the same either way, and a duplicate pair fails
at startup either way.

```yaml
telescope:
  registry:
    fail-fast: false # get returns null for a missing pair instead of throwing
```

## Example application

[`examples/demo/spring`](../examples/demo/spring/README.md) is an order service built on this starter, with JPA over H2.
Most of its handlers return entities and name the response types with `@TelescopeGetMapping` and its siblings, it takes
the version 2 request through `@TelescopeRequestBody`, and imports a partner's orders through the injected bean of a
`@Bridge` field whose line mapper cleans each SKU.

## Quarkus

[`telescope-quarkus`](../quarkus/README.md) offers the same registry through CDI, and registers every `@Bridge` field as
a CDI bean there.

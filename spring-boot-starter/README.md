# telescope-spring-boot-starter

The Spring Boot starter for [telescope](../README.md) collects every `Mapper<A, B>` bean in the application context into
a `TelescopeMapperRegistry`, so a service can look a mapper up by its source and target class. It also lets the
`telescope-codegen` annotation processor turn an interface annotated with `@TelescopeMapper` or `@TelescopeTransformer`
into a Spring bean that you inject like any other. In a Spring MVC application, `@TelescopeGetMapping` and its siblings
map a controller's response to a DTO, and `@TelescopeRequestBody` maps a request body to the type the handler takes,
with no mapper at the endpoint.

The starter is compiled and tested against Spring Boot 4.1.1 and needs Java 21 or later. It registers itself through
Spring Boot's autoconfiguration, so there is no `@Enable...` annotation to add.

## Install

Add the starter as a dependency. Add `telescope-codegen` as an annotation processor when you use `@TelescopeMapper`,
`@TelescopeTransformer` or `@Bridge`. The registry on its own needs only the starter. Use the same telescope version for
both artifacts.

```kotlin
// Gradle
dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.1.1"))
    implementation("io.github.eschizoid:telescope-spring-boot-starter:2.3.0")
    annotationProcessor("io.github.eschizoid:telescope-codegen:2.3.0")
}
```

The `platform(...)` line imports Spring Boot's dependency versions, and you can leave it out when your build already
applies the Spring Boot plugin or imports the same BOM.

```xml
<!-- Maven -->
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-spring-boot-starter</artifactId>
  <version>2.3.0</version>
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
            <version>2.3.0</version>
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

## Mappers whose rows call a service

A row can call a bean of the application, `compute(OrderLine::getUnitPrice, service(Catalog::price))`, while the mapper
field stays a `static final` declaration. For every `@Bridge` field whose rows call a service, its own or through a
mapper it converts through, the starter registers one singleton bean of the field's declared type, bound to the
context's bean of each service, so a class takes it the way it takes its repository:

```java
@RestController
@RequiredArgsConstructor
class OrderController {

  private final OrderRepository orders;
  private final EditMapper<OrderChanges, Order> edits; // OrderMappers.EDITS, bound to the Catalog bean
}
```

- The bean is found from the provider the `@Bridge` processor generated for the field, which `ServiceLoader` lists; the
  field's value is read through the provider, so nothing is scanned or read reflectively. A field the processor never
  saw has no bean; bind it with `with(...)`.
- Each bean is built with the other singletons at startup. No bean of a service type, or two with none `@Primary`, fails
  startup naming the field, the row and the service.
- The bean is named after the field, `OrderMappers.EDITS`, which `@Qualifier("OrderMappers.EDITS")` takes where two
  modules declare a field of one type. Two fields giving one name fail startup naming both classes.
- A `Mapper<A, B>` field's bean joins the registry under its pair. A mapped response or request body whose pair a
  `ForwardMapper` or `EditMapper` field with services declares converts through that field's bean's `forward`; a mapper
  bean the application declares itself and leaves unbound fails startup with the method and the row named. A generated
  `@TelescopeMapper` bean over the pair converts through the field's bean too.
- The field's bean holds the service bean the context hands it at startup, once. A `@RequestScope` or `@SessionScope`
  bean is handed as its scoped proxy, so each call reaches the instance of the current request or session. A `prototype`
  bean is created once, for the field's bean, and every call goes through that one instance; a service that has to be
  new per call is the wrong shape for a row, and belongs in a `@RequestScope` bean.
- The field beans are registered with an instance supplier, which Spring AOT does not process. Spring AOT, and a Spring
  native image built through it, are not supported for an application with a field whose rows call a service.

Outside a container, `OrderMappers.EDITS.with(catalog)` returns the bound copy a test needs.

## A stale edit answers 409

An edit mapper with telescope-jpa compares the version a request sends with the one the entity it writes into holds, and
refuses a stale edit with telescope-jpa's `StaleEditException` before writing anything, as
[telescope-jpa's README](../jpa/README.md) shows. The starter answers that exception `409 Conflict`, with a
`ProblemDetail` whose `detail` is the refusal's message:

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "OrderLine 42 has changed since the edit read it: OrderLine.version is 4, and the edit sends 3. Read it again and resend the edit."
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

## Generated mapper and transformer beans

`@TelescopeMapper` and `@TelescopeTransformer` are declared in `telescope-core`, and so are the interfaces your beans
extend. None of them depends on Spring. The `TelescopeMapperProcessor` in `telescope-codegen` writes a class named
`<Interface>Impl` next to each annotated interface and marks it `@Component`, so the interface needs to sit in a package
that your application's component scan covers. If neither Spring nor CDI is on the classpath of the module that declares
the interface, the processor stops with this error on the interface:

```
@TelescopeMapper generates a Spring component or a CDI bean; add telescope-spring-boot-starter or telescope-quarkus to the classpath of the module that declares this interface
```

The same processor writes a CDI bean instead in a Quarkus application (see the [Quarkus guide](../quarkus/README.md)).
It picks the container by the telescope starter on the classpath, so with this starter present it writes a Spring
component even when `jakarta.enterprise.cdi-api` arrives on the classpath through another dependency. With no telescope
starter, Spring's annotations still give a Spring component, whatever CDI annotations sit beside them. Only a module
with both telescope starters is refused until you choose the bean model with a compiler option. The same option
overrides the starter in any build:

```kotlin
// Gradle
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Atelescope.beans=spring")
}
```

The examples below use these imports:

```java
import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.annotations.TelescopeMapper;
import io.github.eschizoid.telescope.annotations.TelescopeTransformer;
import io.github.eschizoid.telescope.conversion.MapperBuilder;
import io.github.eschizoid.telescope.inject.TelescopeCustomizer;
import io.github.eschizoid.telescope.inject.TelescopeProjection;
import io.github.eschizoid.telescope.inject.TelescopeTransformation;
import io.github.eschizoid.telescope.inject.Transformation;
```

### Step by step

Each step adds one annotation or override to the step before it. `QuickstartExamplesTest` in this module compiles and
runs the same code.

**1. Describe the conversion with `@Bridge`, and inject it with `@TelescopeMapper`.** `@Bridge` makes the processor
write a `CustomerBridge` class at compile time. `@TelescopeMapper` on an interface with one `map` method makes the
processor write a Spring bean whose `map` calls that bridge:

```java
@Bridge(CustomerDto.class)
public record Customer(String name, Contact contact) {}

public record Contact(String email) {}

public record CustomerDto(String name, Contact contact) {}

@TelescopeMapper(from = Customer.class, to = CustomerDto.class)
public interface CustomerMapper {
  CustomerDto map(Customer customer);
}

@Service
class CustomerController {

  private final CustomerMapper mapper;

  CustomerController(CustomerMapper mapper) {
    this.mapper = mapper;
  }

  CustomerDto show(Customer customer) {
    return mapper.map(customer);
  }
}
```

**2. Map both ways with `TelescopeProjection`.** An interface that extends `TelescopeProjection<S, T>` gets `map`,
`forward`, `backward` and `patch`, and the annotation no longer needs `from` and `to`:

```java
@TelescopeMapper
public interface CustomerProjection extends TelescopeProjection<Customer, CustomerDto> {}

CustomerDto dto = projection.map(customer);

Customer back = projection.backward(dto); // equal to customer

Customer patched = projection.patch(customer, new CustomerDto("Bea", null));
// patched is Customer("Bea", customer.contact()): the field the partial leaves null keeps its value
```

`patch` calls the bridge's own `patch`, which keeps every field of the base that the partial leaves null.

**3. Clean up the source before mapping with `@TelescopeTransformer`.** A transformer is a typed path into the source
plus what to do at that path. The `Transformation` holds a default for a null value and an operation for a non-null
value. List the transformer on the mapper, and Spring injects it into the mapper bean:

```java
@TelescopeTransformer
public interface CustomerEmailTransformer extends TelescopeTransformation<Customer, String> {
  @Override
  default Telescope<Customer, String> path() {
    return Telescope.of(Customer.class).field(Customer::contact).field(Contact::email);
  }

  @Override
  default Transformation<String> transform() {
    return new Transformation<>("unknown@example.com", (email) -> email.strip().toLowerCase(Locale.ROOT));
  }
}

@TelescopeMapper(transformers = CustomerEmailTransformer.class)
public interface NormalizedCustomerProjection extends TelescopeProjection<Customer, CustomerDto> {}
```

The projection maps an email of `" ADA@EXAMPLE.COM "` to `"ada@example.com"` and a null email to
`"unknown@example.com"`. A null `contact` stays null, because there is no email to change. The customer passed in is
never modified. The transformer is also a bean of its own, so `email.apply(customer)` returns a cleaned copy and
`email.path().read(customer)` reads the raw value.

**4. Rename fields and add values with typed rows in `translate`.** When the target's field names differ from the
source's, or the target needs values the source does not hold, override `translate`. Each row names its fields with
method references, so an IDE rename updates the row and a type mismatch fails the build:

```java
public record CustomerSummary(String displayName, String source, Instant generatedAt) {}

@TelescopeMapper
public interface CustomerSummaryProjection extends TelescopeProjection<Customer, CustomerSummary> {
  @Override
  default void translate(MapperBuilder<Customer, CustomerSummary> mapping) {
    mapping
      .from(Customer::name)
      .to(CustomerSummary::displayName)
      .add(
        drop(Customer::contact),
        constant(CustomerSummary::source, "crm"),
        compute(CustomerSummary::generatedAt, Instant::now)
      );
  }
}
```

`drop`, `constant` and `compute` are static methods on `io.github.eschizoid.telescope.mapping.Mapping`. A projection
that converts both ways pairs every property, so `contact`, which the summary does not hold, is dropped by name. A
projection that overrides `translate` maps through a core `Mapper` instead of the bridge, in every direction and in
`patch`. On a `@Bridge` field the same rows declare the pair's generated bridge, which a projection with no `translate`
override calls.

### Bridge or core mapper

The processor picks what the generated bean maps through when it compiles the interface:

- A projection whose pair has a generated `@Bridge` and no `translate` override calls the bridge. The bridge's rows and
  settings apply.
- A projection that overrides `translate`, directly or through a parent interface, builds a core `Mapper` once, when
  Spring constructs the bean. The `translate` rows are layered over same-name matching, and the bridge is not used even
  when one exists.
- A projection with no bridge and no override also builds a core `Mapper`, from same-name matching alone.
- An interface that declares only `map` always calls the bridge, and compilation fails with
  `@TelescopeMapper requires a generated @Bridge for <Source> -> <Target>` when there is none.

The processor finds a bridge declared on the source class, a bridge that a carrier class or a `@Bridge` field declares
anywhere in the same compilation, or a bridge compiled into a dependency under one of the source's own names
(`<Source>Bridge` or `<Source>To<Target>Bridge`, in the source's package). It cannot find the bridge of a carrier class
or a `@Bridge` field compiled into another module, because `@Bridge` is not kept in class files. For such a pair an
interface that declares only `map` fails to compile, and a projection maps through a core `Mapper` and says so in a
compiler note. Overriding `translate` makes that choice explicit and silences the note.

The source and target may share a simple name, as an entity `domain.Item` and a DTO `api.Item` do. The generated bean
then writes those two types by their qualified names.

### What a projection does

A `TelescopeProjection<S, T>` bean offers the operations of a core `Mapper<S, T>`:

- `map` and `forward` run the transformers in order and then map. A null source maps to null.
- `backward` maps the target back to the source. Transformers do not run in that direction.
- `patch(base, partial)` copies `base` and writes over it every reference field that `partial` sets to a non-null value,
  and every primitive field of `partial`, even one that holds 0 or `false`. Transformers do not run. A projection over a
  bridge calls the bridge's `patch`, and one over a core `Mapper` calls `Mapper.patch`, as described under
  [Patching](#patching).
- `translate(MapperBuilder<S, T>)` accepts the same rows as `Telescope.mapperBuilder(...)`. `from(...).to(...)` pairs
  two accessors, and `add(...)` takes any `MapStep`, such as `constant` and `compute` from `Mapping`, `nullSourceValues`
  from `NullHint`, or `writeBeans` from `WriteHint`.

### Patching

A projection that maps through a bridge patches through the bridge's `patch`, and one that maps through a core `Mapper`
through `Mapper.patch`. Either returns a new object every time, even when the partial is null or sets no field. Only a
null `base` returns null. The copy is shallow. A field the partial leaves null keeps the object that `base` holds, so
changing a nested mutable object or list in the result also changes it in `base`. On a core `Mapper`, a source type that
no write strategy can build, such as an enum or a sealed interface, makes `patch` throw `UnsupportedOperationException`.

```java
@TelescopeMapper
public interface CustomerProjection extends TelescopeProjection<Customer, CustomerDto> {}

Customer base = new Customer("Ada", new Contact("ada@example.com"));

Customer patched = projection.patch(base, new CustomerDto("Bea", null));
// patched is Customer("Bea", Contact("ada@example.com")), and patched.contact() is base.contact()
```

### A mapper with only `map`

An interface that does not extend `TelescopeProjection` declares `map` and nothing else. It names the pair with `from`
and `to`, which must be given together. It has no `forward`, `backward` or `patch`, and customizers cannot add
transformers to it. It still accepts `transformers`, which run in order before the bridge:

```java
@TelescopeMapper(from = Customer.class, to = CustomerDto.class, transformers = CustomerEmailTransformer.class)
public interface NormalizedCustomerMapper {
  CustomerDto map(Customer customer);
}
```

Use this form when you only need an injectable wrapper around an existing bridge.

### Registering transformers from configuration

When the transformers depend on configuration, declare a `TelescopeCustomizer` bean whose type argument is the
projection interface. Spring matches the customizer to the projection by that type, so you need no bean names,
`@Qualifier` or second projection bean:

```java
@TelescopeMapper
public interface ConfiguredCustomerProjection extends TelescopeProjection<Customer, CustomerDto> {}

@Configuration
class ProjectionConfig {

  @Bean
  TelescopeCustomizer<ConfiguredCustomerProjection> customerTransformers(CustomerEmailTransformer email) {
    return (projection) -> projection.addTransformer(email);
  }
}
```

Spring runs the customizers while it constructs the projection, after the transformers listed on `@TelescopeMapper`.
When several customizers target the same projection, they run in `@Order` order. A customizer only ever receives the
projection named in its type argument. Once construction ends, the transformer list is fixed, and a later call to
`addTransformer` throws `IllegalStateException`. Calling `map` from inside a customizer also throws
`IllegalStateException`, because the list is not fixed yet.

### How a transformation behaves

A path can reach several values, and `apply` transforms every one of them in traversal order:

```java
public record Directory(List<Customer> customers) {}

@TelescopeTransformer
public interface DirectoryNamesTransformer extends TelescopeTransformation<Directory, String> {
  @Override
  default Telescope<Directory, String> path() {
    return Telescope.of(Directory.class).each(Directory::customers).field(Customer::name);
  }

  @Override
  default Transformation<String> transform() {
    return new Transformation<>("(unnamed)", (name) -> name.toLowerCase(Locale.ROOT));
  }
}
```

The default and the operation follow these rules:

- The operation runs once for each non-null value, including an empty string. A null value is replaced by the default,
  and the default may itself be null.
- A path through a null intermediate object, such as a null `contact`, or through an empty list, reaches no value, so
  nothing is created or changed. A null customer in the list has no name to change.
- To change a whole collection, point the path at the collection, for example
  `TelescopeTransformation<Directory, List<Customer>>`. An empty list is a non-null value, so the operation runs on it.
- Every call with a null value writes the same default instance into its result. Use an immutable default, and keep the
  operation thread safe, because the singleton bean shares both.

`TelescopeTransformation<S, A>` also inherits `read`, `find`, `toList`, `set` and `update` from `TelescopePath<S, A>`.
`apply(source)` uses the declared transformation. `update(source, fn)` takes a function you pass for a one-off edit, and
`path()` gives you the whole Telescope API.

The generated bean calls `path()` and `transform()` once, when Spring constructs it, and fails bean creation if either
returns null. Neither method may depend on field injection.

### Bean names, scope and interface rules

The generated class is a singleton `@Component`. Without a name, Spring names it after the class, for example
`customerProjectionImpl`. Pass a name as the annotation's `value`, as in `@TelescopeMapper("customers")` or
`@TelescopeTransformer("emailCleaner")`, and inject that bean with `@Qualifier("customers")`.

The processor checks the interface at compile time and reports an error when a rule is broken:

- The interface must be top level, non-generic and non-sealed. The source and target types must not be generic either.
- A mapper interface needs exactly one abstract method, named `map`, that takes the source and returns the target. The
  method can be inherited from a generic parent interface.
- Each class in `transformers` must be a `TelescopeTransformation` whose source type is the mapper's source type.
- A transformer interface needs default `path()` and `transform()` methods, which it can inherit from a parent
  interface, and no other abstract method. A name ending in `Transformer` is a convention that the processor does not
  check.

### Generated beans and the registry

Generated beans are not added to `TelescopeMapperRegistry`. `TelescopeProjection` does not extend `Mapper`, and the
registry indexes only `Mapper` beans. Inject a projection by its interface type, and use the registry for lookups over
plain `Mapper` beans.

### Native image

A generated mapper that calls a bridge makes a plain method call to the generated `<Source>Bridge` and needs no
native-image configuration for the mapping. A projection that builds a core `Mapper` uses the runtime path, so its
source and target types need the same reflection registration as any runtime-mapped type, for example through Spring's
`@RegisterReflectionForBinding`. A transformer path built with `.field(Type::accessor)` is a runtime path too. Telescope
reads the field name from the method reference, so the class that holds the method reference goes in
`serialization-config.json`. See [`docs/native-image.md`](../docs/native-image.md) for what each path needs.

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

1. a `@TelescopeMapper` projection for the pair;
2. a `Mapper` bean for the pair;
3. a generated `@Bridge`, or else a same-name forward mapping.

A response DTO whose components match the source by name needs no mapper at all. A source component the DTO leaves out
is ignored. A DTO component with no source counterpart is `null` in the last step, and a DTO none of whose components
has one fails startup there, naming the method, the pair and the components on each side, because every body would hold
only defaults. Give a renamed component a projection:

```java
@TelescopeMapper
interface UserRestDtoProjection extends TelescopeProjection<UserDto, UserRestDto> {
  @Override
  default void translate(MapperBuilder<UserDto, UserRestDto> mapping) {
    mapping.from(UserDto::fullName).to(UserRestDto::name);
  }
}
```

Two candidates for one pair fail startup, and the message lists them. The endpoint picks one with `using`, which also
supplies the response type, so `to` can be left out:

```java
@TelescopeGetMapping(value = "/api/v1/users/{id}/summary", using = UserSummaryProjection.class)
UserDto summary(@PathVariable String id) { ... }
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

The mapper is found at startup in the same order as for responses. With two candidates, `using` picks one, on either
form; on the plain form it also supplies the wire type, so `from` can be left out:

```java
UserDto create(@TelescopeRequestBody(using = CreateUserV1Projection.class) UserDto user)
UserDto audit(@TelescopeRequestBody(using = CreateUserV1Projection.class) TelescopeRequest<CreateUserRestRequestDtoV1, UserDto> request)
```

`required = false` lets a request without a body reach the handler as `null`; by default a missing body is a `400`.
These fail startup with the parameter named:

- neither `from` nor `using` on the plain form;
- `from` on a `TelescopeRequest`, whose first type argument is the wire type;
- a `TelescopeRequest` without two concrete type arguments;
- a parameter type other than `T`, `List<T>`, `Collection<T>` or `Set<T>`;
- `@RequestBody` next to `@TelescopeRequestBody`;
- a `using` projection that does not map the wire type to the parameter's type, and two mappers without `using`;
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
the version 2 request through `@TelescopeRequestBody`, and imports a partner's orders through a generated
`@TelescopeMapper` and `@TelescopeTransformer` bean.

## Quarkus

[`telescope-quarkus`](../quarkus/README.md) offers the same registry through CDI, and `@TelescopeMapper` and
`@TelescopeTransformer` interfaces become CDI beans there.

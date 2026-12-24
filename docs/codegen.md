# Compile-time codegen

> This page shows the older form of a mapper, `Telescope.mapper(...)` and `@Bridge` fields. New mappers are written as
> `map(...).to(...)`, which [mappers](mapping.md) explains.

The `@Focus` / `@BeanFocus` / `@Bridge` processors: what they generate, how to install them, processor ordering with
Lombok, and the JPMS story. [← back to README](../README.md)

## Compile-time, reflection-free navigation (`@Focus` / `@BeanFocus`)

The reflection-based `Telescope.of(User.class).field(User::name)` path resolves the field name at runtime — fast enough
for ordinary use (~100 ns), but a typo or a rename surfaces at runtime instead of compile time. Annotate the types you
navigate with `@Focus` (records) or `@BeanFocus` (POJOs) and add the processor to your build; for each annotated type
the processor emits a sibling **fluent typed path navigator** that reads like the runtime DSL but is fully
compile-checked: every read/rebuild is a direct method-ref + constructor call; the only reflection left is a one-time,
cached method-reference decode when the path object is first built.

**Same path, two ways.** The two surfaces produce the same terminal `Telescope<Company, String>` and the same `update`
result — they only differ in _when_ the path is resolved (runtime vs `javac`) and _how_ it's dispatched (reflection vs
direct method-ref + constructor calls). On the [benchmarks](../benchmarks/README.md), the reflective deep-field path
runs ~5.8x slower than the codegen lens path it desugars to ([current numbers](../benchmarks/README.md)).

```java
// Reflective — runtime resolution, ~100 ns per field hop
Telescope.of(Company.class)
  .each(Company::departments).each(Department::teams)
  .each(Team::users).field(User::email)
  .update(company, String::toLowerCase);

// Compile-time — same Telescope, generator-built, direct method-ref + constructor calls
CompanyTelescope.of()
  .departments().each().teams().each()
  .users().each().email()
  .update(company, String::toLowerCase);
```

```java
import io.github.eschizoid.telescope.annotations.Focus;

@Focus record Address(String city, String zip) {}
@Focus record User(String name, int age, Address address) {}
@Focus record Team(String name, List<User> users) {}
@Focus record Company(String name, List<Team> teams) {}

// Generated: <X>Telescope<R> per annotated type plus a step class per collection-shaped component.
// Usage reads like the reflective DSL — but every hop is type-checked by javac and every read /
// rebuild is a direct method-ref + constructor call:
final Telescope<Company, String> userNames = CompanyTelescope.of()
  .teams().each()        // step over List<Team> → TeamTelescope<Company>
  .users().each()        // step over List<User> → UserTelescope<Company>
  .name();               // terminal Telescope<Company, String>

final Company shouted = userNames.update(company, String::toUpperCase);

// Single fields are just as direct:
UserTelescope.of().address().city().update(alice, String::toUpperCase);
```

Each scalar component yields a terminal `Telescope<R, T>`; each sub-record component (also `@Focus`-annotated) yields a
`<Sub>Telescope<R>` navigator to keep navigating; each container component yields a small step class whose `.each()`
(List/Set/Iterable), `.eachValue()` (Map values, keys preserved), or `.whenPresent()` (Optional) returns the element's
navigator when the element is itself annotated, or a terminal `Telescope` otherwise. At any hop, `.get()` returns the
current `Telescope` — so a step or navigator _is_ a navigator, but every leaf is the same `Telescope<R, X>` value the
reflective DSL gives you.

**Ops at every hop, effects included.** Every generated navigator and `Step` also forwards the full `Telescope`
operation surface — `read` / `find` / `toList` / `count` / `exists` / `set` / `update` / `updateIndexed` /
`toListIndexed` / `then` plus the four effect methods `updateAsync` (with or without `Executor`) / `updateOptional` /
`updateEither` / `updateValidated`. You don't need to terminate with `.get()` first; the navigator stands in for the
wrapped Telescope at any intermediate hop. So
`CompanyTelescope.of().teams().each().users().each().updateAsync(company, svc::lookup, pool)` returns a
`CompletableFuture<Company>` directly, with the effect threaded through the generated chain.

**Bridge hops — conversion as a navigator step.** If a type carries both `@Focus`/`@BeanFocus` (so it has a `*Telescope`
navigator) and `@Bridge(Target.class)` (so it has a `*Bridge.BRIDGE`), the navigator gains a fluent **`as<Target>()`**
method that chains the bridge in. The navigator becomes a single compile-checked surface for _both_ navigation _and_
conversion, crossing paradigms naturally (record↔record, record↔POJO, POJO↔POJO):

```java
@Focus
@Bridge(UserDto.class)
record UserEntity(String id, String email) {}

@Focus
record UserDto(String id, String email) {}

// Navigate through the bridge into a target field, then update. The conversion round-trips, so the
// result is a new UserEntity:
final UserEntity lowered = UserEntityTelescope.of()
  .asUserDto() // → UserDtoTelescope<UserEntity>
  .email() // → Telescope<UserEntity, String>
  .update(entity, String::toLowerCase);
```

The return type degrades to a terminal `Telescope<R, Target>` when the target isn't itself annotated (so there's no
`<Target>Telescope` navigator to chain into). The reverse direction has no navigator-level hop yet — build it from the
bridge function: `Telescope.of(Target.class).as(SourceBridge.BRIDGE_FN::backward, SourceBridge.BRIDGE_FN::forward)`, or
annotate the target with its own `@Bridge`.

Gradle wiring:

```kotlin
implementation("io.github.eschizoid:telescope-core:2.5.0")
annotationProcessor("io.github.eschizoid:telescope-codegen:2.5.0")
```

`@Focus` and `@BeanFocus` are source-retention and inert without the processor, so annotating costs nothing if you don't
wire up codegen. Only top-level records / classes are supported (the generated top-level navigator can't reference a
nested type's constructor).

**`@BeanFocus` — the POJO analog.** Same surface as `@Focus`, applied to a POJO with a static `builder()`, a public
constructor whose parameters are named after its properties, or a no-arg constructor + `setX` setters. The navigator
rebuilds through the first of those the POJO offers, in that order, which is the order runtime `Telescope.ofBean` takes;
the runtime can match a constructor's parameters by name only when the class is compiled with `-parameters` or `-g`. A
POJO that exposes none of them is a compile error. Neither path writes a private field. The runtime `ofBean` 3-level
path runs an order of magnitude slower than a generated `@Bridge` conversion in the benchmark — the navigator gets you
the same reflection-free win for navigation.

```java
import io.github.eschizoid.telescope.annotations.BeanFocus;

@BeanFocus public class UserBean { /* getId/getEmail + setters, or a static builder() */ }

// Generated alongside: UserBeanTelescope<R> with the same fluent surface as a record navigator.
UserBeanTelescope.of().email().update(user, String::toLowerCase);   // direct getter + setter dispatch
```

## A generated mapper declared on its field (`@Bridge`)

`@Bridge` on a `static final` field initialised by `Telescope.mapper(...)` or `Telescope.mapperForward(...)` is the
whole declaration of a generated mapper. The processor reads the rows of that call and compiles them into a bridge named
after its pair, in the package of the class declaring the field (`UserToUserDtoBridge` for `User.DTO`), and the factory
returns a mapper over that bridge when the field is initialised. Nothing references the generated class.

```java
import static io.github.eschizoid.telescope.Telescope.mapper;
import static io.github.eschizoid.telescope.mapping.Mapping.*;

public record User(Long id, String email, String nickname, String passwordHash, Address address) {
  @Bridge
  static final TwoWayMapper<User, UserDto> DTO = mapper(
    User.class,
    UserDto.class,
    to(User::id, UserDto::userId), // a rename
    to(User::email, UserDto::contact, EmailFn.class), // a rename converted by one BridgeFn
    toOrElse(User::nickname, UserDto::nickname, "anonymous"),
    via(User::address, UserDto::address, Address.DTO),
    drop(User::passwordHash)
  );
}
```

The field can sit on the source, as here, or with other mappers in a class or an interface of their own, whose fields
are `static final` without saying so.

The rows the processor compiles are `to` (with no converter, with a forward and a backward method reference, or with one
`BridgeFn` class or `static final` field), `toOneWay`, `toOrElse`, `toOrElseGet`, `via` naming another `@Bridge` field
or a class's static `forward` and `backward`
(`via(Order::lines, OrderDto::lines, LineMap::forward, LineMap::backward)`), or the class itself
(`via(Order::lines, OrderDto::lines, LineMap.class)`, whose methods are chosen for the property's types), `drop`,
`constant` and `compute`, with the write hints `writeBean` and `writeBeans`. A `to` row may read its source through a
path written in place, `to(Telescope.of(Order.class).field(Order::customer).field(Customer::city), OrderDto::city)`, or
write its source property into the target through one,
`to(Order::city, Telescope.of(OrderDto.class).field(OrderDto::customer).field(CustomerDto::city))`. Either path may be
written as `Telescope.path(Order::customer, Customer::city)`, qualified or imported statically, and generates the same
code as the `field` chain it stands for. A read through the path compiles into a null-safe chain of locals, and a write
into direct calls that build a null object on the way unless the value is null; a source path is written back on a
`Telescope.mapper` field only. A converter or supplier is a reference to a static method, to an unbound instance method
such as `String::trim`, or to a constructor; a constant or default is a literal or an enum constant. Any other row is a
compile error on the row, naming what to write instead. `explain()` on the mapper says which path runs it and, when it
is the runtime path although a field declares it, why.

A row's service form, `compute(OrderLine::getUnitPrice, service(Catalog::price))`, and likewise for `compute`'s
supplier, `when`'s predicate, `toOrElseGet` and `toOneWay`, compiles when the function is a reference to an instance
method of the service, to a static method taking the service first, or a `static final` field holding one; an inline
lambda is refused on the row. The generated bridge then takes the services after each operation's own arguments, by one
name in every bridge, derived from the service's class, as `forward(LineDto s, shop.Catalog __svc_shop_Catalog)`, and
calls `__svc_shop_Catalog.price(s)` directly. A bridge calling one that takes services, the bridge of an element pair or
of a field a `via` row names, takes them too and hands them on. Each public operation keeps a form without the services,
which refuses, so code calling the bridge directly still compiles and fails naming the row. The bridge's `BridgeFn`
holds the services in final fields and answers `bind(services)` with a copy over the ones given, which `with(...)` on
the field's mapper calls; the provider records its services. A service field is declared package-private or wider, since
a starter binds it to the container's beans through its provider. The bridge's `BRIDGE` constant is bound to no service,
so a navigator's hop through it, `as<Target>()` on the source's navigator, and any other read through the constant
refuse with an `IllegalStateException` naming a row that calls the service missing. Convert through the field's bound
mapper instead, or through `asTelescope()` on it.

The provider of every field but a `private` one records the field's name and its type and reads its value, so both
starters register each such field as a bean of the field's own type without reading the field reflectively.

A field's bridge is its pair's own bridge, so a pair is declared once in a compilation, and a navigator of the source
hops through it. The factory finds the bridge by the static initialiser that calls it, so the class that declares the
field builds every other mapper as a static field initialised in place, naming literal classes of a pair no `@Bridge`
field of the class declares. Any other call to `Telescope.mapper` or `mapperForward` in the class, or reference to
either, is a compile error; build such a mapper in another class.

The rows are read through the javac tree API. Under a compiler without it, Eclipse's for one, the processor warns on
each `@Bridge` field and the mapper runs on the runtime path from the same rows.

## Which path a mapper runs

A `@Bridge` field runs the bridge generated from its rows when `telescope-codegen` compiled its class, and builds the
same mapper from its rows at run time when it did not. The call site is the same either way, so a build that lost the
processor keeps working at the runtime path's speed, and on Spring and Quarkus the field has no bean. Three things say
which path runs:

- `explain()` on a `@Bridge` field's mapper starts `Runs: generated` or `Runs: runtime`, with the reason when it is the
  runtime path.
- A `@Bridge` field on the runtime path logs one `WARNING` per class and pair, under the
  `io.github.eschizoid.telescope.Telescope` logger, naming the field, the pair, why and the fix. Two fields of one pair
  in one class are named in one warning. There are four reasons. The processor did not compile the class:

  ```text
  The @Bridge field shop.OrderMappers.EDITS (OrderChanges → Order) runs on the runtime path: telescope-codegen did not compile shop.OrderMappers, so no bridge was generated from its rows. Put telescope-codegen on the annotation processor path of the module that compiles it.
  ```

  The processor compiled the class, but `ServiceLoader` finds no provider for the bridge, as when a shaded jar drops
  `META-INF/services` or a native image leaves the registration out:

  ```text
  The @Bridge field shop.OrderMappers.EDITS (OrderChanges → Order) runs on the runtime path: telescope-codegen generated shop.OrderChangesToOrderBridge from its rows, but ServiceLoader finds no provider for it. Keep META-INF/services/io.github.eschizoid.telescope.conversion.BridgeProvider in the jar and in the native image, and in a named module declare shop.OrderChangesToOrderBridgeProvider in its provides directive.
  ```

  The bridge on the class path was generated from other rows, as when an IDE build stopped running the processor and an
  older bridge stayed behind:

  ```text
  The @Bridge field shop.OrderMappers.EDITS (OrderChanges → Order) runs on the runtime path: the bridge on the class path was generated from the rows [SameTypedTo], but the mapper is built from [SameTypedTo, Drop]; re-run the annotation processor on shop.OrderMappers.
  ```

  The class was compiled by a compiler without the javac tree API, such as Eclipse's, so the processor could not read
  the rows:

  ```text
  The @Bridge field shop.OrderMappers.EDITS (OrderChanges → Order) runs on the runtime path: shop.OrderMappers was compiled without the javac tree API, so the rows of its @Bridge fields were not compiled into a bridge; compile it with javac to generate one.
  ```

- A mapper built in a method, a lambda or a test is the runtime mapper on purpose, and so is a `static` mapper field
  without `@Bridge`, which never asked for generated code: neither is warned on.

`@Bridge` is kept at run time for this. The factory reads the static fields of the class whose static initialiser called
it, once, only after it has found no generated bridge, to tell a `@Bridge` field from a plain one. Only a field whose
own initializer calls `Telescope.mapper`, `mapperForward`, `edits` or `merge` is seen: a field filled through a helper
method, `static final TwoWayMapper<Order, OrderDto> DTO = make();`, has the helper as the factory's caller, and is
neither warned on nor refused. The field is found by its type and its pair, so a static initialiser's other call for a
pair one of the class's mapper fields declares, such as
`static final Function<Order, OrderDto> VIEW = mapperForward(Order.class, OrderDto.class)::map;` beside that field, is
taken as the field's. The processor also records, under `META-INF/telescope/bridge-fields/`, the fields it generated a
bridge for, which is how a missing provider is told from a processor that never ran.

Inside a native image the fields are not read; the record is, and `telescope-core` includes it in the image. So there a
field is warned on, and refused when generated code is required, only when the record names its pair and no provider is
found for it. A class the processor recorded nothing of is left alone in an image, which is why a field the JVM refuses
for having no `@Bridge`, or for a processor that never ran, is not refused there; the JVM run of the same build is where
those are caught.

### Requiring the generated path

Start the JVM with `-Dtelescope.require-generated=true` to refuse every mapper field that would run on the runtime path,
with or without `@Bridge`. The field's class then fails to initialise with an `IllegalStateException` naming the field,
the pair and the fix. A `@Bridge` field is refused with its warning's reason, as
`telescope.require-generated is set, and the @Bridge field … would run on the runtime path: …`, and a field without
`@Bridge` with:

```text
telescope.require-generated is set, and the mapper field shop.OrderMappers.EDITS (OrderChanges → Order) would run on the runtime path: the field has no @Bridge, so no bridge is generated from its rows. Add @Bridge to the field, with telescope-codegen on the annotation processor path of the module that compiles it.
```

It is a switch on the JVM, set at launch, and no starter setting turns it on. A class is initialised once, often before
a container reads its configuration, so only a property the JVM starts with holds for every class. With it set, both
starters initialise at startup, before the beans are built, the classes the processor recorded, listed in
`META-INF/telescope/bridge-field-classes`, and the class each registered `BridgeProvider` declares its field in. So a
refused field of a class the processor compiled, such as one whose provider is missing, fails startup rather than the
first request that reaches it. A class the processor never ran on is in neither list, so it is refused when it is first
initialised, which can be at the first request; so is a field without `@Bridge` in any class the starters did not
initialise.

`META-INF/telescope/bridge-field-classes` has one fixed name in every jar, so a shaded or uber jar must merge it like
`META-INF/services`, by appending, or the classes of the lists it drops are refused at their first use instead of at
startup.

The Quarkus build registers the listed classes for reflection, the class alone, since its startup initialisation finds
them by name; nothing verifies that initialisation inside a native executable. Spring registers nothing for it, so in a
Spring native image a listed class can be passed over at startup, and is then refused when it is first initialised.

A mapper built in a method is not a field and is never refused, but a static mapper field is refused wherever it is
declared, a test class included. So turn it on in production JVM flags or in a test task of its own that runs the tests
of the classes holding mapper fields, not on every test JVM:

```kotlin
val requireGenerated by tasks.registering(Test::class) {
  testClassesDirs = sourceSets["test"].output.classesDirs
  classpath = sourceSets["test"].runtimeClasspath
  filter { includeTestsMatching("*MapperFieldsTest") }
  systemProperty("telescope.require-generated", "true")
}
```

No processor runs on a class without a `@Bridge` field, so a missing annotation cannot fail the compilation itself; such
a task is how the build fails on it.

## Installing the processor

Add the processor only if you use the `@Focus` path. It's inert otherwise — `@Focus` is source-retention.

Gradle (Kotlin DSL):

```kotlin
dependencies {
    implementation("io.github.eschizoid:telescope-core:2.5.0")
    annotationProcessor("io.github.eschizoid:telescope-codegen:2.5.0")
}
```

Maven:

```xml
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-core</artifactId>
  <version>2.5.0</version>
</dependency>

<build>
  <plugins>
    <plugin>
      <groupId>org.apache.maven.plugins</groupId>
      <artifactId>maven-compiler-plugin</artifactId>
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

### Annotation processor ordering with Lombok

Lombok and the telescope processors can sit in any order on the processor path. `telescope-lombok` generates a navigator
once Lombok has added the class's members, and `BridgeProcessor`, `FromMapProcessor` and `BeanFocusProcessor` wait until
the final round for a Lombok class. A class counts as a Lombok class when it, or one of its fields, carries a Lombok
annotation that adds or changes members, e.g. `@Data`, `@Getter` or `@AllArgsConstructor`. The full set is
`LOMBOK_SYNTHESIZING_ANNOTATIONS` in `AbstractTelescopeProcessor`. A class written in the final round can be called from
a method body anywhere in the module, in another package by its full name or through `import pkg.*;`. It can't be named
through a single-type or static import, or in a signature: the type of a field, a parameter or a method's result, a
`throws` clause, a supertype, a type-parameter bound, an annotation value on a declaration or an annotation member's
default. javac also warns that the file was created in the last round, which fails a build compiled with `-Werror`
unless `-nowarn` is passed too, as Gradle does for `options.isWarnings = false`.

```xml
<annotationProcessorPaths>
  <path>
    <groupId>org.projectlombok</groupId>
    <artifactId>lombok</artifactId>
    <version>1.18.48</version>
  </path>
  <path>
    <groupId>io.github.eschizoid</groupId>
    <artifactId>telescope-lombok</artifactId>
    <version>2.5.0</version>
  </path>
</annotationProcessorPaths>
```

```kotlin
dependencies {
  annotationProcessor("org.projectlombok:lombok:1.18.48")
  annotationProcessor("io.github.eschizoid:telescope-lombok:2.5.0")
}
```

`telescope-lombok` brings `telescope-codegen` onto the processor path with it, so the Gradle snippet doesn't list
`telescope-codegen` separately.

## JPMS / modular consumers

If your project has a `module-info.java`, add the `requires` and, for the runtime navigation path, an `opens` for the
package containing your records / beans / POJOs:

```java
module com.acme.app {
  requires io.github.eschizoid.telescope;

  // Needed by typed paths and runtime mappers (Telescope.of, .ofBean, .map, .mapper, .fromMap, .merge) and by the
  // navigators @Focus / @BeanFocus generate. Generated @Bridge converters and @FromMap binders need none.
  opens com.acme.model to io.github.eschizoid.telescope.internal;
}
```

The `opens` target is **your** package, and the module it opens to is `io.github.eschizoid.telescope.internal`, which
builds every accessor that typed paths and runtime mappers use; an unqualified `opens com.acme.model;` works too.
Telescope's modules do not require yours, so telescope adds the read edge to your module itself the first time it
touches one of your classes; you declare nothing for that. Without the `opens`, the private lookup is refused and the
message names the directive:

> `Cannot access <YourClass> to build its accessors. Add 'opens <pkg> to io.github.eschizoid.telescope.internal;' (or an unqualified 'opens <pkg>;') to the module-info.java of module <your module>, which telescope's accessors are built in.`

On the module path, typed paths and runtime mappers call your accessors through method handles rather than through
classes it spins with `LambdaMetafactory`: a lookup into another named module keeps private access but not the full
privilege that spinning a class needs. A native image uses the same dispatch for the same reason, and the conversions
are the same.

`telescope-internal` comes in transitively via `telescope-core`'s module declaration, but its packages are
qualified-exported to `telescope-core` only, so you cannot accidentally reference internal lattice types from your own
code. `telescope-codegen` is compile-time-only and isn't on the runtime module path.

**What codegen needs.** A generated `@Bridge` converter and a generated `@FromMap` binder read components and call
constructors, builders and setters directly, with no `privateLookupIn`, no `LambdaMetafactory` and no `opens`
requirement. If adding the `opens` is awkward (e.g., a downstream module you don't own), those two sidestep the JPMS
constraint entirely. A navigator generated by `@Focus` or `@BeanFocus` does not: it builds its lenses from method
references when its class initializes, and reading a method reference back needs the package open to
`io.github.eschizoid.telescope.internal`, like a runtime mapper. Without it, the navigator's first use fails with the
same `opens` message. See
[Compile-time, reflection-free navigation](#compile-time-reflection-free-navigation-focus--beanfocus).

**Classpath users (no `module-info.java`).** No `opens` needed — the JVM grants unnamed-module access automatically. The
`opens` directive applies only to JPMS modules.

## Registering `@FromMap` binders

`Telescope.fromMap(...)` uses a generated `@FromMap` binder only when the binder is registered. A class of the right
name is not enough. Each binder nests a `Provider` implementing `FromMapProvider`, and the processor lists it in
`META-INF/services`. The class path and a native image need nothing more.

A named module ignores `META-INF/services`. On the module path, its `module-info` must declare
`provides io.github.eschizoid.telescope.conversion.FromMapProvider with <pkg>.<Name>FromMap.Provider` for each binder.
The processor warns with the exact line when the module it compiles lacks it.

A fat jar has to merge the service files of the jars it combines. Use the shade plugin's `ServicesResourceTransformer`
in Maven or `mergeServiceFiles()` in the Gradle Shadow plugin. Without that, the jar loses the registrations of all but
one of them.

## What runs reflectively, and when

The precise ledger — "reflection-free" claims are scoped to these rows:

| Path                      | Setup (one-time, cached)                                       | Steady-state dispatch                 | Generated Java | Native-image                                                           |
| ------------------------- | -------------------------------------------------------------- | ------------------------------------- | -------------- | ---------------------------------------------------------------------- |
| Runtime record navigation | `getRecordComponents` + method-ref decode                      | `LambdaMetafactory`-built lambdas     | none           | `MethodHandle` closures; app registers call-site class (serialization) |
| Runtime POJO navigation   | getter/setter scans + method-ref decode                        | LMF getters/setters/builders          | none           | same gate                                                              |
| Runtime mapper            | reflective pair discovery, cached per type pair                | composed MethodHandle / LMF leaves    | none           | verified by the CI native binary                                       |
| `@Focus` / `@BeanFocus`   | one cached method-ref decode when a path object is first built | direct method-ref + constructor calls | yes            | generated navigator class goes in `serialization-config` (CI-verified) |
| `@Bridge`                 | none (wraps a concrete generated function)                     | direct calls                          | yes            | zero-config, CI-verified                                               |

# Compile-time codegen

The `@Focus` / `@BeanFocus` processors and the processor that compiles every mapper field: what they generate, how to
install them, processor ordering with Lombok, and the JPMS story. [← back to README](../README.md)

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
path runs an order of magnitude slower than a generated conversion in the benchmark — the navigator gets you the same
reflection-free win for navigation.

```java
import io.github.eschizoid.telescope.annotations.BeanFocus;

@BeanFocus public class UserBean { /* getId/getEmail + setters, or a static builder() */ }

// Generated alongside: UserBeanTelescope<R> with the same fluent surface as a record navigator.
UserBeanTelescope.of().email().update(user, String::toLowerCase);   // direct getter + setter dispatch
```

## A generated mapper

A `static final` field initialised by `map(A.class).to(B.class)`, `mapStrict(A.class).to(B.class)` or
`apply(Sent.class).to(Held.class)` needs no annotation: with `telescope-codegen` on the annotation processor path, the
processor compiles the chain's words into a plain Java class named after the field, as `OrderMappers_RECEIPT`, beside
the class declaring it, and registers it through `ServiceLoader`. [Mappers](mapping.md#what-is-generated) shows what is
written and what is refused while the code compiles.

```java
import static io.github.eschizoid.telescope.Telescope.map;

public interface UserMappers {
  Mapper<User, UserDto> DTO = map(User.class).to(UserDto.class).set(UserDto::fullName).from(User::name);
}
```

## Which path a mapper runs

A mapper field runs the code generated for it when `telescope-codegen` compiled its class, and works out each conversion
as it runs when it did not. The call site is the same either way, so a build that lost the processor keeps working at
the runtime path's speed, and on Spring and Quarkus the field has no bean. Three things say which path runs:

- `explain()` on the field's mapper starts `Runs: generated` or `Runs: runtime`, with the reason when it is the runtime
  path.
- A field on the runtime path logs one `WARNING` per class and pair, under the `io.github.eschizoid.telescope.Telescope`
  logger, saying why it has no generated code: the processor did not compile the class, it did and `ServiceLoader` finds
  no provider for the class it wrote, or the class on the class path was generated from other words.
- A mapper built in a method, a lambda or a test is the runtime mapper on purpose, and is not warned on.

The processor records, under `META-INF/telescope/bridge-fields/`, the fields it generated code for, which is how a
missing provider is told from a processor that never ran. Inside a native image the fields are not read; the record is,
and `telescope-core` includes it in the image. So there a field is warned on, and refused when generated code is
required, only when the record names its pair and no provider is found for it.

### Requiring the generated path

Start the JVM with `-Dtelescope.require-generated=true` to refuse every mapper and updater field that has no generated
code. A mapper is worked out the first time it is used, so on its own a field is refused at its first `map` or `update`,
with an `IllegalStateException` naming the field, the pair and the fix:

```text
telescope.require-generated is set, and the mapper shop.OrderMappers.RECEIPT (Order → Receipt) has no generated code: telescope-codegen did not compile shop.OrderMappers. Put telescope-codegen on the annotation processor path of the module that compiles it. Where it is there already, a processor ahead of it claimed every annotation and started no further round, so javac never called it: put telescope-codegen before the other processors on the path.
```

It is a switch on the JVM, set at launch, and no starter setting turns it on. With it set, both starters refuse at
startup, before the beans are built, every such field of the application, naming them all at once, a line each, in the
words their first use would: on Spring the fields of the classes under the application's auto-configuration packages, on
Quarkus those of the classes in the application's index, and on both those of the class each registered provider
declares its field in. A library's field with no generated code has no provider, and so no bean, and the starters look
in the application's classes alone, so it is refused at its first use. So is every field without a starter, in a plain
`main` or a test with no container. A mapper held by a private field is refused too, saying so, since no generated
provider names a private field; declare it package-private or wider.

The Quarkus build registers the classes it reads for reflection with their fields; nothing verifies that check inside a
native executable. Spring registers nothing for it, so in a Spring native image a field can be passed over at startup,
and is then refused at its first use.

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

A module compiled without the processor compiles, so such a task, or a starter's startup with the switch on, is how the
build fails on it.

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

  // Needed by typed paths and runtime mappers (Telescope.of, .ofBean, .map, .apply, .fromMap) and by the
  // navigators @Focus / @BeanFocus generate. Generated mappers and @FromMap binders need none.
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

**What codegen needs.** A generated mapper and a generated `@FromMap` binder read components and call constructors,
builders and setters directly, with no `privateLookupIn`, no `LambdaMetafactory` and no `opens` requirement. If adding
the `opens` is awkward (e.g., a downstream module you don't own), those two sidestep the JPMS constraint entirely. A
navigator generated by `@Focus` or `@BeanFocus` does not: it builds its lenses from method references when its class
initializes, and reading a method reference back needs the package open to `io.github.eschizoid.telescope.internal`,
like a runtime mapper. Without it, the navigator's first use fails with the same `opens` message. See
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
| a mapper field            | none (wraps a concrete generated function)                     | direct calls                          | yes            | zero-config, CI-verified                                               |

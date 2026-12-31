# telescope-codegen

`telescope-codegen` holds the annotation processors that generate code at compile time for the [core DSL](../README.md).
Each annotated type gets a typed navigator, a converter, or a binder, and `javac` checks every step in it. A generated
navigator gives the same results as the reflective `Telescope.of(Class)` path through the same fields. A generated
converter calls constructors, getters, builders and setters directly, with no reflection at run time.

With `@Focus` on these records, the processor writes `CompanyTelescope`, `TeamTelescope` and `UserTelescope`:

```java
@Focus
public record User(String name, String email) {}

@Focus
public record Team(String name, List<User> users) {}

@Focus
public record Company(String name, List<Team> teams) {}
```

The same update can then go through the reflective path or through the generated navigator:

```java
// Reflective path: field names are recovered from method references at run time.
Telescope.of(Company.class)
  .each(Company::teams)
  .each(Team::users)
  .field(User::email)
  .update(company, String::toLowerCase);

// Generated navigator: every step is a method on a generated class.
CompanyTelescope.of()
  .teams().each()
  .users().each()
  .email()
  .update(company, String::toLowerCase);
```

## Install

Put `telescope-core` on the compile classpath and `telescope-codegen` on the annotation processor path. The processor is
needed only at compile time.

```kotlin
// Gradle (Kotlin DSL)
dependencies {
    implementation("io.github.eschizoid:telescope-core:2.6.0")
    annotationProcessor("io.github.eschizoid:telescope-codegen:2.6.0")
}
```

```xml
<!-- Maven -->
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-core</artifactId>
  <version>2.6.0</version>
</dependency>

<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-compiler-plugin</artifactId>
  <configuration>
    <annotationProcessorPaths>
      <path>
        <groupId>io.github.eschizoid</groupId>
        <artifactId>telescope-codegen</artifactId>
        <version>2.6.0</version>
      </path>
    </annotationProcessorPaths>
  </configuration>
</plugin>
```

Lombok can sit before or after `telescope-codegen` on the processor path, because the processors wait for Lombok's
members before they read a Lombok class. The JPMS setup is in [docs/codegen.md](../docs/codegen.md).

## Processors

The jar registers five processors. You do not pick them one by one. Each one acts only on its own annotation.

| Processor            | Trigger                                                              | Generates                                               |
| -------------------- | -------------------------------------------------------------------- | ------------------------------------------------------- |
| `FocusProcessor`     | `@Focus` on a record                                                 | `<X>Telescope<R>` navigator and `<X>FieldOptics` holder |
| `BeanFocusProcessor` | `@BeanFocus` on a POJO                                               | `<X>Telescope<R>` navigator and `<X>FieldOptics` holder |
| `MapperProcessor`    | a `static final` field holding a `map`, `mapStrict` or `apply` chain | `<Holder>_<FIELD>` mapper or updater                    |
| `FromMapProcessor`   | `@FromMap` on a record or POJO                                       | `<X>FromMap` binder from `Map<String, Object>`          |
| `FromJsonProcessor`  | telescope-jackson's `@FromJson` on a record or POJO                  | `<X>FromJson` binder read from a `JsonParser`           |

Every annotation has source retention, so it leaves nothing in the compiled classes. A mapper field that runs on the
runtime path says why (see [Which path a mapper runs](../docs/codegen.md#which-path-a-mapper-runs)). An annotated type
must be a top-level record or class, and the processor reports a nested one as a compile error.

## Navigators: `@Focus` and `@BeanFocus`

Put `@Focus` on a record and `@BeanFocus` on a POJO. The processor writes a `<X>Telescope<R>` class next to each one.

```java
@Focus
public record Address(String city, String zip) {}

@Focus
public record User(String name, String email, Address address) {}

@Focus
public record Team(String name, List<User> users) {}

@Focus
public record Company(String name, List<Team> teams) {}
```

The generated class has these members:

- `static UserTelescope<User> of()` starts a path at `User`, and `get()` returns the `Telescope<R, User>` built so far.
- A method per component. A plain component such as `email()` returns a `Telescope<R, String>`. A component whose type
  is annotated, such as `address()`, returns that type's navigator, `AddressTelescope<R>`, so navigation continues.
- A container component returns a step class named `<X><Component>Step<R>`, such as `TeamUsersStep<R>`. Its `.each()`
  (for `List`, `Set` and `Iterable`), `.eachValue()` (for `Map` values) or `.whenPresent()` (for `Optional`) returns the
  element's navigator when the element type is annotated, and a `Telescope<R, E>` otherwise.
- Forwarders for the `Telescope` operations, so you can call `read`, `find`, `toList`, `count`, `exists`, `set`,
  `update`, `updateIndexed`, the four effectful `update*` methods, `then`, `observe`, `explain` and `trace` at any hop.

```java
Company lowered = CompanyTelescope.of().teams().each().users().each().email().update(company, String::toLowerCase);

User shouted = UserTelescope.of().address().city().update(user, String::toUpperCase);

List<String> names = CompanyTelescope.of().teams().each().users().each().name().toList(company);
```

A navigator path takes part in multi-edit fusion like a hand-written path. Each property step is built with
`Telescope.generatedField`, which records the same hop that `field(...)` records. `Telescope.all` can therefore fold
these two edits into one pass over the shared `teams` prefix:

```java
Telescope<Company, Company> normalize = Telescope.all(
  over(CompanyTelescope.of().teams().each().users().each().email(), String::toLowerCase),
  over(CompanyTelescope.of().teams().each().name(), String::trim)
);

Company cleaned = normalize.apply(company);
```

A navigator path and a hand-written path through the same components also fuse with each other. When any path goes
through a conversion, `Telescope.all` applies the edits one after another instead.

`@BeanFocus` rebuilds a POJO through the first of these it offers: a static `builder()`, a public constructor whose
parameter names match the properties, or a no-arg constructor with setters. The runtime `Telescope.ofBean` takes the
same order. A POJO with none of them is a compile error.

The `<X>FieldOptics` class holds a `Telescope` constant per field. When it is on the classpath, the runtime
`Telescope.of(X.class).field(X::name)` uses that constant and skips building the lens itself.

## Mappers: a `static final` chain

A `static final` field initialised by `map(A.class).to(B.class)`, `mapStrict(A.class).to(B.class)` or
`apply(Sent.class).to(Held.class)` needs no annotation. The processor compiles the chain's words into a plain Java class
named after the field, as `OrderMappers_RECEIPT`, in the package of the class declaring it, with a class for each pair
below it, and registers it through `ServiceLoader`; the field's chain finds it there, so a call through the field runs
the generated code. [Mappers](../docs/mapping.md#what-is-generated) shows what is written and what the build refuses.

```java
import static io.github.eschizoid.telescope.Telescope.map;

public interface OrderMappers {
  Mapper<Order, Receipt> RECEIPT = map(Order.class).to(Receipt.class).set(Receipt::total).from(Order::amount);
}

Receipt receipt = OrderMappers.RECEIPT.map(order); // runs OrderMappers_RECEIPT
```

A mapper converts one way. A conversion needed both ways is two fields, one chain per direction.

## Binders: `@FromMap`

`@FromMap` on a record or POJO generates a `<X>FromMap` class that builds the type from a `Map<String, Object>` without
reflection. Values that arrive as strings are parsed into the component's type, for example `"42"` into an `int` and
`"2000-01-02"` into a `LocalDate`.

```java
@FromMap(required = "id")
public record Signup(String id, int age, LocalDate born) {}

Signup s = SignupFromMap.fromMap(Map.of("id", "s1", "age", "42", "born", "2000-01-02"));
```

A key listed in `required` that is absent from the map, or holds `null`, throws `IllegalArgumentException`. Any other
missing key leaves the component at its default. The class also holds a `FROM_MAP` constant, a `Mapper`.
`Telescope.fromMap(...)` uses the binder once it is registered. Registration on the module path is covered in
[docs/codegen.md](../docs/codegen.md).

## Lombok

A class annotated with Lombok's `@Data`, `@Value` or `@Builder` gets its navigator from
[`telescope-lombok`](../lombok/README.md), with no `@BeanFocus` needed. telescope-lombok writes the navigator as soon as
Lombok has added the class's members, so code in the same module can use it. Without `telescope-lombok`, `@BeanFocus` on
a Lombok class also works, but its navigator is written in the last processing round. Main code in the same module can
call it from a method body, in another package by its full name or through `import pkg.*;`. It can't be named through a
single-type or static import, or in a signature: the type of a field, a parameter or a method's result, a `throws`
clause, a supertype, a type-parameter bound, an annotation value on a declaration or an annotation member's default.
javac also warns that the file was created in the last round, which fails a build compiled with `-Werror` unless
`-nowarn` is passed too, as Gradle does for `options.isWarnings = false`.

## Performance

Measured figures for the generated mapper against MapStruct, per tier, are in
[docs/perf-mapstruct-comparison.md](../docs/perf-mapstruct-comparison.md) with the method and the per-fork numbers. The
static `forward` rows are in [benchmarks/README.md](../benchmarks/README.md#mapstruct-comparison).

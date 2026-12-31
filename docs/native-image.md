# telescope on GraalVM native-image

Telescope's runtime hot path is reflection-free by design: field reads and record/bean rebuilds ride a per-class cache
of `LambdaMetafactory`-built `Function` / `Supplier` / `BiConsumer` instances (see `internal/Records.java`,
`internal/Beans.java`), and `.field(Record::accessor)` recovers the field name from a `Serializable` method reference
via `SerializedLambda` decode. The code the processor generates for a chain, an updater and a `@FromMap` binder runs
with no runtime reflection. GraalVM's closed-world assumption can break exactly these mechanics — synthetic LMF classes,
`invokedynamic` bootstrap, `SerializedLambda` deserialization, `MethodHandles.privateLookupIn`, and codegen constants
baked into the image heap.

The order-service demo carries the verification: [`:examples:demo:native`](../examples/demo/native/README.md) builds the
demo as a native image whose `OrderRun` main runs a day at the shop over the demo's own types, checks every step and
either lets the project claim native support or names the real gap.

## What the verifier covers

`examples/demo/native/src/main/java/.../nativeimage/OrderRun.java` runs, in one process, the steps whose survival under
native-image is what we verify. Each step prints `PASS` / `FAIL` and the process exits non-zero on any failure — so
`native-image` compiling and running the binary **is** the test.

| Step                                                    | Substrate mechanic under test                                                                                             |
| ------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| Public view, order list, dashboard rows, version 2 view | the order service's chains, run through the code generated for them and found through `ServiceLoader`                     |
| Version 2 request and items                             | a generated chain over records only the processor's metadata registers, its step methods called by name and never decoded |
| New order, PATCH, paid and shipped                      | the generated code's `addLine` calls, found by type, and the held list a PATCH changes in place                           |
| Partner import                                          | the reflection-free generated `@FromMap` binder: the control (no LMF, no `SerializedLambda`)                              |
| Import trace                                            | a runtime `Telescope.fromMap(...)` finding each line's generated binder through its `ServiceLoader` entry                 |
| Partner JSON                                            | the binder `@FromJson` generates, checked against the runtime `JsonBinder` building each record reflectively              |
| Carrier scan                                            | a generated `@FromJson` binder over a record with no reflection registration at all                                       |
| Invoice                                                 | a generated chain over one record holding the order, the seller and the totals                                            |
| Orders waiting to ship                                  | LMF-dispatched bean getter `Function` (`ofBean(...).field(getter).read()`, the `Beans` read path)                         |
| Navigator read and update                               | `OrderDtoTelescope.of().shipping().trackingNumber()`, with the navigator in `serialization-config.json`                   |
| Carrier's city in capitals                              | `SerializedLambda` method-reference decode + LMF record reader + cached canonical-ctor `MethodHandle`                     |
| Shipment notice                                         | a runtime record to record chain, carrying a nested record and an enum                                                    |
| Warehouse ticket                                        | a runtime record to bean chain: no-arg-ctor `Supplier` + LMF setter `BiConsumer` writers (the `Beans` path)               |
| Carrier label                                           | a runtime record to builder chain: `builder()` `Supplier` + fluent-setter `BiFunction` + `build()` `Function`             |
| Three checks                                            | `check` naming one and then two values it cannot take, and converting a renamed enum, through the runtime conversion      |
| Parcel, shelf tag                                       | chains run by the code generated for them, over types only the processor's metadata registers                             |
| Pick list                                               | fused `Telescope.all` over generated navigator paths, on records with no `reflect-config.json` entry                      |
| Carrier webhook                                         | runtime chains over `Envelope<String>` and `Envelope<TrackingCode>`, each filled by a lambda                              |
| Restocking batch                                        | runtime chains whose steps name `ItemsV2::lines` and a static method, both classes loaded by name                         |
| Rack update                                             | a generated updater matching a slot by its id, over beans only the processor's metadata registers                         |
| Explain and trace                                       | the same tables from the generated code and from a runtime chain                                                          |
| Unregistered crate                                      | a runtime chain over a bean registered nowhere, refused by name in the image                                              |
| Shelf restock                                           | a generated mapper and updater bound to their service with `with(...)`                                                    |

`Records` / `Beans` live in `:internal`, JPMS-sealed to `:core`, so the verifier cannot call them directly. It reaches
the identical LMF call sites through the public `Telescope.of(...).field(...).read()` /
`Telescope.map(...).to(...).map(...)` surface — same machinery, honest module boundary.

## How to run it

- **JVM sanity check** (validates the harness logic, not native-image): `./gradlew :examples:demo:native:runOnJvm`, or
  `:examples:demo:native:test`, which `check` runs.
- **Native build + run** (the real test, needs a GraalVM `native-image` on `PATH`):
  `./gradlew :examples:demo:native:nativeRun`

CI wiring: `.github/workflows/native-image.yaml` installs GraalVM via `graalvm/setup-graalvm`, then runs
`:examples:demo:native:nativeRun`. The job fails if the binary exits non-zero. It runs on `workflow_dispatch`, on pushes
to `main` that touch the demo or the substrate modules, and weekly (to catch a GraalVM-version regression on its own
cadence). Native builds are minutes-long, so it deliberately does **not** gate every PR. The same workflow builds the
Quarkus order service as a native executable on Mandrel. That is a Quarkus 4 requirement, not telescope's: Quarkus
4.0.1's native feature needs a builder method Mandrel 25.0.5.1 has and Oracle GraalVM 25.0.4 lacks.

## Two walls, and how each falls

The generated code (chains, updaters, `@FromMap` binders) native-images with zero reflection config — it compiles to
typed method calls. The runtime reflective path hit two walls under native-image; both are now cleared.

**Wall B — runtime `LambdaMetafactory` (the load-bearing one).** `Records` / `Beans` build one accessor `Function` per
member by calling `LambdaMetafactory.metafactory(...)` **at run time**, which synthesizes a class per accessor —
native-image's closed world forbids defining a class at run time (`Classes cannot be defined at runtime`). Fixed **in
the substrate**: `internal/NativeImage.IN_IMAGE` (a JDK-only `org.graalvm.nativeimage.imagecode` system-property check,
no GraalVM dependency) branches the accessor builders to a `MethodHandle.asType` closure inside an image — the same
class-definition-free shape `Records.buildCtorFn` already used for the canonical constructor, centralized in
`internal/MhAccessors` (one closure per SAM shape). Every runtime rebuild strategy is covered: record reads, the
no-arg-constructor + setter + getter paths, and the whole `BuilderWriter` path (`builder()` → fluent setters →
`build()`), so mapping to an immutable `@Builder` target works too. The JVM keeps the `LambdaMetafactory` hot path
unchanged; the branch is one folded `static final boolean`. This ships in `telescope-core`, so the runtime path is
AOT-capable out of the box. Core holds no persistence-provider code: resolving a Hibernate proxy to its entity class is
telescope-jpa's, whose two proxy accessors take the same branch to `MhAccessors` closures, and `:jpa:imageTest` runs
that module's suite on them.

**Wall A — `SerializedLambda` decode.** `.field(User::name)` recovers the field name by invoking the method reference's
`writeReplace()` to read a `SerializedLambda`. native-image only synthesizes `writeReplace()` for a lambda whose
capturing class is registered as a lambda-capturing type for serialization. Fixed with an app-level
`serialization-config.json` naming the call-site class (here, `OrderRun` and `OrderMappers`). `.fieldByName(String)` and
codegen navigators are the `SerializedLambda`-free alternatives that need no such registration.

## What ships where

- **Chains and updaters the processor compiles — nothing to configure.** For every `map(...).to(...)` and
  `apply(...).to(...)` field it reads, telescope-codegen writes a `reflect-config.json` and a
  `serialization-config.json` under `META-INF/native-image/io.github.eschizoid/telescope-codegen/<name>/`. They
  register, whole, what a conversion opens: the two classes of each field, and below them each pair of properties of one
  name whose classes differ and each pair a `set(...).from(...)` word converts, from the type its last step gives into
  the property's, through the elements of a collection, the values of a map, the content of an optional and the cases of
  sealed types, with the enums on either side, the superclasses of each and a builder a static `builder()` gives; and
  every class a method reference or class literal of the chain names, with the class declaring the method a reference
  reads; and, for an updater, a class a property of the class it writes into holds that has a collection of that class,
  whose back-reference `explain()` reads. A class handed across unchanged, of one class on both sides, is never opened,
  by `map`, `check`, `trace` or `explain()`, and is not registered, so a library's value type costs nothing; an updater
  is the exception, since it reads such a class to decide whether to write it property by property, and it is registered
  there; a JDK class is registered by name alone. Each class declaring a chain is registered for lambda serialization.
  So `map`, `update`, `check`, `trace` and `explain()` on such a field run in an image with no registration of the
  application's own: `check`, `trace` and `explain()` read the classes reflectively even where the conversion is
  generated.
- **The folder's name.** `<name>` is the processor option `-Atelescope.module=<name>` where it is set, else the named
  module holding every class that declares a chain, else a hash of the names of those classes, so the files of two
  compilations packed into one jar do not overwrite each other. Under the hash, a compilation whose set of declaring
  classes changed writes a new folder beside the old one where the build leaves the class output in place; set the
  option, or build clean before a native build.
- **A chain the processor does not compile — the application registers what the processor would.** A chain built in a
  method body, or in a class compiled without the processor, runs on the runtime path. What its conversion opens needs
  an entry with its constructors, methods and fields, as above; so does a class whose method a step names, whose members
  the runtime path reads; and the class whose code wrote the chain's method references needs registering for lambda
  serialization. A record or bean that a conversion opens and that shows no member in an image is refused, naming it:
  `Cannot read com.example.Line in a native image: ... Register com.example.Line for reflection`, never read as a class
  with no properties.
- **Build-time init — `telescope-core`'s own `native-image.properties`.** The constants of generated code (a generated
  class's `CODE`, a navigator's `Telescope` built at its static init) land in the build-time image heap; native-image
  defaults every class to run-time init, and a heap object of a run-time-init type is a hard error. telescope-core ships
  `--initialize-at-build-time` for the telescope packages in its jar, so **adopters need no build args for telescope
  itself**. The demo's native build passes none for its own packages either.
- **Generated `@FromMap` binder discovery — nothing to configure.** A runtime `fromMap` fills a component whose type has
  a generated binder by finding the binder's `FromMapProvider` through `ServiceLoader` and calling the binder it
  returns. The processor writes the `META-INF/services` registration beside the binder, and native-image includes the
  providers that registration lists, so no reflection entry is needed for the binder or its provider. An image built
  from named modules reads `provides` directives instead, so declare each binder's `<Name>FromMap.Provider` there, and a
  fat jar fed to native-image must merge the service files of the jars it combines (`ServicesResourceTransformer`,
  `mergeServiceFiles()`).
- **The runtime `JsonBinder` — your types, as for `fromMap`.** telescope-jackson's binder builds records and beans
  through the same reflection helpers the runtime `fromMap` uses, so the types it builds need the same
  `reflect-config.json` entries, and a row's method reference needs its call-site class in `serialization-config.json`.
  `jackson-core` itself needs no configuration. telescope's classes are initialized at build time and Jackson's at run
  time, so no telescope-jackson class holds a Jackson object in a static field, and a built binder reaches none: a
  binder kept in a static field is stored in the image heap safely. `BuildTimeHeapTest` holds the module to this,
  `:jackson:imageTest` runs the module's suite with the `imagecode` property set, and the demo's partner-JSON step reads
  through the binder in the image. `@FromJson` writes a binder at compile time that reads with no reflection.
- **`--no-fallback`** — in the demo's native build: fail rather than silently emit a JVM-fallback image, so a
  reachability gap is a hard error, not a slow "native" binary that is really the JVM.
- **App-level reachability metadata — the app's own types.** A runtime mapper the processor did not compile walks its
  source/target types with `Class.getRecordComponents()` and unreflects their accessors / constructor / setters, so
  those DTO types need a `reflect-config.json`; `.field(methodref)` needs the call-site class in a
  `serialization-config.json` (Wall A). Both live under the app's `META-INF/native-image/...`, exactly as every GraalVM
  app ships for its own domain types — the demo does this for its own types (including the builder-only bean and its
  `Builder`). Four ways to produce them, in order of how often they fit — see below.
- **`privateLookupIn`.** All records/beans here are public on the classpath, so `MethodHandles.privateLookupIn` succeeds
  without an `opens` directive. A downstream consumer with JPMS-closed packages still needs
  `opens ... to io.github.eschizoid.telescope.internal;` — a module-descriptor requirement, not a native-image one.

## A container field whose class the runtime does not name

The reflective deep-map allocates a rebuilt container from a table of the JDK containers it knows. A declared type
outside that table is reached instead through a public-lookup constructor handle, and under native image that
constructor needs a `reflect-config` entry like any other reflective target. On the JVM it needs nothing, so this is a
difference the JVM run will not show you.

Every container the table names — `List`, `Set`, `Map`, their sorted and concurrent interfaces, `ArrayList`,
`LinkedHashSet`, `LinkedHashMap`, `TreeMap` and the rest — is allocated by a direct `new` when the deep-map route
reaches it, and needs no metadata at all.

The table is not the only route, though, and two others have no table in front of them. A container component whose
declared type carries no type arguments never yields a container view, so it is copied element-wise instead; and the
pairing gate probes whether such a copy can be built. Both ask `Beans.intermediateAllocator`, which reaches a public
constructor through the same public lookup whenever the declaring module declines `privateLookupIn` — which every named
platform module does. So a `Properties`, `ArrayList` or `LinkedHashMap` reached by one of those two routes needs a
`reflect-config` entry even though the table names it.

The default tree does not reach them: it refuses to materialise a platform type as a default at all, so the only
constructor it can want through the public lookup belongs to an adopter's own class in a module that declines `opens`.

The rule that covers both: if a container class is constructed by anything other than the deep-map table, register its
no-argument constructor. Registering the handful your model actually declares costs nothing if it turns out the table
covered them.

What reaches the handle is a declared type the table does not name and whose family default cannot stand in for it: a
concrete JDK container outside the list, or a container class of the adopter's own. Give such a class an entry for its
no-argument constructor, the same way a DTO gets one.

A container class of the adopter's own with no no-argument constructor, only one taking the container it copies, is
built through that one-argument constructor where its elements pass through unchanged. Register that constructor
instead, with the parameter type it declares.

The failure mode if you do not is worth knowing, because it is deliberately not softened. Under exact reachability
metadata the image raises a missing-registration error naming the class it was built without, and telescope lets that
through rather than converting it into its own refusal that the class has no constructor a rebuild can call. That
refusal's advice — declare a constructor, or build the value in a step of a `from` — is wrong here: the type is fine and
the program works on the JVM. Only the image is missing something, and only the registration error says so.

## A chain a field holds

A chain held by a static field reads its calling class once, with `StackWalker`, and finds the code generated for that
field through `ServiceLoader`. Both work in an image: the image builder registers the providers in `META-INF/services`,
the caller class needs no registration, and the processor's own metadata covers what the generated code reads. A class
compiled without the javac tree API, by Eclipse's compiler for one, has no chain the processor reads; its chains run on
the runtime path, which needs the registrations every runtime chain needs.

## The order a bean's properties convert in

A runtime mapper converts a bean's properties in the order of the fields that back them, read with `getDeclaredFields`,
superclass fields first, and then the properties no field backs, by name. The generated code uses the same order. On the
JVM, `getDeclaredFields` returns the class file's order, which javac writes in source order. In an image, the fields
come from the reflection metadata registered for the bean, so their order is whatever the image builder recorded. The
`:core:imageTest` gate checks this order on the accessor substrate an image uses, but it runs on the JVM. `OrderRun`
does not check the order, so a real image's order is not verified. It matters only to conversions with side effects.

## Words that call a service

A chain's `fromService(Catalog::price)` word needs nothing beyond what a `from` word needs. The generated code takes the
service as a parameter and calls it directly, and its provider records the service classes as class literals, so a chain
running the generated code decodes nothing for the word and binds through `with(...)` or a container bean. The runtime
path reads which class a service function takes from the function's `SerializedLambda`, as it reads every word's
accessors, so a chain built at run time inside an image needs the capturing class registered for lambda serialization.
On Quarkus the extension creates each field's bean when the application starts, looking up each service bean by type
through ArC, and keeps those service beans from removal; the native demo, which has no container, binds its mappers with
`with(catalog)`.

## Producing the app metadata

1. **Hand-write it.** For a handful of DTO types this is the honest option: the demo's
   [`reflect-config.json`](../examples/demo/native/src/main/resources/META-INF/native-image/io.github.eschizoid/telescope-demo-native/reflect-config.json)
   is a list of readable entries and doubles as the template. One gotcha: nested types get their own entry with the
   binary name (`CarrierLabel$Builder`) — the builder write path unreflects the builder class too.
2. **Framework hints — the route for the starter users.** Both frameworks telescope ships starters for generate this
   metadata themselves; if you're on one, use its mechanism and skip the JSON entirely:
   - **Quarkus**: `@RegisterForReflection(targets = { User.class, UserView.class })` on any class in the app (or
     `classNames` for types you can't reference). Quarkus emits the config during the native build. The
     `telescope-quarkus` extension registers telescope's service providers, and the processor's own files cover the
     chains it compiles. Any other class whose method references telescope reads goes in a `serialization-config.json`
     of the application's own, under `lambdaCapturingTypes` beside a `types` array: Quarkus 4 refuses
     `@RegisterForReflection(lambdaCapturingTypes = ...)`, and its `@LambdaDescriptor` names one declaring method, which
     a reference in a static initializer does not have. Quarkus walks the nested records of a registered type through
     its Jandex index, so DTOs in a module that carries no index need it indexed, for example with
     `quarkus.index-dependency`.
   - **Spring Boot (AOT)**: `@RegisterReflectionForBinding(User.class)` on a `@Configuration` class, or a
     `RuntimeHintsRegistrar` that loops your model package and calls `hints.reflection().registerType(...)` per type.
     Spring's AOT engine writes the config during `bootBuildImage`.
3. **Generate from the model packages.** For a large plain-Java model, a small Gradle task can emit the `reflect-config`
   entries from the compiled classes directory. Walk **compiled classes, not sources** — nested types compile to their
   own `.class` files (`AccountBuilderBean$Builder.class`), so the classes walk catches them where a source walk
   silently misses them. Takes as many packages as you have model roots:

   ```kotlin
   tasks.register("generateReflectConfig") {
       dependsOn(tasks.compileJava)
       val pkgs = listOf("com.acme.app.model", "com.acme.billing.model")
       val classesRoot = layout.buildDirectory.dir("classes/java/main")
       val out = layout.buildDirectory.file("generated/native-config/reflect-config.json")
       inputs.dir(classesRoot)
       outputs.file(out)
       doLast {
           val root = classesRoot.get().asFile
           val entries = pkgs
               .flatMap { pkg ->
                   val base = root.resolve(pkg.replace('.', '/'))
                   base
                       .walkTopDown()
                       .filter { it.extension == "class" && it.name != "package-info.class" }
                       // Derive the binary name from the relative path so subpackages come out right:
                       // model/billing/Invoice.class → pkg.billing.Invoice, Foo$Builder.class → pkg.Foo$Builder.
                       .map { "$pkg." + it.relativeTo(base).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.') }
                       .toList()
               }
               .sorted()
               .joinToString(",\n") {
                   """  { "name": "$it", "allDeclaredConstructors": true, "allDeclaredMethods": true, "allDeclaredFields": true }"""
               }
           out.get().asFile.apply {
               parentFile.mkdirs()
               writeText("[\n$entries\n]\n")
           }
       }
   }

   graalvmNative {
       binaries {
           named("main") {
               buildArgs.add("-H:ConfigurationFileDirectories=${layout.buildDirectory.dir("generated/native-config").get()}")
           }
       }
   }
   ```

   Pointed at a model package, the task emits an entry for every class compiled into it, nested `$Builder` classes and
   subpackages included, and for the codegen-generated classes that compile into the same package and need no
   registration. Which is the trade stated plainly: it over-registers (every type in the walked packages, all members),
   the price of not enumerating by hand. Wire the task before `nativeCompile` and keep the package boundaries tight.
   Note this produces `reflect-config.json` only: the `serialization-config` entries name the **call-site classes**
   holding your `.field(methodref)` references — usage information, not model information — so no walk of the model
   folder can derive them. Hand-list those (usually one to three classes), point the same walk at the package where your
   navigation code lives, or use `.fieldByName(String)` / codegen navigators and skip the file entirely.

4. **The GraalVM tracing agent.** Run the app or its tests once on the JVM with
   `-agentlib:native-image-agent=config-output-dir=...` and it dumps all the config files from observed behavior.
   Broadest coverage, noisiest output — entries for everything the run touched, not just your model — and it only
   records what actually executed, so an untested code path is an unregistered one.

## Verdict

**Runtime and codegen both work under GraalVM native-image.** Every verifier capability — record field update, record
read, bean read, the runtime record→record / record→bean / record→builder-bean mappers, `@FromMap`, a runtime `fromMap`
that fills a `@FromMap` component through its generated binder, a generated chain, a generated `@Focus` navigator, and a
fused `Telescope.all` over navigator paths alone — builds and runs in the native binary, confirmed by
`.github/workflows/native-image.yaml`. Telescope's runtime reflective mapper is AOT-capable out of the box for every
rebuild strategy (records, no-arg-ctor + setters, immutable `@Builder` targets); Wall B is fixed in `telescope-core`,
and the adopter supplies only the standard reachability metadata for their own types (`reflect-config.json` for
runtime-mapper DTOs, `serialization-config.json` for `.field(methodref)` call-site classes). Codegen nuance, verified by
the navigator capability: generated chains and `@FromMap` binders need no config at all (they wrap concrete generated
functions), while a generated `@Focus`/`@BeanFocus` navigator composes its lenses from method references at call time —
the generated navigator class is itself a lambda-capturing type and goes in `serialization-config.json` alongside your
own call-site classes. A `Telescope.all` built only from navigator paths fuses inside an image without any reflection
registration for the navigated records: each record level whose edits all came from a navigator rebuilds through the
generated setters. No runtime path is JVM-only under AOT. The Hibernate-proxy accessors live in telescope-jpa and take
the `IN_IMAGE` branch; the native binary here does not exercise them, since it has no persistence provider. The workflow
re-checks the whole surface on every push to `main` and weekly against GraalVM updates, so a regression in any
capability turns the job red.

## Appendix — feasibility of shading `:internal` into `:core` at publish

Today the internal optic lattice ships as a separate `telescope-internal` JPMS module whose packages are
qualified-exported only to `io.github.eschizoid.telescope`; a downstream `import ...internal.optics.Lens` fails to
compile with "package is not visible". The question is whether we could instead **shade** `:internal`'s bytecode into
`telescope-core` at publish time so consumers physically cannot reference the lattice types.

Short answer: a Gradle `com.gradleup.shadow` (shadow-jar) merge is mechanically possible but **fights the JPMS model and
is not worth it** — the current qualified-export already delivers the exact "users cannot type `Lens`" guarantee, at
compile time, for free. A shadow jar merges class files but does not merge module descriptors: `:core` and `:internal`
each carry a `module-info.java`, and a fat jar can hold at most one module descriptor, so the merged artifact would have
to either drop to the classpath (losing the JPMS boundary that is the whole encapsulation mechanism) or hand-author a
single fused descriptor that re-exports nothing internal (doable, but now the lattice types live in `telescope-core`'s
own unexported packages — encapsulated by _package non-export_ rather than _qualified export_, a lateral move, not a
win). It also breaks the published `telescope-internal` coordinate that the release list and JReleaser staging already
depend on, breaks the `--add-exports` seam the `:benchmarks` module uses to test internals, and complicates
source/javadoc jars. A source-merge (physically relocating `internal/*` sources under `core/src`) is even worse: it
erases the two-layer module boundary the architecture is built on and the qualified-export test guarantee with it. Net:
keep the qualified-export boundary; shading buys no additional encapsulation and costs the published-module contract.

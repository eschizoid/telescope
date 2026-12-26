# Native image

GraalVM's closed world forbids what the runtime path leans on: defining a class at run time, reading a method reference
back, and reflection nobody registered. This page says how each part copes, and what a change must keep. The user's
view, with what an application registers itself, is [telescope on GraalVM native-image](../native-image.md).
[← AGENTS.md](../../AGENTS.md)

## Generated code

The code the processor writes for a chain, an updater or a `@FromMap` binder is plain method calls and needs no runtime
reflection to convert. For each compilation the processor also writes a `reflect-config.json` and a
`serialization-config.json` (`ImageMetadata` in `codegen`) under
`META-INF/native-image/io.github.eschizoid/telescope-codegen/<name>/`. They register what `check`, `trace` and
`explain()` read reflectively even where `map` is generated, and the declaring classes for lambda serialization.
`<name>` is the processor option `-Atelescope.module`, else the named module, else a hash of the declaring classes, so
two compilations packed into one jar keep their own files.

A chain finds its generated code through `StackWalker` and `ServiceLoader`, which both work in an image. Inside an image
the runtime does not read a class's fields; it reads what the processor recorded under `META-INF/telescope/` instead.

## The runtime path

- **No class defined at run time.** `Records`, `Beans` and telescope-jpa's proxy accessors build accessors with
  `LambdaMetafactory` on the JVM, which defines a class per accessor. Inside an image they build `MhAccessors` closures
  over the same method handles. `NativeImage.IN_IMAGE` reads the JDK's `org.graalvm.nativeimage.imagecode` property, so
  there is no GraalVM dependency, and `ModuleAccess.spinner` gives no lookup to spin a class in inside an image. **Every
  new runtime `LambdaMetafactory` site needs the same branch.**
- **Method references.** `field(User::name)` and a runtime chain's words read their method from `SerializedLambda`,
  which native-image provides only for a capturing class registered for lambda serialization. The processor registers
  the classes declaring chains it compiled; an application registers the rest.
- **Refuse, never guess.** A record or bean that shows no member in an image is refused by name, never read as a class
  with no properties.

## Build-time initialisation

`telescope-core` ships a `native-image.properties` that initialises telescope's packages at image build time, since the
constants of generated code land in the image heap. Jackson's classes are initialised at run time, so no telescope class
may hold a Jackson object in a static field. `BuildTimeHeapTest` in `jackson` walks the module's static fields and a
built binder to check it.

## The gates

- `imageTest` in `internal`, `core`, `jpa`, `jackson` and `codegen` reruns tests on the JVM with the `imagecode`
  property set, so every assertion runs on the substrate an image uses. In `codegen` it runs the laws and the chain
  column. These run in `check`. They are not an image: there is no closed world and no reachability check.
- `:examples:demo:native:nativeRun` builds the demo as a real native image. Its `OrderRun` main runs a day at the shop
  and exits non-zero on any wrong answer, so building and running it is the test. `:examples:demo:native:runOnJvm` runs
  the same checks on the JVM.
- The `Native Image Verification` workflow runs `nativeRun` and builds the Quarkus demo as a native executable on
  Mandrel. It runs by hand, weekly, and on pushes to `main` that touch the demo or the substrate, not on every pull
  request, since a native build takes minutes.

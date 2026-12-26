# The Spring and Quarkus starters

The two starters do the same two jobs on two containers: they make every mapper field a bean, bound to the services its
words call, and they answer telescope's own refusals over HTTP. Nothing else. They route nothing, read or write no body,
document no API and take no place in a transaction ([ADR-0030](../adr/0030-telescope-begins-and-ends-at-objects.md)). A
feature that copies a piece of the web framework does not belong here. The user's view is the
[Spring](../../spring-boot-starter/README.md) and [Quarkus](../../quarkus/README.md) READMEs.
[← AGENTS.md](../../AGENTS.md)

## A bean per mapper field

Both starters find the fields the same way: `BridgeRegistry.fields` lists the providers the processor generated, through
`ServiceLoader`, and `BridgeProvider.field()` gives each field's value. Nothing is scanned and no field is read
reflectively, so a private field, which no provider can read, has no bean. A field compiled without the processor has no
provider and so no bean; each starter explains the missing bean when an injection point asks for one.

- Each bean has the field's declared generic type, as `Mapper<Order, Receipt>` or `Updater<OrderChanges, Order>`, and is
  named after the field as its class writes it (`OrderMappers.RECEIPT`), or by its binary name where another field takes
  that name. The application's own fields are named first (`BridgeRegistry.beanNames`), so a library's field never
  renames one of them.
- A field whose words call a service is bound to the container's one bean of each service and built at startup. No bean,
  or two with none primary, fails startup naming the field, the word and the service, in the words of `EndpointMappers`
  in `internal/pairing`, which both starters share. Any other field's bean is the field's own value.
- It is an ordinary bean. Two beans of one type make an unqualified injection point ambiguous, and that is the
  container's own error.

| Job                          | Spring                                                     | Quarkus                                               |
| ---------------------------- | ---------------------------------------------------------- | ----------------------------------------------------- |
| register the field beans     | `TelescopeBridgeFields`, a registry post-processor         | the `fieldBeans` build step, synthetic `@Named` beans |
| build a field bean           | static `field` and `bound` factories, handed names as text | `TelescopeFieldCreator`, an ArC `BeanCreator`         |
| explain a missing bean       | `MissingMapperBeanAnalyzer`, a `FailureAnalyzer`           | the `missingMapperBeans` build step                   |
| refuse ungenerated fields    | `TelescopeRequireGenerated`                                | the `requireGenerated` step and its runtime class     |
| answer 422 and duplicate 409 | `TelescopeRefusals`                                        | `TelescopeRefusalMapper`                              |
| answer a stale edit with 409 | `TelescopeStaleEdits`, with the persistence API present    | `TelescopeStaleEditMapper`, with the persistence API  |

The Spring factories take the field's binary name as a string rather than a class literal, so Spring AOT can write code
for a field whatever its class's access; the registrar itself is left out of the AOT-processed context.

## Answering refusals

A `RefusedValueException`, every value a change refused, or a reference naming no entity answers 422 with a problem
detail listing each `field` and `reason`. A write breaking a unique constraint that telescope-jpa places on one property
answers 409 naming it. A `StaleEditException` answers 409 with both versions.

Each answer gives way to the application's own. On Spring the resolvers are ordered after the one that runs every
`@ExceptionHandler`, so an application's handler for the exception or any supertype wins. Quarkus REST takes the mapper
of the closest exception type whatever its priority, so the build registers telescope's mapper only where the
application's index declares no mapper for that exception or a supertype (`StaleEditMappers`).

## Spring specifics

- Two auto-configurations, listed in `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`:
  `TelescopeAutoConfiguration` for the beans, and `TelescopeWebMvcAutoConfiguration` for the answers, in a servlet
  application with Spring MVC.
- The starter reads no `telescope.*` property.
- Keep configuration classes, their constructors, nested configurations and bean methods public. On the module path
  Spring reaches them from its own modules through the exported package, with no `opens`. `moduleSmokeRun` starts the
  web auto-configuration from a named module and catches a member Spring cannot reach.
- Extra suites in `check`: `testWithJpa` and `testWithHibernate` with the persistence API, `testConsumer` over a
  consumer that depends on the starter alone, and `testShop`, which runs the README's shop and holds the guides' code
  and errors to it.

## Quarkus specifics

- `telescope-quarkus` is the runtime artifact, `telescope-quarkus-deployment` holds the `@BuildStep`s, and the runtime
  jar's `META-INF/quarkus-extension.properties` names the deployment artifact. The jar ships a prebuilt Jandex index.
- Quarkus 4 only. Both modules compile with `-Werror`, so neither uses a deprecated Quarkus API; build-time results
  reach the runtime through `ServiceRegistrar` services and `BeanCreator` classes, never through a recorder.
- The build registers telescope's `ServiceLoader` providers for native image, and the classes the require-generated
  check reads for reflection.
- Inside this build, `quarkus/build.gradle.kts` declares the `quarkusExtension` extension itself and writes the
  extension descriptor in a task of its own, because the Quarkus extension plugin cannot be stored in Gradle's
  configuration cache.
- Tests are `QuarkusExtensionTest` applications in `quarkus/tests`. The two `quarkus/unindexed` modules hold mappers in
  modules with no Jandex index, to test fields outside the application's index.
- An application in this build declares `project(":quarkus")` before any other telescope project, or dev and test mode
  load telescope in a class loader the extension cannot see. Published jars are never reloadable, so applications on the
  published artifacts need nothing. CI starts the demo's dev mode through `.github/scripts/quarkus-dev-mode.sh`.

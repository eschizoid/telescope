# Design decisions

One record per decision, numbered in the order they were taken. A superseded record stays as it was written; its header
says what replaced it. When a design choice may be argued again later, add a record rather than a long comment.
[← AGENTS.md](../../AGENTS.md)

| ADR                                                            | Decision                                                                   | Status                    |
| -------------------------------------------------------------- | -------------------------------------------------------------------------- | ------------------------- |
| [0001](0001-internal-optic-lattice.md)                         | The optic lattice stays package-private                                    | Accepted                  |
| [0002](0002-no-fuzzy-auto-mapping.md)                          | No fuzzy auto-mapping: properties pair by exact name                       | Accepted                  |
| [0003](0003-reflection-over-method-handles.md)                 | Stay on `java.lang.reflect`, not `MethodHandles`, on the runtime path      | Accepted, refined by 0005 |
| [0004](0004-runtime-and-codegen-strategy-separate.md)          | The runtime and generated rebuild strategies are not unified               | Accepted                  |
| [0005](0005-lambdametafactory-over-method-handle-invoke.md)    | `LambdaMetafactory`-built functions, not raw `MethodHandle` dispatch       | Accepted                  |
| [0006](0006-codegen-runtime-1-1-lookup-via-metadata-holder.md) | The runtime finds generated navigators through a sibling metadata holder   | Accepted                  |
| [0007](0007-cross-module-bridge-carrier.md)                    | Cross-module `@Bridge` through a carrier class                             | Superseded                |
| [0008](0008-fromMap-untyped-source-factory.md)                 | `Telescope.fromMap` for untyped sources                                    | Accepted                  |
| [0009](0009-bridge-lenient-mode.md)                            | `@Bridge(lenient = true)`                                                  | Superseded                |
| [0010](0010-frommap-codegen.md)                                | `@FromMap` codegen for reflection-free map ingestion                       | Accepted                  |
| [0011](0011-carrier-bridge-runtime-discovery.md)               | Runtime discovery of carrier-form `@Bridge` through `ServiceLoader`        | Superseded                |
| [0012](0012-compile-time-mapper-verification.md)               | Compile-time mapper verification through a shared pairing spec             | Superseded                |
| [0013](0013-introspectable-mappings.md)                        | `explain()` and `trace()`                                                  | Accepted                  |
| [0014](0014-system-logger-auto-trace.md)                       | Logging `explain()` and `trace()` through `System.Logger`                  | Accepted, amended         |
| [0015](0015-native-image-aot-support.md)                       | Native image support for the runtime path                                  | Accepted                  |
| [0016](0016-jackson-integration.md)                            | `telescope-jackson`                                                        | Accepted                  |
| [0017](0017-jpa-integration.md)                                | `telescope-jpa`: persistence-aware container copies and proxies            | Accepted, amended         |
| [0018](0018-codegen-mapstruct-parity.md)                       | The generated mapper reaches MapStruct's feature surface                   | Superseded                |
| [0019](0019-runtime-and-generated-path-agreement.md)           | Which differences between the runtime and generated paths may remain       | Accepted                  |
| [0020](0020-mapped-spring-mvc-responses.md)                    | Mapped Spring MVC responses                                                | Superseded by 0030        |
| [0021](0021-mapped-spring-mvc-request-bodies.md)               | Mapped Spring MVC request bodies                                           | Superseded by 0030        |
| [0022](0022-bridge-on-a-mapper-field.md)                       | `@Bridge` on a runtime mapper field                                        | Superseded                |
| [0023](0023-generated-mappings-interface.md)                   | A generated `Mappings` interface                                           | Superseded                |
| [0024](0024-typed-before-and-after-edit-rows.md)               | Typed `before` and `after` edit rows                                       | Superseded                |
| [0025](0025-mapped-quarkus-rest-bodies.md)                     | Mapped request and response bodies on Quarkus REST                         | Superseded by 0030        |
| [0026](0026-a-mapper-whose-direction-is-the-edits.md)          | A mapper whose direction is the edit's                                     | Superseded by 0029        |
| [0027](0027-rows-that-call-an-injected-service.md)             | Rows that call an injected service                                         | Accepted, amended         |
| [0028](0028-map-chain.md)                                      | A mapper declared as a chain, `map(Source.class).to(Target.class)`         | Accepted, amended         |
| [0029](0029-apply-chain.md)                                    | Changing an object you have, `apply(Sent.class).to(Held.class)`            | Accepted                  |
| [0030](0030-telescope-begins-and-ends-at-objects.md)           | Telescope begins when it is handed objects and ends when it hands one back | Accepted                  |
| [0031](0031-check.md)                                          | `check`, every value refused at once                                       | Accepted                  |

# telescope benchmarks

The `benchmarks` module holds the JMH micro-benchmarks for telescope. They compare the class telescope-codegen writes
for a mapper, the same mapper on the runtime path, hand-written Java, and MapStruct on the same fixtures. The module is
not published.

The benchmarks live in the `jmh` source set, which depends on `:core`, `:jackson` and a copy of `:jpa` without its
service registrations. The source set runs the `:codegen` and MapStruct 1.6.3 annotation processors, so the benchmarks
measure the navigators, mappers and updaters those processors emit. The `check` task depends on `jmhClasses`, so every
build compiles the benchmarks without running them. A benchmark that no longer matches the code it measures fails the
build instead of failing later in a manual run.

## Generated and runtime rows

A benchmark of a mapper or an updater has two telescope rows. The `generated` row calls a chain held by a static field,
which runs the class telescope-codegen writes for that field. The `runtime` row calls the same chain declared in a
nested class named `Runtime`, for which no code is generated, so it works out each conversion as it runs, as a chain
does in a module compiled without the processor. Each setup asks every mapper's `explain()` which path runs it, through
`CodePaths`, and stops the run when a row would measure the other path under its name.

## Running the benchmarks

Numbers you cite should come from the `Benchmarks` GitHub Actions workflow and not from a laptop. A developer machine
with other work in the background gives numbers that change from run to run, and two CI runs can land on runners of
different speed. Every benchmark class of a mapper therefore has a control row, such as a hand-written loop or an
untouched path. If the control moved between two runs, the runners differ in speed. In that case, divide each ratio by
the control's change, or run again. Allocation per call, from the `gc` profiler, doesn't depend on runner speed, so it
is the steadier evidence.

### Running in CI

The [`Benchmarks`](../.github/workflows/benchmarks.yaml) workflow runs only when you start it from the Actions tab. It
takes these inputs:

| Input                    | Default                        | Meaning                                                      |
| ------------------------ | ------------------------------ | ------------------------------------------------------------ |
| `benchmark_filter`       | `MapStructComparisonBenchmark` | JMH regular expression over class or method names            |
| `warmup_iterations`      | `3`                            | Warmup iterations                                            |
| `measurement_iterations` | `5`                            | Measured iterations                                          |
| `time_on_iteration`      | `3s`                           | Time per measured iteration                                  |
| `warmup_time`            | `3s`                           | Time per warmup iteration                                    |
| `forks`                  | `1`                            | Forked JVMs per benchmark                                    |
| `profilers`              | empty                          | JMH profilers, comma-separated, for example `gc` or `stack`  |
| `jvm_args`               | empty                          | Flags for every forked JVM, for example `-XX:+PrintInlining` |

The job runs on `ubuntu-latest` with JDK 25. It prints `results.txt` in the job summary and uploads
`benchmarks/build/results/jmh/` as an artifact named `jmh-results-<sha>-<run-id>`, which it keeps for 30 days. The sha
and run id in the name keep consecutive runs apart, so a later change can download a known run as its baseline.

### Running locally

Use a local run to check that a benchmark works, and use the workflow to measure it. The plain command runs every
benchmark:

```
./gradlew :benchmarks:jmh
```

The project properties below map to the JMH settings in `benchmarks/build.gradle.kts`:

| Property                | Default     | JMH setting                                 |
| ----------------------- | ----------- | ------------------------------------------- |
| `-Pjmh.includes`        | every class | benchmark filter                            |
| `-Pjmh.warmup`          | `3`         | warmup iterations                           |
| `-Pjmh.iterations`      | `5`         | measured iterations                         |
| `-Pjmh.fork`            | `1`         | forks                                       |
| `-Pjmh.warmupTime`      | JMH default | time per warmup iteration                   |
| `-Pjmh.timeOnIteration` | JMH default | time per measured iteration                 |
| `-Pjmh.profilers`       | none        | profilers, comma-separated                  |
| `-Pjmh.jvmArgsAppend`   | none        | flags for every forked JVM, space-separated |

Every run uses one thread and reports average time in nanoseconds per operation. Results go to
`benchmarks/build/results/jmh/results.txt`. A short smoke run of one class looks like this:

```
./gradlew :benchmarks:jmh -Pjmh.includes=FillBenchmark \
  -Pjmh.warmup=1 -Pjmh.iterations=1 -Pjmh.warmupTime=1s -Pjmh.timeOnIteration=1s
```

## Benchmark classes

The classes build their paths and mappers once, outside the measured loop, so a row measures the cost of using them and
not of building them. The exceptions are `MapperConstructionBenchmark`, which measures building a chain, and
`NavigatorFluencyBenchmark`, which measures navigating a generated navigator inside the loop.

### Mapping

| Class                          | What it covers                                                                                                                                      |
| ------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| `MapStructComparisonBenchmark` | A bean into a record by hand, by MapStruct, by a generated chain and by the same chain at run time, on flat, nested, deep, Set and Map shapes.      |
| `BuiltInConversionBenchmark`   | Text converted with no word into a `long`, a `BigDecimal`, an enum, a `boolean`, an `int` and a set of `Long`s, against MapStruct and code by hand. |
| `FormatBenchmark`              | A date and an amount written as text through steps of `from`, against MapStruct's `dateFormat` and `numberFormat` and code by hand.                 |
| `NestedPathBenchmark`          | Two values read two objects down through steps, with every object there and with the first missing, against code by hand.                           |
| `FillBenchmark`                | A property filled by `to(value)` and another by `orElse(value)`, against code by hand.                                                              |
| `NamedMapperBenchmark`         | A list mapped through a mapper `each` names, at 1 and 16 elements, against a loop by hand.                                                          |
| `ServiceBenchmark`             | A property filled by `fromService`, a method of a bound bean, against one filled by a static method, and against code by hand.                      |
| `NullIntoPrimitiveBenchmark`   | Three `Integer`s written into `int`s, each checked for null, against a record built by hand.                                                        |
| `CycleGuardBenchmark`          | A type that reaches itself mapped as a chain and as a ring of 8 and 64, against a recursive copy by hand.                                           |
| `ContainerAllocationBenchmark` | A container whose elements change type, 0 to 4096 of them, for List, copy-on-write list, Map, Set and sorted Set, against a loop by hand.           |
| `SameTypedContainerBenchmark`  | A same-typed List, Set or Map component, against a hand-written share and a hand-written copy.                                                      |
| `RawContainerBenchmark`        | Raw container subtypes across 1 to 4096 elements. Run it with `-Pjmh.profilers=gc`.                                                                 |
| `ChainPolicyBenchmark`         | A chain whose target holds no entity, with telescope-jpa's container policy registered and without it, against code by hand.                        |
| `MapperConstructionBenchmark`  | Building a flat and a deep chain on the runtime path, against using the same chain built once.                                                      |
| `HolderDispatchBenchmark`      | Field lookup and runtime mapping on `@Focus` types, which use the generated `<X>FieldOptics` constants, against the same shapes without it.         |
| `FromMapBenchmark`             | `Telescope.fromMap` into a record and a bean, and the `@FromMap` generated binder, against hand-written positional binds.                           |
| `JsonBindBenchmark`            | One JSON order read by telescope-jackson's binder, its generated binder, Jackson databind and a loop by hand over the same parser.                  |
| `LoadCheckBenchmark`           | What telescope-jpa's container policy adds to a same-typed copy: the load check, against the standard copy.                                         |

### Changing an object held

| Class                       | What it covers                                                                                                                |
| --------------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| `UpdateBenchmark`           | `apply(...).to(...).update` writing five and twenty sent properties into a bean held, against one setter call per property.   |
| `UpdateCollectionBenchmark` | `update` of 10 to 1000 lines matched by `id`, and of a list of values, against a loop by hand that indexes the lines by `id`. |

### Navigation and update

| Class                         | What it covers                                                                                                                                      |
| ----------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| `TelescopeBenchmark`          | A three-level record and bean update by runtime path, by hand-built `field(getter, setter)` constants, and by hand.                                 |
| `ContainerWriteBenchmark`     | `.each(...)` updates over a Set and `.eachValue(...)` updates over a Map, across sizes on both sides of each power-of-two band, against hand loops. |
| `MultiEditBenchmark`          | `Telescope.all(over(...))` with one to four edits, through hand-written and generated navigator paths, against hand-fused single rebuilds.          |
| `ReadFoldBenchmark`           | The `toList`, `count`, `exists`, `read` and `find` terminals over 100 elements, against hand loops.                                                 |
| `EffectfulTraversalBenchmark` | `updateOptional` and `updateValidated` over 16 to 1024 elements, against a pure `update`. Per-element cost should stay flat as size grows.          |
| `NavigatorFluencyBenchmark`   | Navigating a generated navigator per call, at one and three hops, against the same path built once.                                                 |
| `FieldByNameBenchmark`        | `fieldByName(...)` reads and writes against the typed `.field(...)` path.                                                                           |
| `ObservationBenchmark`        | `observe` on a path, with a synchronous observer and with a queued one, against the same path unobserved.                                           |

### Dispatch internals

| Class                             | What it covers                                                                                                                                        |
| --------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------- |
| `LmfBenchmark`                    | One record component read, bean getter read or bean setter call through the `LambdaMetafactory` accessors, against `Method.invoke` and a direct call. |
| `MethodHandleChainSpikeBenchmark` | A chain on the runtime path against the composed `MethodHandle` it should compile down to and a direct constructor call. Kept as a regression guard.  |
| `ContainerLoopSpikeBenchmark`     | The runtime container loop shapes over a three-element list, against a hand-written loop. Kept as a regression guard.                                 |

## MapStruct comparison

`MapStructComparisonBenchmark` runs MapStruct and telescope on the same objects, so the mapping is the only difference
between the rows of one tier. It has five shapes:

- flat, a bean of five scalar properties mapped into a record
- nested, two scalars and one nested object
- deep, three levels with two `List`s, `Company` to `List<Department>` to `List<Team>`
- Set and Map, a component holding 100 elements, which is past the size where a hash table built from an element count
  has to resize

Each tier has a `_handwritten` row, the control, a `_mapstruct` row, MapStruct's `INSTANCE`, and the
`_telescope_generated` and `_telescope_runtime` rows described [above](#generated-and-runtime-rows).

The current figures come from Actions run 51850317408, which measured every class with 1 fork of 3 measured iterations
and the `gc` profiler. Each figure is the row's time divided by the hand-written row's time on that run, with bytes per
call after it:

| Tier   | MapStruct  | telescope, generated | telescope, runtime |
| ------ | ---------- | -------------------- | ------------------ |
| flat   | 0.70, 1.00 | 0.74, 1.00           | 2.43, 1.00         |
| nested | 0.63, 1.00 | 0.66, 1.00           | 1.74, 1.00         |
| deep   | 1.02, 1.00 | 1.02, 1.00           | 1.49, 1.00         |
| Set    | 1.10, 1.00 | 1.08, 1.004          | 1.36, 1.004        |
| Map    | 1.04, 1.00 | 1.04, 1.00           | 1.08, 1.004        |

The generated chain takes 0.97 to 1.06 times MapStruct's time; the runtime path takes 1.04 to 3.47 times. These figures
stand until one last run of the comparison and update classes alone, with 3 forks and 5 iterations, since one fork
leaves the hand-written nested row an error as wide as its value. The hand-written flat and nested rows are slower than
MapStruct's, and the nested one's error band is as wide as its value. The error bands, the other classes and the
comparison with earlier runs are in [`docs/perf-mapstruct-comparison.md`](../docs/perf-mapstruct-comparison.md), and the
`ContainerAllocationBenchmark`, `SameTypedContainerBenchmark` and `RawContainerBenchmark` figures in
[`docs/perf-runtime-collections.md`](../docs/perf-runtime-collections.md).

## Measuring a change

An A/B comparison needs both sides to run the same benchmark. Follow these steps:

1. Put the benchmark on both branches. If the benchmark is new, cherry-pick it onto a baseline branch cut from `main`.
2. Start the `Benchmarks` workflow on each branch with the same filter and settings. Use 3 or more forks when you plan
   to quote the result.
3. Compare the control rows of the two runs first. If a control moved, the runners differ in speed. Divide every ratio
   by the control's change, or run again.
4. Compare allocation as well as time. Add `gc` to `profilers` for that.

For `ContainerAllocationBenchmark`, `benchmarks/compare-runtime-benchmarks.py` compares two saved JMH JSON files, and
with `--check` it fails on a timing or allocation regression. The command is in
[`docs/perf-runtime-collections.md`](../docs/perf-runtime-collections.md#reproducing).

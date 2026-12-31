# Telescope vs MapStruct: performance

Goal: measure a `map(...).to(...)` chain against MapStruct's generated mapper and against the same mapping written by
hand, both as the class telescope-codegen writes for the chain and as the same chain on the runtime path, with no
generated code.

## Headline

**The generated code allocates what MapStruct allocates and takes 0.93 to 1.15 times its time on flat records and on a
set or map of 100.** On nested and deep objects the same code swings from run to run, between about MapStruct's time and
1.8 times it, and a hand-written copy of the deep code swings with it. The runtime path, a chain the processor did not
compile, takes 1.1 to 2.3 times MapStruct's time.

## What is measured

`MapStructComparisonBenchmark` maps a bean into a record on the same objects at five tiers:

- **flat**: five scalar properties.
- **nested**: two scalars and one nested object.
- **deep**: three levels and two lists, a company of two departments of three teams.
- **set** and **map**: a `Set` and a `Map` of 100 teams, past the top of a power-of-two band, so a hash table sized from
  the element count resizes and one sized for it does not.

Each tier has four rows:

- `_handwritten`: the reads, the null checks MapStruct makes and the constructor calls written out, each container sized
  for its elements.
- `_mapstruct`: MapStruct's generated implementation through its static `INSTANCE`, its interface declaring one method
  per pair and no `@Mapping`.
- `_telescope_generated`: a chain held by a field of `McChainMappers`, `map(McFlatBean.class).to(McFlatRec.class)` and
  its siblings, with no word, running the class telescope-codegen writes for the field.
- `_telescope_runtime`: the same chain in `McChainMappers.Runtime`, a nested class for which no code is generated, so it
  runs on the runtime path, as a chain does in a module compiled without the processor.

The setup refuses to run when a generated row would run on the runtime path or a runtime row would run generated code,
as each mapper's `explain()` says, and when any row maps another value than the hand-written one.

## The final runs

Every run is on GitHub's `ubuntu-latest` with JDK 25, JMH 1.37, MapStruct 1.6.3 and the `gc` profiler, at commit
`dc5ebcc6` of `main` unless it says otherwise. Every ratio is read within one run. A range means the runs disagreed, and
the range covers all of them. Bytes are exact.

| Run         | What                                                                                                 | Forks × iterations |
| ----------- | ---------------------------------------------------------------------------------------------------- | ------------------ |
| 51954194102 | `MapStructComparisonBenchmark`, all five tiers                                                       | 3 × 5 of 2 s       |
| 51956529872 | the nested tier alone                                                                                | 5 × 5 of 1 s       |
| 51956533745 | the nested tier alone                                                                                | 5 × 5 of 1 s       |
| 51956758123 | the nested tier with `-XX:+PrintInlining`                                                            | diagnosis only     |
| 51957302322 | a scratch branch: the nested body copied by hand into a class of its own, with and without its `try` | 5 × 5              |
| 51961239936 | a scratch branch: one class per tier, with a hand copy of the generated body as the control          | 3 × 5 of 3 s       |
| 51961248442 | the same, a second time                                                                              | 3 × 5 of 3 s       |
| 52891191583 | every class, at `main` `0f1e8818`                                                                    | 3 forks            |

Generated code against MapStruct:

- **Flat:** 1.06 to 1.15 times MapStruct's time (51954194102, 51961239936, 51961248442, 52891191583: 2.710 ns against
  2.353). 32 bytes in every row.
- **Set of 100:** 0.94 to 1.09 times (the same four runs). It allocates 7,544 to 7,565 bytes, within 32 bytes of
  MapStruct.
- **Map of 100:** 0.95 and 0.93 times (51961239936, 51961248442). 7,528 bytes by hand, by MapStruct and generated. The
  map rows of 51954194102 have error bands a quarter of their value, so that run gives no ratio for map, and neither
  does 52891191583, whose band is as wide.
- **Deep:** 0.94 times MapStruct in 51954194102, 1.16 in 51961239936, 1.44 in 51961248442 and 0.96 in 52891191583. 376
  bytes in every row. In both tier runs the generated row ran within 4 percent of the hand copy of its own body (1.01
  and 1.04).
- **Nested:** 1.58 (51954194102), 1.17 (51956529872), 1.78 (51956533745), 1.05 (51957302322, through the field), 1.65
  (51961239936), 1.06 (51961248442) and 1.61 (52891191583) times MapStruct's time. 48 bytes in every row.

The nested and deep rows jump from run to run and from fork to fork. The generated nested row took 1.05 to 1.78 times
MapStruct's time across seven runs, and a hand-written copy of the deep body took 51 ns in one fork and 74 ns in the
other two forks of run 51961248442.

No form we tried made the rows steady: not one class per tier (runs 51961239936 and 51961248442), and not the body in a
class of its own (run 51957302322). So the page gives a range for these tiers. The code is the same in every fork and
fully inlined (run 51956758123). What changes is the machine code the JIT compiles from it, not the code telescope
writes.

The runtime path against MapStruct, from 51954194102, 51961239936, 51961248442 and 52891191583 (map from the two tier
runs and 52891191583), with nested also from 51956529872 and 51956533745:

| Tier   | runtime to MapStruct |
| ------ | -------------------- |
| flat   | 1.28 to 1.65         |
| nested | 1.23 to 2.27         |
| deep   | 1.27 to 1.76         |
| set    | 1.22 to 1.41         |
| map    | 1.07 to 1.13         |

It allocates what the generated chain allocates on flat, nested and deep, 7,544 to 7,555 bytes on set, and 7,549 to
7,560 on map, where the generated chain allocates 7,528.

## A run of every class

The final runs give the figures above. For the other classes, and the rows of each tier in detail,
[Actions run 51850317408](https://github.com/eschizoid/telescope/actions/runs/51850317408) measured every benchmark
class at commit `a8c413c5` on `ubuntu-latest`, JDK 25, JMH 1.37 and MapStruct 1.6.3, with 1 fork of 2 warmup and 3
measured iterations of 2 s each and `-Pjmh.profilers=gc`. One fork of three iterations is a short run: a row whose error
band is wide is called out where it matters, and allocation, which does not depend on the runner, is the steadier
figure.

The control is `flat_handwritten`, the five reads and the constructor call written by hand, which no change to telescope
or MapStruct moves. It measured 4.601 ± 0.021 ns, against 4.594 ± 0.017 ns on the run before this one (Actions run
51669357955), so the runner was of the same speed. As on every earlier run, the hand-written flat row is slower than
MapStruct's, and so are the hand-written nested rows.

## Results

Time in nanoseconds per call, with the error JMH reports, and allocation in bytes per call:

| Tier   | by hand (ns/op) | MapStruct (ns/op) | generated (ns/op) | runtime (ns/op) | B/op                                                  |
| ------ | --------------: | ----------------: | ----------------: | --------------: | ----------------------------------------------------- |
| flat   |   4.601 ± 0.021 |     3.230 ± 0.262 |     3.421 ± 0.098 |  11.198 ± 0.892 | 32 all                                                |
| nested |   7.166 ± 6.676 |     4.503 ± 0.282 |     4.695 ± 0.507 |  12.503 ± 0.184 | 48 all                                                |
| deep   |    61.78 ± 1.95 |      62.72 ± 2.21 |      62.82 ± 2.99 |   91.82 ± 24.64 | 376 all                                               |
| set    |      1842 ± 162 |        2032 ± 180 |        1981 ± 294 |      2501 ± 230 | 7,544 by hand and MapStruct, 7,576 telescope          |
| map    |      1974 ± 191 |        2056 ± 497 |        2060 ± 122 |      2141 ± 117 | 7,528 by hand, MapStruct and generated; 7,560 runtime |

As ratios, time first and bytes after:

| Tier   | MapStruct to hand | generated to hand | runtime to hand | generated to MapStruct | runtime to MapStruct |
| ------ | ----------------- | ----------------- | --------------- | ---------------------- | -------------------- |
| flat   | 0.70, 1.00        | 0.74, 1.00        | 2.43, 1.00      | 1.06                   | 3.47                 |
| nested | 0.63, 1.00        | 0.66, 1.00        | 1.74, 1.00      | 1.04                   | 2.78                 |
| deep   | 1.02, 1.00        | 1.02, 1.00        | 1.49, 1.00      | 1.00                   | 1.46                 |
| set    | 1.10, 1.00        | 1.08, 1.004       | 1.36, 1.004     | 0.97                   | 1.23                 |
| map    | 1.04, 1.00        | 1.04, 1.00        | 1.08, 1.004     | 1.00                   | 1.04                 |

How to read them:

- The hand-written nested row's error band is as wide as its value, so its ratios say little; read nested against
  MapStruct, whose band is tight. The hand-written flat row is tight and still slower than MapStruct and the generated
  chain, as it was on every earlier run.
- The generated chain's error band overlaps MapStruct's on every tier. On set it allocates 7,576 bytes where MapStruct
  and the hand-written loop allocate 7,544.
- The runtime path costs about 8 ns more than the generated chain on flat and nested, half again on deep, a quarter on
  set, and 4 percent on map. Its deep row's band is a quarter of its value. It allocates what the generated chain
  allocates, except 32 bytes more on map.

Two other classes measure a chain beside MapStruct:

| Benchmark                                         | MapStruct to hand | generated to MapStruct | runtime to MapStruct | B/op, generated and MapStruct | B/op, runtime |
| ------------------------------------------------- | ----------------- | ---------------------- | -------------------- | ----------------------------- | ------------- |
| `BuiltInConversionBenchmark`, text into six types | 1.06              | 1.06                   | 1.61                 | 360                           | 384           |
| `FormatBenchmark`, a date and an amount as text   | 1.01              | 1.02                   | 1.19                 | 1,144                         | 1,232         |

The hand-written row of `BuiltInConversionBenchmark` has a band of a third of its value, so read it against MapStruct.
`FormatBenchmark`'s amount goes through a static method that makes a `DecimalFormat` for each call, as MapStruct's
`numberFormat` does, so the three rows do the same formatting work.

## Beyond the comparison

The same run measured every other benchmark class. The figures that say most about the two paths:

- **Words on the runtime path.** A chain with words costs far more on the runtime path than a chain mapping by name. The
  runtime path takes 39 times the generated chain's time for `to(value)` and `orElse(value)` (`FillBenchmark`, 88.4 ns
  against 2.28), 48 times for a `from` of three steps (`NestedPathBenchmark`, 130.7 ns against 2.73), 3.5 times for
  `fromService(Bean::method)` (`ServiceBenchmark`), 4.3 times for three `Integer`s into `int`s
  (`NullIntoPrimitiveBenchmark`), and 13 times for a list of 16 through a mapper `each` names (`NamedMapperBenchmark`,
  888 ns against 67). The generated rows of those classes run within 15 percent of the code written by hand, or faster.
- **A type that reaches itself.** The generated chain copies a chain of 8 employees in 7 times the time of a recursive
  copy by hand, and of 64 in 9 times, allocating 816 and 3,728 bytes against 192 and 1,536, since it tracks the objects
  it is converting. The runtime path takes 2 to 2.5 times the generated chain's time (`CycleGuardBenchmark`).
- **Building a chain.** Building a chain on the runtime path, the first time it is used, took 24 µs for the flat pair
  and 122 µs for the deep tree, 2,100 and 2,400 times a call to the chain once built (`MapperConstructionBenchmark`).
- **A holder does not help the runtime path.** On `@Focus` types the runtime chain took 15.5 ns against 15.0 ns without
  the annotation (`HolderDispatchBenchmark`), so the generated holder gains the runtime path nothing measurable.
- **The composed handle.** A runtime chain on a flat record of five components took 2.1 times the hand-composed
  `MethodHandle` it builds on (`MethodHandleChainSpikeBenchmark`, 12.8 ns against 6.0).
- **telescope-jpa's policy.** A chain whose target holds no entity costs the same with the container policy registered
  and without it, in time within the band and in bytes exactly (`ChainPolicyBenchmark`).
- **Changing an object held.** Writing five sent properties into a held bean takes 1.3 to 1.6 times five setter calls on
  the generated path, and twenty take 1.1 to 1.3 times twenty, allocating nothing like the setters (runs 51954196857,
  51880643165, 51883979905, 52891191583). On the runtime path five take 35 to 43 times and twenty 47 to 52 times.
  Matching 10 to 1,000 lines by `id` takes 1.7 to 3.2 times a loop that indexes them in a `HashMap`, with 1.5 to 2.3
  times its bytes, generated (runs 51954199554, 51880643165, 51883979905, 52891191583), and 8.6 to 13.9 times on the
  runtime path (the first three). A list of values takes 2.2 to 3.6 times a `clear` and `addAll`, with 3.0 to 5.5 times
  its bytes, on the generated path (runs 51959553272 and 52891191583). Before #1014 it took 3.7 to 5.5 times, with 5.0
  to 7.9 times its bytes (runs 51954199554 and 51957351307).

The collection rows, including a defect the generated copy-on-write list shows, are in
[runtime collection measurements](perf-runtime-collections.md).

## Reproducing

```bash
./gradlew :benchmarks:jmh -Pjmh.includes=MapStructComparisonBenchmark \
  -Pjmh.fork=1 -Pjmh.warmup=2 -Pjmh.iterations=3 \
  -Pjmh.warmupTime=2s -Pjmh.timeOnIteration=2s -Pjmh.profilers=gc
```

Run it from the `Benchmarks` workflow, not a laptop, and read each ratio within one run.

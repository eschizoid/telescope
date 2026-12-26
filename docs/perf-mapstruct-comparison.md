# Telescope vs MapStruct: performance

Goal: measure a `map(...).to(...)` chain against MapStruct's generated mapper and against the same mapping written by
hand, both as the class telescope-codegen writes for the chain and as the same chain on the runtime path, with no
generated code.

## Headline

**The generated chain is in MapStruct's class on every shape measured, 0.97 to 1.06 times MapStruct's time, and
allocates what MapStruct allocates, 32 bytes more on a set of 100.** The runtime path, a chain the processor did not
compile, is not: it takes 1.04 to 3.47 times MapStruct's time, the most on the smallest objects. That is slower than the
older runtime mapper measured before, which took 1.07 to 1.79 times MapStruct's time; see
[against earlier runs](#against-earlier-runs).

Every figure below comes from one run, and every ratio is read within it. These figures stand until one last run of the
comparison and update classes alone, with 3 forks and 5 iterations, since one fork leaves the hand-written nested row an
error as wide as its value.

## The run

[Actions run 51850317408](https://github.com/eschizoid/telescope/actions/runs/51850317408) measured every benchmark
class at commit `a8c413c5` on `ubuntu-latest`, JDK 25, JMH 1.37 and MapStruct 1.6.3, with 1 fork of 2 warmup and 3
measured iterations of 2 s each and `-Pjmh.profilers=gc`. One fork of three iterations is a short run: a row whose error
band is wide is called out where it matters, and allocation, which does not depend on the runner, is the steadier
figure.

The control is `flat_handwritten`, the five reads and the constructor call written by hand, which no change to telescope
or MapStruct moves. It measured 4.601 ± 0.021 ns, against 4.594 ± 0.017 ns on the run before this one (Actions run
51669357955), so the runner was of the same speed. As on every earlier run, the hand-written flat row is slower than
MapStruct's, and so are the hand-written nested rows.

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

## Against earlier runs

The runs before this one measured the older form: `@Bridge` classes and fields, and `Telescope.mapper(...)` as the
runtime path. The page as it stood, with every run of that form, is in the repository's history at commit `57293c60`.
Two of its figures compare with this run as ratios to MapStruct, each within its own run; those runs had 5 forks of 10
iterations, this one 1 fork of 3.

| Tier   | generated chain, this run | generated chain, run 51669357955 | runtime chain, this run | `Telescope.mapper`, Run 12 |
| ------ | ------------------------- | -------------------------------- | ----------------------- | -------------------------- |
| flat   | 1.06                      | 1.07, and 1.14 on two reruns     | 3.47                    | 1.79                       |
| nested | 1.04                      | 1.07, and 1.01 and 1.04          | 2.78                    | 1.34                       |
| deep   | 1.00                      | 0.98                             | 1.46                    | 1.20                       |
| set    | 0.97                      | 0.91                             | 1.23                    | 1.07                       |
| map    | 1.00                      | 0.97 to 1.07                     | 1.04                    | 1.07                       |

The generated chain holds where it was. The runtime path is slower than the runtime mapper it replaces: about twice the
older ratio on flat and nested, higher on deep and set, and the same on map. The older figure of 1.1 to 1.8 times
MapStruct for a mapper with no generated code does not hold for a chain.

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
- **Changing an object held.** `apply(...).update` works the whole change out before it writes, and that shows. Writing
  five sent `String`s into a bean took 23 times five setter calls on the generated path (119.6 ns against 5.1) and 50
  times on the runtime path, allocating 984 and 1,000 bytes where the setters allocate none; twenty took 22 and 66 times
  (`UpdateBenchmark`). Matching 10 to 1,000 lines by `id` took 4.7 to 6.2 times a loop that indexes them in a `HashMap`,
  generated, and 10 to 14.5 times on the runtime path, allocating 7.5 to 9.3 times the loop's bytes; a list of values
  took 3.6 to 7.2 times a `clear` and `addAll` on both paths (`UpdateCollectionBenchmark`).

The collection rows, including a defect the generated copy-on-write list shows, are in
[runtime collection measurements](perf-runtime-collections.md).

## Reproducing

```bash
./gradlew :benchmarks:jmh -Pjmh.includes=MapStructComparisonBenchmark \
  -Pjmh.fork=1 -Pjmh.warmup=2 -Pjmh.iterations=3 \
  -Pjmh.warmupTime=2s -Pjmh.timeOnIteration=2s -Pjmh.profilers=gc
```

Run it from the `Benchmarks` workflow, not a laptop, and read each ratio within one run.

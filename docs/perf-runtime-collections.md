# Collection mapping measurements

`ContainerAllocationBenchmark` maps a record holding one container of `CaValue(int)` into one holding the same kind of
container of `CaValueDto(int)`, so every element changes type, at 0, 16, 256 and 4,096 elements. Each kind has three
rows: the class telescope-codegen writes for a `map(...).to(...)` chain, the same chain on the runtime path with no
generated code, and a loop written by hand into a container sized for its elements, which is the control. Each mapper is
built once in the setup, so the rows measure using it.

The figures come from [Actions run 51850317408](https://github.com/eschizoid/telescope/actions/runs/51850317408), which
measured every benchmark class with 1 fork of 2 warmup and 3 measured iterations of 2 s each and `-Pjmh.profilers=gc`.
[Telescope vs MapStruct](perf-mapstruct-comparison.md#the-run) describes the run. Ratios are read within it. These
figures stand until a run after the work on the runtime path and the generated copy-on-write list.

## Results

Time in nanoseconds and allocation in bytes per call, at 16, 256 and 4,096 elements:

| Container              |  Size | generated (ns) | runtime (ns) | by hand (ns) | generated (B) | runtime (B) | by hand (B) |
| ---------------------- | ----: | -------------: | -----------: | -----------: | ------------: | ----------: | ----------: |
| `List`                 |    16 |             81 |           98 |           81 |           376 |         376 |         376 |
| `List`                 |   256 |          1,190 |        1,119 |        1,184 |         5,176 |       5,208 |       5,176 |
| `List`                 | 4,096 |         19,545 |       18,851 |       19,469 |        81,976 |      82,008 |      81,976 |
| `CopyOnWriteArrayList` |    16 |            272 |           92 |           79 |         1,144 |         496 |         496 |
| `CopyOnWriteArrayList` |   256 |         11,882 |        1,081 |          943 |       140,344 |       6,280 |       6,256 |
| `CopyOnWriteArrayList` | 4,096 |      2,527,199 |       17,554 |       15,567 |    33,701,953 |      98,440 |      98,416 |
| `Map`                  |    16 |            314 |          342 |          254 |         1,120 |       1,120 |       1,120 |
| `Map`                  |   256 |          4,508 |        5,114 |        4,473 |        16,480 |      16,512 |      16,480 |
| `Map`                  | 4,096 |         51,624 |       59,570 |       50,634 |       262,240 |     262,272 |     262,240 |
| `Set`                  |    16 |            313 |          386 |          315 |         1,136 |       1,136 |       1,136 |
| `Set`                  |   256 |          4,716 |        6,062 |        4,722 |        16,496 |      16,528 |      16,528 |
| `Set`                  | 4,096 |         54,742 |       87,159 |       55,833 |       262,288 |     262,288 |     262,288 |
| `SortedSet`            |    16 |            289 |          415 |          298 |           976 |         976 |         976 |
| `SortedSet`            |   256 |         10,264 |       11,325 |       10,182 |        14,448 |      14,448 |      14,448 |
| `SortedSet`            | 4,096 |        368,200 |      385,973 |      366,624 |       229,489 |     229,489 |     229,489 |

What the run shows:

- **The generated copy-on-write list is quadratic.** It copies the list's backing array on every element it adds, so at
  4,096 elements it takes 162 times the hand-written loop's time and allocates 33.7 MB where the loop allocates 98 KB.
  The runtime path fills a list sized for the elements and copies it once, within 13 percent of the loop and 24 bytes
  above it. This is a defect of the generated code, not of the benchmark.
- On `List`, `Map`, `Set` and `SortedSet` the generated chain runs within the hand-written loop's error band and
  allocates what it allocates; at 256 elements of `Set` the loop allocates 32 bytes more than the generated chain.
- The runtime path runs within the loop's band on `List`, and costs 13 to 23 percent more on `Map` and up to 56 percent
  more on `Set` at 4,096 elements. It allocates 32 bytes more than the loop on `List` and `Map`.
- Every `SortedSet` row at 4,096 elements has an error band twice its value, so those three rows say nothing about one
  another; allocation, the same on all three, is the figure to read there.
- An empty container costs the runtime path 22 to 31 ns against 4 to 10 for the generated chain and the loop.

## Same-typed and raw containers

`SameTypedContainerBenchmark` maps a component whose container type is the same on both sides, at 16 and 4,096 elements.
Where the source holds an unmodifiable `List.copyOf`, `Set.copyOf` or `Map.copyOf`, both paths hand the same container
across: the generated chain in 5.6 to 6.6 ns and the runtime path in 14.5 to 16 ns at either size, allocating only the
record, 16 bytes, where a copy by hand costs a full copy. Where the source holds a mutable container, both paths copy
it, in the time a copy constructor takes; the generated chain allocates 32 bytes more than the copy constructor on `Map`
and `Set` of 16.

`RawContainerBenchmark` maps raw container subtypes, `class RawListA extends ArrayList<RawUrlA>`, which no mapper can
size from the source. The two paths take the same time at 16 and 4,096 elements; at 1 element the runtime path takes 1.8
times the generated chain's time, and at 256, 1.26 times. The runtime path allocates 32 bytes more at every size.

## Reproducing

```bash
./gradlew :benchmarks:jmh -Pjmh.includes=ContainerAllocationBenchmark \
  -Pjmh.fork=3 -Pjmh.warmup=3 -Pjmh.iterations=5 \
  -Pjmh.warmupTime=500ms -Pjmh.timeOnIteration=500ms \
  -Pjmh.profilers=gc
```

For a change that claims an improvement, save matching JMH JSON before and after, then run:

```bash
python3 benchmarks/compare-runtime-benchmarks.py before.json after.json --check
```

The comparator rejects differing JMH settings, material timing regressions with non-overlapping 99.9% confidence
intervals, allocation regressions, and less than 5% allocation improvement for container cases of size 16 or more.

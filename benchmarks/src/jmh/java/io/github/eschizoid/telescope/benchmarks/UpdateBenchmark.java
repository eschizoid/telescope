package io.github.eschizoid.telescope.benchmarks;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * {@code update(held, sent)} writing five and twenty sent properties into a bean held, on the
 * generated path and the runtime path. An updater works the whole change out before it writes, so
 * it should cost a constant multiple of the setter calls and scale the same way with the number of
 * properties; a ratio that grows with the count means work that belongs to building the updater is
 * redone on every call.
 *
 * <p>The {@code generated} rows run the classes telescope-codegen writes for {@link
 * UpMappers#NARROW} and {@link UpMappers#WIDE}, and the {@code runtime} rows the same updaters on
 * the runtime path. The {@code handWritten} rows call one setter per property; no change to
 * telescope moves them, so they are the controls a run is read against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=UpdateBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class UpdateBenchmark {

  private UpNarrowSent narrowSent;
  private UpNarrow narrow;
  private UpWideSent wideSent;
  private UpWide wide;

  @Setup
  public void setup() {
    narrowSent = new UpNarrowSent("a", "b", "c", "d", "e");
    narrow = new UpNarrow();
    wideSent = new UpWideSent(
      "f0",
      "f1",
      "f2",
      "f3",
      "f4",
      "f5",
      "f6",
      "f7",
      "f8",
      "f9",
      "f10",
      "f11",
      "f12",
      "f13",
      "f14",
      "f15",
      "f16",
      "f17",
      "f18",
      "f19"
    );
    wide = new UpWide();
    CodePaths.generated(UpMappers.NARROW.explain(), UpMappers.WIDE.explain());
    CodePaths.runtime(UpMappers.Runtime.NARROW.explain(), UpMappers.Runtime.WIDE.explain());
    final var fresh = new UpNarrow();
    UpMappers.NARROW.update(fresh, narrowSent);
    if (!"e".equals(fresh.getE())) throw new IllegalStateException("the generated updater wrote nothing");
    final var freshRuntime = new UpNarrow();
    UpMappers.Runtime.NARROW.update(freshRuntime, narrowSent);
    if (!"e".equals(freshRuntime.getE())) throw new IllegalStateException("the runtime updater wrote nothing");
    final var freshWide = new UpWide();
    UpMappers.WIDE.update(freshWide, wideSent);
    UpMappers.Runtime.WIDE.update(freshWide, wideSent);
    if (!"f19".equals(freshWide.getF19())) throw new IllegalStateException("an updater wrote nothing");
  }

  @Benchmark
  public UpNarrow generated() {
    return UpMappers.NARROW.update(narrow, narrowSent);
  }

  @Benchmark
  public UpNarrow runtime() {
    return UpMappers.Runtime.NARROW.update(narrow, narrowSent);
  }

  @Benchmark
  public UpNarrow handWritten() {
    final var sent = narrowSent;
    final var held = narrow;
    held.setA(sent.a());
    held.setB(sent.b());
    held.setC(sent.c());
    held.setD(sent.d());
    held.setE(sent.e());
    return held;
  }

  @Benchmark
  public UpWide generatedWide() {
    return UpMappers.WIDE.update(wide, wideSent);
  }

  @Benchmark
  public UpWide runtimeWide() {
    return UpMappers.Runtime.WIDE.update(wide, wideSent);
  }

  @Benchmark
  public UpWide handWrittenWide() {
    final var sent = wideSent;
    final var held = wide;
    held.setF0(sent.f0());
    held.setF1(sent.f1());
    held.setF2(sent.f2());
    held.setF3(sent.f3());
    held.setF4(sent.f4());
    held.setF5(sent.f5());
    held.setF6(sent.f6());
    held.setF7(sent.f7());
    held.setF8(sent.f8());
    held.setF9(sent.f9());
    held.setF10(sent.f10());
    held.setF11(sent.f11());
    held.setF12(sent.f12());
    held.setF13(sent.f13());
    held.setF14(sent.f14());
    held.setF15(sent.f15());
    held.setF16(sent.f16());
    held.setF17(sent.f17());
    held.setF18(sent.f18());
    held.setF19(sent.f19());
    return held;
  }
}

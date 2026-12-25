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
 * A chain filling one property with {@code to(value)} and another with {@code orElse(value)} where
 * the source holds null, from a source holding the region and from one holding none.
 *
 * <p>The {@code generated*} rows run the class telescope-codegen writes for {@link
 * FillMappers#TGT}, and the {@code runtime*} rows the same chain on the runtime path. {@code
 * handWritten} builds the same record with the null check written out; no change to telescope moves
 * it, so it is the control a run is read against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=FillBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class FillBenchmark {

  private FillSrc held;
  private FillSrc missing;

  @Setup
  public void setup() {
    held = new FillSrc("a", "APAC");
    missing = new FillSrc("b", null);
    CodePaths.generated(FillMappers.TGT.explain());
    CodePaths.runtime(FillMappers.Runtime.TGT.explain());
    for (final var source : new FillSrc[] { held, missing }) {
      final var expected = hand(source);
      if (
        !expected.equals(FillMappers.TGT.map(source)) || !expected.equals(FillMappers.Runtime.TGT.map(source))
      ) throw new IllegalStateException("a chain fills " + source + " otherwise than by hand");
    }
  }

  @Benchmark
  public FillTgt generatedHeld() {
    return FillMappers.TGT.map(held);
  }

  @Benchmark
  public FillTgt generatedDefaulted() {
    return FillMappers.TGT.map(missing);
  }

  @Benchmark
  public FillTgt runtimeHeld() {
    return FillMappers.Runtime.TGT.map(held);
  }

  @Benchmark
  public FillTgt runtimeDefaulted() {
    return FillMappers.Runtime.TGT.map(missing);
  }

  @Benchmark
  public FillTgt handWritten() {
    return hand(held);
  }

  private static FillTgt hand(final FillSrc source) {
    final var region = source.region();
    return new FillTgt(source.id(), region == null ? "EMEA" : region, "API");
  }
}

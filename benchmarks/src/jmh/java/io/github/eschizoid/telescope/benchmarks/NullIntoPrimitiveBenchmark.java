package io.github.eschizoid.telescope.benchmarks;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * A chain writing three {@code Integer} properties into three {@code int} ones, on the generated
 * path and the runtime path, each given values that are all there. A chain refuses a null into a
 * primitive, so each slot tests the value it writes; {@code -Pjmh.profilers=gc} reports what a call
 * allocates, which is the record built and nothing more on both paths.
 *
 * <p>{@code handWritten} is the control: the same record built by hand, reaching no telescope code,
 * so no change to the chain moves it.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=NullIntoPrimitiveBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class NullIntoPrimitiveBenchmark {

  private NiCounts counts;

  @Setup(Level.Trial)
  public void setup() {
    // Values outside the Integer cache, so no row reads a shared box.
    counts = new NiCounts(1_001, 2_002, 3_003);
    CodePaths.generated(NiMappers.TOTALS.explain());
    CodePaths.runtime(NiMappers.Runtime.TOTALS.explain());
    final var expected = handWritten(counts);
    if (!expected.equals(NiMappers.TOTALS.map(counts)) || !expected.equals(NiMappers.Runtime.TOTALS.map(counts))) {
      throw new IllegalStateException("a chain maps the counts otherwise than by hand");
    }
  }

  @Benchmark
  public NiTotals generated() {
    return NiMappers.TOTALS.map(counts);
  }

  @Benchmark
  public NiTotals runtime() {
    return NiMappers.Runtime.TOTALS.map(counts);
  }

  @Benchmark
  public NiTotals handWritten() {
    return handWritten(counts);
  }

  private static NiTotals handWritten(final NiCounts counts) {
    return new NiTotals(counts.apples(), counts.pears(), counts.plums());
  }
}

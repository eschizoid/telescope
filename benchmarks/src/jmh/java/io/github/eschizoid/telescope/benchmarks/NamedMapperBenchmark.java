package io.github.eschizoid.telescope.benchmarks;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * A list mapped element by element through another mapper the chain names, {@code
 * each(VbTgt::items, ITEM)}, whose element renames one property.
 *
 * <p>{@code generated} runs the class telescope-codegen writes for {@link VbMappers#ITEMS}, which
 * calls the one written for {@link VbMappers#ITEM}, and {@code runtime} the same two chains on the
 * runtime path. {@code handwritten} is the loop written by hand; no change to telescope moves it,
 * so it is the control a run is read against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=NamedMapperBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class NamedMapperBenchmark {

  @Param({ "1", "16" })
  public int size;

  private VbSrc src;

  @Setup
  public void setup() {
    final var items = new ArrayList<VbItem>(size);
    for (var i = 0; i < size; i++) items.add(new VbItem("n" + i, i));
    src = new VbSrc(List.copyOf(items));
    CodePaths.generated(VbMappers.ITEMS.explain(), VbMappers.ITEM.explain());
    CodePaths.runtime(VbMappers.Runtime.ITEMS.explain(), VbMappers.Runtime.ITEM.explain());
    final var expected = handwritten();
    if (!expected.equals(generated()) || !expected.equals(runtime())) throw new IllegalStateException(
      "a chain maps the items otherwise than by hand"
    );
  }

  @Benchmark
  public VbTgt handwritten() {
    final var items = src.items();
    List<VbItemDto> out = null;
    if (items != null) {
      out = new ArrayList<>(items.size());
      for (final var item : items) out.add(item == null ? null : new VbItemDto(item.name(), item.n()));
    }
    return new VbTgt(out);
  }

  @Benchmark
  public VbTgt generated() {
    return VbMappers.ITEMS.map(src);
  }

  @Benchmark
  public VbTgt runtime() {
    return VbMappers.Runtime.ITEMS.map(src);
  }
}

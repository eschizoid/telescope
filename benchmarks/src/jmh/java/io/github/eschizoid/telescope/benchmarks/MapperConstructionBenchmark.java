package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * What every other mapping benchmark leaves out: building a chain on the runtime path. A chain is
 * built the first time it is used, so {@code build*} declares {@code map(...).to(...)} and maps one
 * value with it, which walks the pairs, checks every target is filled and composes the conversion,
 * every call. {@code use*} maps the same value with the same chain built once, in a field of {@link
 * McChainMappers.Runtime}; the gap between the two is the build.
 *
 * <p>Two shapes: the flat pair and the deep tree of the MapStruct comparison. Read a build against
 * the use it pays for once: a build of N µs beside a use of tens of nanoseconds is why a mapper is
 * a constant, built once and held in a static field.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=MapperConstructionBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class MapperConstructionBenchmark {

  private McFlatBean flat;
  private McCompanyBean deep;

  @Setup
  public void setup() {
    flat = new McFlatBean(42L, "alice@example.com", "Alice", 30, true);
    final var teams = List.of(new McTeamBean("Platform", 8), new McTeamBean("Tools", 5));
    deep = new McCompanyBean("Acme", List.of(new McDeptBean("Engineering", teams)));
    CodePaths.runtime(
      map(McFlatBean.class).to(McFlatRec.class).explain(),
      McChainMappers.Runtime.FLAT.explain(),
      McChainMappers.Runtime.DEEP.explain()
    );
  }

  @Benchmark
  public McFlatRec buildFlat() {
    return map(McFlatBean.class).to(McFlatRec.class).map(flat);
  }

  @Benchmark
  public McFlatRec useFlat() {
    return McChainMappers.Runtime.FLAT.map(flat);
  }

  @Benchmark
  public McCompanyRec buildDeep() {
    return map(McCompanyBean.class).to(McCompanyRec.class).map(deep);
  }

  @Benchmark
  public McCompanyRec useDeep() {
    return McChainMappers.Runtime.DEEP.map(deep);
  }
}

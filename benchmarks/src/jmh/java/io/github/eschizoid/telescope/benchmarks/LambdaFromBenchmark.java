package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

/**
 * One property of the flat pair read by a lambda the generated mapper calls through the function
 * the chain holds, against the same property read by a method reference, MapStruct, and the
 * hand-written control.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class LambdaFromBenchmark {

  private McFlatBean bean;

  @Setup
  public void setup() {
    bean = new McFlatBean(42L, "alice@example.com", "Alice", 30, true);
    for (final var explained : List.of(LfMappers.LAMBDA.explain(), LfMappers.REFERENCE.explain())) {
      if (explained.declared().map(OpticNode.Declared::runs).orElse(null) != OpticNode.Runs.GENERATED) {
        throw new IllegalStateException("a chain runs on the runtime path: " + explained);
      }
    }
  }

  @Benchmark
  public void lambda(final Blackhole bh) {
    bh.consume(LfMappers.LAMBDA.map(bean));
  }

  @Benchmark
  public void reference(final Blackhole bh) {
    bh.consume(LfMappers.REFERENCE.map(bean));
  }

  @Benchmark
  public void mapstruct(final Blackhole bh) {
    bh.consume(McFlatMapStruct.INSTANCE.toRec(bean));
  }

  @Benchmark
  public void handwritten(final Blackhole bh) {
    final var b = bean;
    bh.consume(new McFlatRec(b.getId(), b.getEmail(), b.getName(), b.getAge(), b.isActive()));
  }
}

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
 * A chain reading two values two objects down through steps, from an order whose objects are all
 * there and from one with no customer, where the first step gives null and the steps after it are
 * skipped.
 *
 * <p>The {@code generated*} rows run the class telescope-codegen writes for {@link NpMappers#DTO},
 * and the {@code runtime*} rows the same chain on the runtime path. The {@code hand*} rows read the
 * same values with a null check per object, written out; no change to telescope moves them, so a
 * run is read against them.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=NestedPathBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class NestedPathBenchmark {

  private NpOrder full;
  private NpOrder missing;

  @Setup
  public void setup() {
    full = new NpOrder(new NpCustomer(new NpAddress("Paris", 75001), "ada"), 3);
    missing = new NpOrder(null, 3);
    CodePaths.generated(NpMappers.DTO.explain());
    CodePaths.runtime(NpMappers.Runtime.DTO.explain());
    for (final var order : new NpOrder[] { full, missing }) {
      final var expected = read(order);
      if (
        !expected.equals(NpMappers.DTO.map(order)) || !expected.equals(NpMappers.Runtime.DTO.map(order))
      ) throw new IllegalStateException("a chain reads " + order + " otherwise than by hand");
    }
  }

  @Benchmark
  public NpOrderDto generatedRead() {
    return NpMappers.DTO.map(full);
  }

  @Benchmark
  public NpOrderDto generatedReadNull() {
    return NpMappers.DTO.map(missing);
  }

  @Benchmark
  public NpOrderDto runtimeRead() {
    return NpMappers.Runtime.DTO.map(full);
  }

  @Benchmark
  public NpOrderDto runtimeReadNull() {
    return NpMappers.Runtime.DTO.map(missing);
  }

  @Benchmark
  public NpOrderDto handRead() {
    return read(full);
  }

  @Benchmark
  public NpOrderDto handReadNull() {
    return read(missing);
  }

  private static NpOrderDto read(final NpOrder order) {
    final var customer = order.customer();
    final var address = customer == null ? null : customer.address();
    return new NpOrderDto(address == null ? null : address.city(), address == null ? 0 : address.zip(), order.qty());
  }
}

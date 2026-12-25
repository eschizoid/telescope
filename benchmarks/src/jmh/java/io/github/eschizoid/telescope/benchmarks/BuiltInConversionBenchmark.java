package io.github.eschizoid.telescope.benchmarks;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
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
 * Properties converted from text with no word: a {@code String} into a {@code long}, a {@code
 * BigDecimal}, an enum, a {@code boolean} and an {@code int}, and a list of {@code String}s into a
 * set of {@code Long}s.
 *
 * <p>{@code converted_generated} runs the class telescope-codegen writes for {@link
 * BicMappers#DTO}, and {@code converted_runtime} the same chain on the runtime path. {@code
 * converted_mapstruct} is MapStruct's mapper for the pair, by its own conversions. {@code
 * converted_handwritten} makes the JDK calls a generated mapper makes, written out; no change to
 * telescope moves it, so it is the control a run is read against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=BuiltInConversionBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class BuiltInConversionBenchmark {

  private BicOrder order;

  @Setup
  public void setup() {
    order = new BicOrder("4711", "129.95", "SHIPPED", "true", "3", List.of("17", "4", "23", "4"));
    CodePaths.generated(BicMappers.DTO.explain());
    CodePaths.runtime(BicMappers.Runtime.DTO.explain());
    final var expected = converted_handwritten();
    for (final var produced : List.of(converted_generated(), converted_runtime(), converted_mapstruct())) {
      if (!expected.equals(produced)) throw new IllegalStateException(produced + " differs from " + expected);
    }
  }

  @Benchmark
  public BicOrderDto converted_handwritten() {
    final var o = order;
    final var total = o.total();
    final var status = o.status();
    final var tags = o.tags();
    LinkedHashSet<Long> tagSet = null;
    if (tags != null) {
      tagSet = LinkedHashSet.newLinkedHashSet(tags.size());
      for (final var tag : tags) tagSet.add(tag == null ? null : Long.parseLong(tag));
    }
    return new BicOrderDto(
      Long.parseLong(o.id()),
      total == null ? null : new BigDecimal(total),
      status == null ? null : BicStatus.valueOf(status),
      Boolean.parseBoolean(o.paid()),
      Integer.parseInt(o.quantity()),
      tagSet
    );
  }

  @Benchmark
  public BicOrderDto converted_mapstruct() {
    return BicMapStruct.INSTANCE.toDto(order);
  }

  @Benchmark
  public BicOrderDto converted_generated() {
    return BicMappers.DTO.map(order);
  }

  @Benchmark
  public BicOrderDto converted_runtime() {
    return BicMappers.Runtime.DTO.map(order);
  }
}

package io.github.eschizoid.telescope.benchmarks;

import java.math.BigDecimal;
import java.time.LocalDate;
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
 * A date and an amount written as text, each through a step of {@code from}: the date through a
 * {@code DateTimeFormatter} constant, the amount through a static method that makes a {@code
 * DecimalFormat} for each call, against the same formatting written by hand and MapStruct's {@code
 * dateFormat} and {@code numberFormat} on the same pair.
 *
 * <p>{@code format_generated} runs the class telescope-codegen writes for {@link FmtMappers#DTO},
 * and {@code format_runtime} the same chain on the runtime path. {@code format_handwritten} makes
 * the calls the generated mapper makes, written out; no change to telescope moves it, so it is the
 * control a run is read against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=FormatBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class FormatBenchmark {

  private FmtOrder order;

  @Setup
  public void setup() {
    order = new FmtOrder("4711", LocalDate.of(2026, 12, 31), new BigDecimal("1234.5"));
    CodePaths.generated(FmtMappers.DTO.explain());
    CodePaths.runtime(FmtMappers.Runtime.DTO.explain());
    final var formatted = format_handwritten();
    for (final var produced : List.of(format_generated(), format_runtime(), format_mapstruct())) {
      if (!formatted.equals(produced)) throw new IllegalStateException(produced + " differs from " + formatted);
    }
  }

  @Benchmark
  public FmtOrderDto format_handwritten() {
    final var o = order;
    final var shipDate = o.shipDate();
    final var total = o.total();
    return new FmtOrderDto(
      o.id(),
      shipDate == null ? null : FmtMappers.DATE.format(shipDate),
      total == null ? null : FmtMappers.amount(total)
    );
  }

  @Benchmark
  public FmtOrderDto format_mapstruct() {
    return FmtMapStruct.INSTANCE.toDto(order);
  }

  @Benchmark
  public FmtOrderDto format_generated() {
    return FmtMappers.DTO.map(order);
  }

  @Benchmark
  public FmtOrderDto format_runtime() {
    return FmtMappers.Runtime.DTO.map(order);
  }
}

package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.conversion.TwoWayMapper;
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
 * Where a call through a {@code map(...).to(...)} chain spends its time on the flat pair: the
 * chain's generated function called directly, the chain, and the {@code @Bridge} field's mapper
 * reached through a hand-written holder that resolves it on first use as the chain does, once
 * through a volatile field and once through a plain one, beside the field's mapper called directly
 * and MapStruct.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ChainDispatchBenchmark {

  private McFlatBean bean;
  private McFieldFlatBean fieldBean;
  private final VolatileHolder volatileHolder = new VolatileHolder();
  private final PlainHolder plainHolder = new PlainHolder();

  /** Resolves the mapper on first use and reads it from a volatile field, as the chain does. */
  private static final class VolatileHolder {

    private volatile TwoWayMapper<McFieldFlatBean, McFlatRec> built;

    McFlatRec map(final McFieldFlatBean value) {
      var known = built;
      if (known == null) {
        synchronized (this) {
          known = built;
          if (known == null) built = known = McFieldMappers.FLAT;
        }
      }
      return known.forward(value);
    }
  }

  /** As {@link VolatileHolder}, reading a plain field. */
  private static final class PlainHolder {

    private TwoWayMapper<McFieldFlatBean, McFlatRec> built;

    McFlatRec map(final McFieldFlatBean value) {
      var known = built;
      if (known == null) {
        synchronized (this) {
          known = built;
          if (known == null) built = known = McFieldMappers.FLAT;
        }
      }
      return known.forward(value);
    }
  }

  @Setup
  public void setup() {
    bean = new McFlatBean(42L, "alice@example.com", "Alice", 30, true);
    fieldBean = new McFieldFlatBean(42L, "alice@example.com", "Alice", 30, true);
  }

  @Benchmark
  public void mapstruct(final Blackhole bh) {
    bh.consume(McFlatMapStruct.INSTANCE.toRec(bean));
  }

  @Benchmark
  public void chain(final Blackhole bh) {
    bh.consume(McChainMappers.FLAT.map(bean));
  }

  @Benchmark
  public void chainFunction(final Blackhole bh) {
    bh.consume(McChainMappers_FLAT.BRIDGE_FN.forward(bean));
  }

  @Benchmark
  public void field(final Blackhole bh) {
    bh.consume(McFieldMappers.FLAT.forward(fieldBean));
  }

  @Benchmark
  public void fieldThroughVolatileHolder(final Blackhole bh) {
    bh.consume(volatileHolder.map(fieldBean));
  }

  @Benchmark
  public void fieldThroughPlainHolder(final Blackhole bh) {
    bh.consume(plainHolder.map(fieldBean));
  }

  @Benchmark
  public void handwritten(final Blackhole bh) {
    final var b = fieldBean;
    bh.consume(new McFlatRec(b.getId(), b.getEmail(), b.getName(), b.getAge(), b.isActive()));
  }
}

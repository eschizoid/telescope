package io.github.eschizoid.telescope.benchmarks;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/** Diagnostic: the nested tier's call through the field, taken apart one step at a time. */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class NestedDispatchBenchmark {

  private McNestedBean nested;

  @Setup
  public void setup() {
    nested = new McNestedBean(7L, "bob@example.com", new McAddressBean("123 Main St", "Brooklyn", "11201"));
  }

  /** Warms the chain's dispatch with the other tiers' mappers before the nested one is measured. */
  @State(Scope.Benchmark)
  public static class Polluted {

    @Setup
    public void setup() {
      final var flat = new McFlatBean(42L, "alice@example.com", "Alice", 30, true);
      final var company = new McCompanyBean("Acme", java.util.List.of());
      final var set = new McSetBean("acme", java.util.Set.of());
      for (var i = 0; i < 200_000; i++) {
        McChainMappers.FLAT.map(flat);
        McChainMappers.DEEP.map(company);
        McChainMappers.SET.map(set);
      }
    }
  }

  abstract static class Dn<A, B> {

    abstract B map(A a);
  }

  static final class MapStructDn extends Dn<McNestedBean, McNestedRec> {

    @Override
    McNestedRec map(final McNestedBean a) {
      return McNestedMapStruct.INSTANCE.toRec(a);
    }
  }

  /** The shape of the chain's own map: a volatile delegate, called inside a try. */
  static final class VolatileTry<A, B> extends Dn<A, B> {

    private volatile Dn<A, B> built;

    VolatileTry(final Dn<A, B> built) {
      this.built = built;
    }

    @Override
    B map(final A a) {
      final var known = built;
      try {
        return known.map(a);
      } catch (final RuntimeException refused) {
        throw new IllegalStateException(refused);
      }
    }
  }

  /** The same with a plain field and no try. */
  static final class Plain<A, B> extends Dn<A, B> {

    private Dn<A, B> built;

    Plain(final Dn<A, B> built) {
      this.built = built;
    }

    @Override
    B map(final A a) {
      return built.map(a);
    }
  }

  static final Dn<McNestedBean, McNestedRec> VOLATILE_TRY = new VolatileTry<>(new MapStructDn());
  static final Dn<McNestedBean, McNestedRec> PLAIN = new Plain<>(new MapStructDn());

  @Benchmark
  public McNestedRec mapstruct() {
    return McNestedMapStruct.INSTANCE.toRec(nested);
  }

  @Benchmark
  public McNestedRec chainField() {
    return McChainMappers.NESTED.map(nested);
  }

  @Benchmark
  public McNestedRec chainFieldPolluted(final Polluted polluted) {
    return McChainMappers.NESTED.map(nested);
  }

  @Benchmark
  public McNestedRec generatedCode() {
    return McChainMappers_NESTED.CODE.forward(nested);
  }

  @Benchmark
  public McNestedRec generatedStatic() {
    return McChainMappers_NESTED.forward(nested);
  }

  @Benchmark
  public McNestedRec mapstructBehindVolatileTry() {
    return VOLATILE_TRY.map(nested);
  }

  @Benchmark
  public McNestedRec mapstructBehindPlain() {
    return PLAIN.map(nested);
  }
}

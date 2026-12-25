package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

/**
 * A guard on the MethodHandle-combinator conversion leaf the runtime path composes: a chain with no
 * generated code against the handle it should compile down to.
 *
 * <ul>
 *   <li>{@code handWritten} — direct {@code new Dst(src.a(), ...)}; the unboxed ceiling.
 *   <li>{@code mhChain} — a hand-composed {@code filterArguments -> permuteArguments} handle
 *       invoked through a {@code final} field; the shape the runtime leaf compiles down to.
 *   <li>{@code runtimeChain}: {@code map(Src.class).to(Dst.class)} on the runtime path, which rides
 *       the same handle plus the mapper's own dispatch, so it should track {@code mhChain} closely.
 *       A widening gap between the two rows means the runtime path stopped compiling down to the
 *       composed handle.
 * </ul>
 *
 * <p>The fixture is a flat 5-field record pair with mixed primitives + a reference type, so boxing
 * would show if it ever crept back in.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class MethodHandleChainSpikeBenchmark {

  public record Src(int a, long b, String c, double d, boolean e) {}

  public record Dst(int a, long b, String c, double d, boolean e) {}

  private Src src;
  private Mapper<Src, Dst> runtimeChain;
  private MethodHandle mhChain; // (Src) -> Dst, fully composed, invokeExact through final field
  private Function<Src, Dst> mhFn; // the same handle behind one SAM hop — production-representative

  @Setup
  public void setup() throws Throwable {
    src = new Src(7, 42L, "telescope", 3.14, true);
    // Src and Dst are nested classes, for which no code is generated.
    runtimeChain = map(Src.class).to(Dst.class);
    CodePaths.runtime(runtimeChain.explain());

    final MethodHandles.Lookup lk = MethodHandles.lookup();

    // Raw, primitive-typed constructor handle: (int, long, String, double, boolean) -> Dst.
    final MethodHandle ctor = lk.unreflectConstructor(
      Dst.class.getDeclaredConstructor(int.class, long.class, String.class, double.class, boolean.class)
    );

    // Raw, primitive-typed component accessors: each (Src) -> Ti.
    final MethodHandle a = lk.unreflect(Src.class.getMethod("a")); // (Src) -> int
    final MethodHandle b = lk.unreflect(Src.class.getMethod("b")); // (Src) -> long
    final MethodHandle c = lk.unreflect(Src.class.getMethod("c")); // (Src) -> String
    final MethodHandle d = lk.unreflect(Src.class.getMethod("d")); // (Src) -> double
    final MethodHandle e = lk.unreflect(Src.class.getMethod("e")); // (Src) -> boolean

    // Feed each constructor argument through its accessor: (Src, Src, Src, Src, Src) -> Dst.
    final MethodHandle filtered = MethodHandles.filterArguments(ctor, 0, a, b, c, d, e);

    // Collapse the five Src slots to a single input: (Src) -> Dst. All primitive-typed end to end —
    // no Object[], no boxing.
    mhChain = MethodHandles.permuteArguments(filtered, MethodType.methodType(Dst.class, Src.class), 0, 0, 0, 0, 0);

    // Same handle, but reached through one Function SAM hop — approximates what a real leaf Iso.of
    // forward would pay (Iso.to -> captured forward.apply). A productionized MH-combinator leaf Iso
    // lands between mhChain (bare) and runtimeChain.
    final MethodHandle h = mhChain;
    mhFn = s -> {
      try {
        return (Dst) h.invokeExact(s);
      } catch (final Throwable t) {
        throw new RuntimeException(t);
      }
    };
  }

  @Benchmark
  public void handWritten(final Blackhole bh) {
    bh.consume(new Dst(src.a(), src.b(), src.c(), src.d(), src.e()));
  }

  @Benchmark
  public void mhChain(final Blackhole bh) throws Throwable {
    bh.consume((Dst) mhChain.invokeExact(src));
  }

  @Benchmark
  public void mhChainViaFunction(final Blackhole bh) {
    bh.consume(mhFn.apply(src));
  }

  @Benchmark
  public void runtimeChain(final Blackhole bh) {
    bh.consume(runtimeChain.map(src));
  }
}

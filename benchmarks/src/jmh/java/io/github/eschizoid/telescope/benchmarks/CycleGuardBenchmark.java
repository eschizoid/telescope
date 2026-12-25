package io.github.eschizoid.telescope.benchmarks;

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
 * Mapping a type that reaches itself, which tracks the objects it is converting. {@code chain} is
 * {@code length} employees each managed by the next, the last by nobody; {@code ring} is the same
 * with the last managed by the first, so the mapping meets an object it is already converting and
 * ends there, with null.
 *
 * <p>The {@code _generated} rows run the class telescope-codegen writes for {@link
 * CycleMappers#EMPLOYEE}, and the {@code _runtime} rows the same chain on the runtime path. {@code
 * chain_handwritten} copies the chain with a plain recursive method and no tracking. It is the
 * control: the other chain rows do its work and more, and no change to telescope moves it.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=CycleGuardBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class CycleGuardBenchmark {

  @Param({ "8", "64" })
  public int length;

  private CycleEmployee chain;
  private CycleEmployee ring;

  @Setup
  public void setup() {
    chain = employees(false);
    ring = employees(true);
    CodePaths.generated(CycleMappers.EMPLOYEE.explain());
    CodePaths.runtime(CycleMappers.Runtime.EMPLOYEE.explain());
    for (final var mapped : new CycleEmployeeDto[] { chain_generated(), chain_runtime() }) {
      if (depth(mapped) != length) throw new IllegalStateException("the chain mapped " + depth(mapped) + " employees");
    }
    for (final var mapped : new CycleEmployeeDto[] { ring_generated(), ring_runtime() }) {
      if (depth(mapped) != length) throw new IllegalStateException("the ring mapped " + depth(mapped) + " employees");
    }
  }

  private CycleEmployee employees(final boolean closed) {
    final var first = new CycleEmployee();
    first.setName("e0");
    var last = first;
    for (var i = 1; i < length; i++) {
      final var next = new CycleEmployee();
      next.setName("e" + i);
      last.setManager(next);
      last = next;
    }
    if (closed) last.setManager(first);
    return first;
  }

  private static int depth(final CycleEmployeeDto employee) {
    var count = 0;
    for (var at = employee; at != null; at = at.getManager()) count++;
    return count;
  }

  private static CycleEmployeeDto copy(final CycleEmployee employee) {
    if (employee == null) return null;
    final var out = new CycleEmployeeDto();
    out.setName(employee.getName());
    out.setManager(copy(employee.getManager()));
    return out;
  }

  @Benchmark
  public CycleEmployeeDto chain_handwritten() {
    return copy(chain);
  }

  @Benchmark
  public CycleEmployeeDto chain_generated() {
    return CycleMappers.EMPLOYEE.map(chain);
  }

  @Benchmark
  public CycleEmployeeDto chain_runtime() {
    return CycleMappers.Runtime.EMPLOYEE.map(chain);
  }

  @Benchmark
  public CycleEmployeeDto ring_generated() {
    return CycleMappers.EMPLOYEE.map(ring);
  }

  @Benchmark
  public CycleEmployeeDto ring_runtime() {
    return CycleMappers.Runtime.EMPLOYEE.map(ring);
  }
}

package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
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
 * An edit mapper's {@code forward} over a list of lines, on the runtime path and on the generated
 * one, against two controls no change to an edit mapper moves: a forward mapper over the same pair,
 * whose list conversion is the fused one, and the same lines built by a hand-written loop. The
 * cardinality is the dimension: a cost an edit mapper pays per element grows with it, and one it
 * pays per call does not.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=EditCollectionBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class EditCollectionBenchmark {

  /**
   * The runtime edit mappers of the same pairs, declared together so the order's lines convert
   * through the line's.
   */
  static final class Runtime {

    static final EditMapper<EcbLine, EcbLineOut> LINE = edits(EcbLine.class, EcbLineOut.class);

    static final EditMapper<EcbOrder, EcbOrderOut> ORDER = edits(EcbOrder.class, EcbOrderOut.class);
  }

  @Param({ "1", "16", "256" })
  public int lines;

  private EcbOrder order;
  private ForwardMapper<EcbOrder, EcbOrderOut> forward;

  @Setup
  public void setup() {
    final var sent = new ArrayList<EcbLine>(lines);
    for (var i = 0; i < lines; i++) sent.add(new EcbLine("SKU-" + i, i));
    order = new EcbOrder(List.copyOf(sent));
    forward = Telescope.mapperForward(EcbOrder.class, EcbOrderOut.class);
  }

  @Benchmark
  public EcbOrderOut editRuntime() {
    return Runtime.ORDER.forward(order);
  }

  @Benchmark
  public EcbOrderOut editGenerated() {
    return EcbMappers.ORDER.forward(order);
  }

  @Benchmark
  public EcbOrderOut forwardMapperControl() {
    return forward.forward(order);
  }

  @Benchmark
  public EcbOrderOut handWrittenControl() {
    final var built = new ArrayList<EcbLineOut>(order.lines().size());
    for (final var line : order.lines()) built.add(new EcbLineOut(line.sku(), line.quantity()));
    return new EcbOrderOut(built);
  }
}

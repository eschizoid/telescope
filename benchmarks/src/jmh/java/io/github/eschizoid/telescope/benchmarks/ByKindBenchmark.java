package io.github.eschizoid.telescope.benchmarks;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * A sealed event of three kinds mapped into a message whose payload is made by the mapper of the
 * event's kind, the events taken in turn so every call site sees all three classes.
 *
 * <p>{@code byKind} runs the class telescope-codegen writes for {@link KindMappers#BY_KIND}, whose
 * {@code from(PLACED, SHIPPED, FAILED)} is a {@code switch} over the kinds; {@code byLambda} the
 * one written for {@link KindMappers#BY_LAMBDA}, a lambda whose {@code switch} calls each mapper.
 * {@code handWritten} is the same {@code switch} and constructors written out; no change to
 * telescope moves it, so it is the control a run is read against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=ByKindBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ByKindBenchmark {

  private KindEvent[] events;
  private NestedKindEvent[] nested;
  private int next;

  @Setup
  public void setup() {
    events = new KindEvent[] {
      new KindPlaced("o-1", 1L, "EUR", new BigDecimal("12.50")),
      new KindShipped("o-2", 2L, "DHL", "TR-9"),
      new KindFailed("o-3", 3L, "declined", 2),
    };
    nested = new NestedKindEvent[] {
      new NestedKindEvent.Placed("o-1", 1L, "EUR", new BigDecimal("12.50")),
      new NestedKindEvent.Shipped("o-2", 2L, "DHL", "TR-9"),
      new NestedKindEvent.Failed("o-3", 3L, "declined", 2),
    };
    CodePaths.generated(KindMappers.BY_KIND.explain());
    CodePaths.generated(NestedKindMappers.BY_KIND.explain());
    CodePaths.generated(KindMappers.BY_LAMBDA.explain());
    for (final var event : events) {
      final var expected = hand(event);
      if (
        !expected.equals(KindMappers.BY_KIND.map(event)) || !expected.equals(KindMappers.BY_LAMBDA.map(event))
      ) throw new IllegalStateException("a chain maps " + event + " otherwise than by hand");
    }
  }

  private KindEvent event() {
    final var event = events[next];
    next = next == events.length - 1 ? 0 : next + 1;
    return event;
  }

  @Benchmark
  public KindMessage byKind() {
    return KindMappers.BY_KIND.map(event());
  }

  /** {@code byKind} over events whose kinds are declared inside their sealed interface. */
  @Benchmark
  public NestedKindEvent.Message byKindNested() {
    final var event = nested[next];
    next = next == nested.length - 1 ? 0 : next + 1;
    return NestedKindMappers.BY_KIND.map(event);
  }

  @Benchmark
  public KindMessage byLambda() {
    return KindMappers.BY_LAMBDA.map(event());
  }

  @Benchmark
  public KindMessage handWritten() {
    return hand(event());
  }

  private static KindMessage hand(final KindEvent event) {
    final KindPayload payload = switch (event) {
      case KindPlaced placed -> new KindPlacedPayload(placed.currency(), placed.total());
      case KindShipped shipped -> new KindShippedPayload(shipped.carrier(), shipped.tracking());
      case KindFailed failed -> new KindFailedPayload(failed.reason(), failed.attempt());
    };
    return new KindMessage(event.orderId(), event.at(), payload);
  }
}

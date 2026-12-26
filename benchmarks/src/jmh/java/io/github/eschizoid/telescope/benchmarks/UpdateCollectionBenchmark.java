package io.github.eschizoid.telescope.benchmarks;

import java.util.ArrayList;
import java.util.HashMap;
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
 * {@code update(held, sent)} writing a list into an order held, across the list's size: lines
 * matched by their {@code id} through {@code each(UpOrder::getLines, LINE)}, each written in place,
 * and a list of values, whose contents become the ones sent. Each call sends what the order holds,
 * so no line is added or removed and every call does the same work.
 *
 * <p>The {@code generated} rows run the classes telescope-codegen writes for {@link
 * UpMappers#LINES} and {@link UpMappers#TAGS}, and the {@code runtime} rows the same updaters on
 * the runtime path. {@code linesHandWritten} indexes the held lines by {@code id} and sets each
 * sent line's two properties, and {@code tagsHandWritten} clears the held list and adds the sent
 * values. No change to telescope moves them, so they are the controls a run is read against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=UpdateCollectionBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class UpdateCollectionBenchmark {

  @Param({ "10", "100", "1000" })
  public int size;

  private UpOrder order;
  private UpLinesEdit lines;
  private UpTagsEdit tags;

  @Setup
  public void setup() {
    order = new UpOrder();
    final var edits = new ArrayList<UpLineEdit>(size);
    final var values = new ArrayList<String>(size);
    for (var i = 0; i < size; i++) {
      final var id = (long) i + 1;
      order.getLines().add(new UpLine(id, "sku-" + i, i));
      order.getTags().add("t" + i);
      edits.add(new UpLineEdit(id, "sku-" + i, i));
      values.add("t" + i);
    }
    lines = new UpLinesEdit(List.copyOf(edits));
    tags = new UpTagsEdit(List.copyOf(values));
    CodePaths.generated(UpMappers.LINES.explain(), UpMappers.LINE.explain(), UpMappers.TAGS.explain());
    CodePaths.runtime(
      UpMappers.Runtime.LINES.explain(),
      UpMappers.Runtime.LINE.explain(),
      UpMappers.Runtime.TAGS.explain()
    );
    final var first = order.getLines().getFirst();
    linesGenerated();
    linesRuntime();
    tagsGenerated();
    tagsRuntime();
    if (order.getLines().getFirst() != first || order.getLines().size() != size || order.getTags().size() != size) {
      throw new IllegalStateException("an update replaced a line or changed the size it measures");
    }
  }

  @Benchmark
  public UpOrder linesGenerated() {
    return UpMappers.LINES.update(order, lines);
  }

  @Benchmark
  public UpOrder linesRuntime() {
    return UpMappers.Runtime.LINES.update(order, lines);
  }

  @Benchmark
  public UpOrder linesHandWritten() {
    final var held = order.getLines();
    final var byId = HashMap.<Long, UpLine>newHashMap(held.size());
    for (final var line : held) byId.put(line.getId(), line);
    for (final var sent : lines.lines()) {
      final var line = byId.get(sent.id());
      if (sent.sku() != null) line.setSku(sent.sku());
      if (sent.quantity() != null) line.setQuantity(sent.quantity());
    }
    return order;
  }

  @Benchmark
  public UpOrder tagsGenerated() {
    return UpMappers.TAGS.update(order, tags);
  }

  @Benchmark
  public UpOrder tagsRuntime() {
    return UpMappers.Runtime.TAGS.update(order, tags);
  }

  @Benchmark
  public UpOrder tagsHandWritten() {
    final var held = order.getTags();
    held.clear();
    held.addAll(tags.tags());
    return order;
  }
}

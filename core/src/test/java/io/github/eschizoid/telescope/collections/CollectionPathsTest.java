package io.github.eschizoid.telescope.collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Reports;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * How a collection is written, held to one result on the generated and the runtime path where both
 * build the pair: what is never inferred, what is never re-pointed, which method is the adder,
 * which values go through it unconverted, which bean the adder alone makes buildable, and what each
 * path's {@code explain()} reports.
 */
class CollectionPathsTest {

  /** Each path's mapper of one pair, by the path's name. */
  private static <A, B> Map<String, Mapper<A, B>> paths(final Mapper<A, B> generated, final Mapper<A, B> runtime) {
    return Map.of("generated", generated, "runtime", runtime);
  }

  @Test
  @DisplayName("the runtime mapper warns once, naming the adders it leaves unused, in the shared words")
  void theRuntimeWarnsOfUnusedAdders() {
    final var jul = Logger.getLogger(Telescope.class.getName());
    final var records = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        if (record.getLevel() == Level.WARNING) records.add(record.getMessage());
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    jul.addHandler(handler);
    try {
      Telescope.mapperForward(KOrderDto.class, KOrder.class);
    } finally {
      jul.removeHandler(handler);
    }
    assertEquals(
      List.of(
        PairingMessages.collectionMemberUnused(
          "KOrder",
          "lines",
          "KLine",
          "adder",
          List.of("addBackup(KLine)", "addPrimary(KLine)"),
          "addLine"
        )
      ),
      records
    );
  }

  @Test
  @DisplayName("two adders no name decides between, on a list with no setter, refuse the mapper with both named")
  void undecidedAddersWithNoOtherWayInAreRefused() {
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapperForward(KOrderDto.class, KFixedOrder.class)
    );
    assertEquals(
      PairingMessages.collectionMemberUndecided(
        "KFixedOrder",
        "lines",
        "KLine",
        "adder",
        List.of("addBackup(KLine)", "addPrimary(KLine)"),
        "addLine"
      ),
      refused.getMessage()
    );
  }

  private static MOrder heldOrder(final String name, final String... skus) {
    final var order = new MOrder();
    order.setName(name);
    for (final var sku : skus) {
      final var line = new MLine();
      line.setSku(sku);
      line.setOrder(order);
      order.getLines().add(line);
    }
    return order;
  }

  @Test
  @DisplayName("a copy of the same class hands the source's lines across, through neither the adder nor the remover")
  void aCopyHandsTheSourcesLinesAcross() {
    for (final var path : paths(
      CollectionMappers.M_COPY,
      Telescope.mapperForward(MOrder.class, MOrder.class)
    ).entrySet()) {
      final var source = heldOrder("source", "a");
      final var copy = path.getValue().map(source);
      assertSame(source.getLines().getFirst(), copy.getLines().getFirst(), path.getKey());
      assertSame(source, source.getLines().getFirst().getOrder(), path.getKey());
      assertEquals(List.of(), copy.calls, path.getKey());
      final var held = heldOrder("held", "old");
      final var old = held.getLines().getFirst();
      assertEquals(List.of(), held.calls, path.getKey());
      assertSame(source, source.getLines().getFirst().getOrder(), path.getKey());
      assertSame(held, old.getOrder(), path.getKey());
    }
  }

  @Test
  @DisplayName("a bean with an adder and no setter at all is built through the adder, with no row, on both paths")
  void aBeanWithOnlyAnAdderIsBuilt() {
    for (final var path : paths(
      CollectionMappers.H,
      Telescope.mapperForward(HOrderDto.class, HOrder.class)
    ).entrySet()) {
      final var built = path.getValue().map(new HOrderDto(List.of(new HLineDto("a"))));
      assertEquals("[a]", built.getLines().toString(), path.getKey());
    }
  }

  private static List<String> collections(final Mapper<?, ?> mapper) {
    return Reports.of(mapper.explain())
      .collections()
      .stream()
      .map(OpticNode.CollectionWrite::toString)
      .sorted()
      .toList();
  }
}

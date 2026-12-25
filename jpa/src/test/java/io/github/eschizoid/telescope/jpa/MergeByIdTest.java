package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.eschizoid.telescope.jpa.fixtures.Basket;
import io.github.eschizoid.telescope.jpa.fixtures.BasketEdit;
import io.github.eschizoid.telescope.jpa.fixtures.BasketMappers;
import io.github.eschizoid.telescope.jpa.fixtures.BasketPatch;
import io.github.eschizoid.telescope.jpa.fixtures.LineEdit;
import io.github.eschizoid.telescope.jpa.fixtures.LinePatch;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * With this module on the class path, an edit mapper's {@code patchInto} merges a managed basket's
 * lines by identifier, on the generated path and the runtime path alike. Hibernate's statistics
 * count what the flush issues: a changed line exactly one UPDATE.
 */
class MergeByIdTest {

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("merge-by-id");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  /** A line as a test describes it, whichever form a path sends it in. */
  record Sent(Long id, String sku, int quantity) {}

  /** The two paths a basket is written in place by, each through its own edit mapper. */
  enum Path {
    GENERATED {
      @Override
      void patchInto(final Basket basket, final List<Sent> lines) {
        BasketMappers.PATCH.patchInto(basket, new BasketPatch(null, null, patches(lines), null));
      }
    },
    RUNTIME {
      @Override
      void patchInto(final Basket basket, final List<Sent> lines) {
        BasketMappers.EDIT_PATCH.patchInto(basket, new BasketEdit(null, null, edits(lines), null));
      }
    };

    abstract void patchInto(Basket basket, List<Sent> lines);

    private static List<LinePatch> patches(final List<Sent> lines) {
      return lines
        .stream()
        .map(line -> new LinePatch(line.id(), line.sku(), line.quantity()))
        .toList();
    }

    private static List<LineEdit> edits(final List<Sent> lines) {
      return lines
        .stream()
        .map(line -> new LineEdit(line.id(), line.sku(), line.quantity()))
        .toList();
    }
  }

  private static List<Sent> sent(final Basket basket) {
    return basket
      .getLines()
      .stream()
      .map(line -> new Sent(line.getId(), line.getSku(), line.getQuantity()))
      .collect(Collectors.toCollection(ArrayList::new));
  }

  /**
   * What the write and the flush issued: the statements prepared, then the entities inserted,
   * updated and deleted. An insert may also prepare the fetch of a new block of identifiers from
   * the sequence, depending on how many the session has used, so a write that inserts is described
   * by its entity counts alone.
   */
  private static String issued() {
    final var statistics = shop.statistics();
    return statistics.getPrepareStatementCount() + " statements: " + entities();
  }

  /** The entities the write and the flush inserted, updated and deleted. */
  private static String entities() {
    final var statistics = shop.statistics();
    return (
      statistics.getEntityInsertCount() +
      " INSERT, " +
      statistics.getEntityUpdateCount() +
      " UPDATE, " +
      statistics.getEntityDeleteCount() +
      " DELETE"
    );
  }

  @Test
  @DisplayName("patchInto merges the lines a partial sends")
  void patchIntoMergesTheSentLines() {
    for (final var path : Path.values()) {
      final var id = shop.seed();
      shop.withBasket(id, basket -> {
        final var apple = basket.getLines().getFirst();
        final var lines = sent(basket);
        lines.set(0, new Sent(apple.getId(), "apple", 7));
        path.patchInto(basket, lines);
        assertSame(apple, basket.getLines().getFirst(), path::name);
        assertEquals(7, apple.getQuantity(), path::name);
        assertEquals("from the orchard", apple.note(), path::name);
        assertEquals("weekly", basket.getName(), () -> path + ": the partial did not send a name");
        return null;
      });
      assertEquals("1 statements: 0 INSERT, 1 UPDATE, 0 DELETE", issued(), path::name);
    }
  }
}

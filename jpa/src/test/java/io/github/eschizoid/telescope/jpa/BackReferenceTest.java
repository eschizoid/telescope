package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.jpa.fixtures.ItemPatch;
import io.github.eschizoid.telescope.jpa.fixtures.Pallet;
import io.github.eschizoid.telescope.jpa.fixtures.PalletPatch;
import io.github.eschizoid.telescope.jpa.fixtures.Sack;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import io.github.eschizoid.telescope.jpa.fixtures.YardMappers;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A bidirectional {@code @OneToMany} written in place, with no row naming how: each new element is
 * pointed at its owner before the flush, through the owner's adder where it has one and through the
 * property {@code mappedBy} names where it has none, and each element taken out goes through the
 * owner's remover, or has that property cleared. Hibernate's statistics count what the flush
 * issues: a new element is one INSERT carrying its foreign key, an orphan one DELETE and nothing
 * else, and an element of an association without orphan removal one UPDATE nulling its key. The
 * generated and the runtime mapper are held to the same counts.
 */
class BackReferenceTest {

  private static Shop shop;

  private static final EditMapper<PalletPatch, Pallet> PALLET_PATCH = Telescope.edits(PalletPatch.class, Pallet.class);

  @BeforeAll
  static void open() {
    shop = Shop.open("back-reference");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  /** Each path's edit mapper of a pair, by the path's name. */
  private static <A, B> Map<String, EditMapper<A, B>> editPaths(
    final EditMapper<A, B> generated,
    final EditMapper<A, B> runtime
  ) {
    return Map.of("generated", generated, "runtime", runtime);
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

  /** The foreign key each item of {@code entity} with {@code label} carries in the database. */
  private static List<Object> keysOf(final String entity, final String owner, final String label) {
    return shop.inSession(session ->
      session
        .createQuery(
          "select o.id from " + entity + " i left join i." + owner + " o where i.label = :label",
          Object.class
        )
        .setParameter("label", label)
        .getResultList()
    );
  }

  private static Long seedPallet(final String... labels) {
    return shop.inSession(session -> {
      final var pallet = new Pallet();
      pallet.setName("pallet");
      for (final var label : labels) {
        final var sack = new Sack(label);
        sack.setPallet(pallet);
        pallet.getSacks().add(sack);
      }
      session.persist(pallet);
      return pallet.getId();
    });
  }

  @Test
  @DisplayName("a PATCH that drops an element and adds one unlinks the first and links the second")
  void aPatchUnlinksAndLinks() {
    for (final var path : editPaths(YardMappers.PALLET_PATCH, PALLET_PATCH).entrySet()) {
      final var dropped = "corn-" + path.getKey();
      final var added = "barley-" + path.getKey();
      final var id = seedPallet("rice", dropped);
      shop.withEntity(
        Pallet.class,
        id,
        pallet -> pallet.getSacks().size(),
        pallet -> {
          final var sent = new ArrayList<ItemPatch>();
          for (final var sack : pallet.getSacks()) sent.add(new ItemPatch(sack.getId(), sack.getLabel()));
          sent.removeLast();
          sent.add(new ItemPatch(null, added));
          path.getValue().patchInto(pallet, new PalletPatch(null, null, sent));
          return null;
        }
      );
      assertEquals("1 INSERT, 1 UPDATE, 0 DELETE", entities(), path.getKey());
      assertEquals(Collections.singletonList(null), keysOf("Sack", "pallet", dropped), path.getKey());
      assertEquals(List.of(id), keysOf("Sack", "pallet", added), path.getKey());
    }
  }
}

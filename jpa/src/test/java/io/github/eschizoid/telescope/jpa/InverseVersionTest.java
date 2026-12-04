package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.edits;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import io.github.eschizoid.telescope.jpa.fixtures.Barrel;
import io.github.eschizoid.telescope.jpa.fixtures.BarrelMappers;
import io.github.eschizoid.telescope.jpa.fixtures.BarrelSent;
import io.github.eschizoid.telescope.jpa.fixtures.Flask;
import io.github.eschizoid.telescope.jpa.fixtures.FlaskSent;
import io.github.eschizoid.telescope.jpa.fixtures.Keg;
import io.github.eschizoid.telescope.jpa.fixtures.KegMappers;
import io.github.eschizoid.telescope.jpa.fixtures.KegSent;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import io.github.eschizoid.telescope.jpa.fixtures.Tap;
import io.github.eschizoid.telescope.jpa.fixtures.TapSent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins that an edit changing a {@code mappedBy} collection increments the owner's version exactly
 * once, on both paths, which the provider does not do for a collection its elements map: a change
 * to the members or to an element written in place increments it at the next flush, a second edit
 * made against the version the first one read is refused as stale, an edit that also changes a
 * column of the owner increments it once, through the owner's own UPDATE, and an edit that changes
 * nothing, or one to a collection the provider's optimistic locking already includes, adds nothing.
 */
class InverseVersionTest {

  /** The runtime edit mappers of the same pairs. */
  static final class Runtime {

    static final EditMapper<BarrelSent, Barrel> BARREL = edits(BarrelSent.class, Barrel.class);

    static final EditMapper<FlaskSent, Flask> FLASK = edits(FlaskSent.class, Flask.class);

    static final EditMapper<KegSent, Keg> KEG = edits(KegSent.class, Keg.class);

    static final EditMapper<TapSent, Tap> TAP = edits(TapSent.class, Tap.class);
  }

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("inverse-version");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  private static Map<String, EditMapper<BarrelSent, Barrel>> paths() {
    return Map.of("generated", BarrelMappers.BARREL, "runtime", Runtime.BARREL);
  }

  /** A barrel at version 0 holding one flask of "old"; answers the two identifiers. */
  private static long[] seed() {
    return shop.inSession(session -> {
      final var barrel = new Barrel();
      barrel.setLabel("red");
      final var flask = new Flask();
      flask.setWine("old");
      flask.setBarrel(barrel);
      barrel.getFlasks().add(flask);
      session.persist(barrel);
      session.flush();
      return new long[] { barrel.getId(), flask.getId() };
    });
  }

  private static Barrel stored(final long id) {
    return shop.inSession(session -> {
      final var barrel = session.find(Barrel.class, id);
      barrel.getFlasks().size();
      return barrel;
    });
  }

  /**
   * Patches the barrel in a session of its own, flushed once the edit is made; answers the barrel.
   */
  private static Barrel patch(final EditMapper<BarrelSent, Barrel> edits, final long id, final BarrelSent sent) {
    return shop.withEntity(
      Barrel.class,
      id,
      barrel -> barrel.getFlasks().size(),
      barrel -> edits.patchInto(barrel, sent)
    );
  }

  @Test
  @DisplayName("a patchInto that changes only the flasks increments the barrel's version at the flush")
  void aChangeOfTheMembersIncrementsTheVersion() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      final var barrel = patch(
        path.getValue(),
        ids[0],
        new BarrelSent(null, 0, null, List.of(new FlaskSent(null, null, "new")))
      );
      assertEquals(1, barrel.getVersion(), path.getKey() + ": the entity holds the version the flush wrote");
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey());
      assertEquals("new", stored(ids[0]).getFlasks().getFirst().getWine(), path.getKey());
    }
  }

  @Test
  @DisplayName("the flush of the commit increments the version where the edit was not flushed before")
  void theCommitIncrementsTheVersion() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      shop.inSession(session -> {
        final var barrel = session.find(Barrel.class, ids[0]);
        barrel.getFlasks().size();
        return path.getValue().patchInto(barrel, new BarrelSent(null, 0, null, List.of()));
      });
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey());
      assertEquals(List.of(), stored(ids[0]).getFlasks(), path.getKey());
    }
  }

  @Test
  @DisplayName("a second edit of the flasks made against the version the first one read is refused as stale")
  void aSecondEditOfTheMembersIsStale() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      patch(path.getValue(), ids[0], new BarrelSent(null, 0, null, List.of(new FlaskSent(null, null, "first"))));
      assertThrows(StaleEditException.class, () ->
        patch(path.getValue(), ids[0], new BarrelSent(null, 0, null, List.of(new FlaskSent(null, null, "second"))))
      );
      assertEquals("first", stored(ids[0]).getFlasks().getFirst().getWine(), path.getKey());
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName("a patchInto that changes a flask written in place increments the barrel's version")
  void aChangedElementIncrementsTheVersion() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      patch(path.getValue(), ids[0], new BarrelSent(null, 0, null, List.of(new FlaskSent(ids[1], 0L, "aged"))));
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey());
      assertEquals("aged", stored(ids[0]).getFlasks().getFirst().getWine(), path.getKey());
    }
  }

  @Test
  @DisplayName("a patchInto that sends the flasks as they are, or no flasks for none, leaves the version")
  void anUnchangedCollectionLeavesTheVersion() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      patch(path.getValue(), ids[0], new BarrelSent(null, 0, null, List.of(new FlaskSent(ids[1], 0L, "old"))));
      assertEquals(0, stored(ids[0]).getVersion(), path.getKey() + ": a flask written in place unchanged");
      patch(path.getValue(), ids[0], new BarrelSent(null, 0, null, List.of()));
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey() + ": the flask removed");
      patch(path.getValue(), ids[0], new BarrelSent(null, 1, null, List.of()));
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey() + ": no flasks sent for none held");
    }
  }

  @Test
  @DisplayName("a patchInto that changes the label and the flasks increments the version once, by one UPDATE")
  void aChangeOfBothIncrementsOnce() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      patch(path.getValue(), ids[0], new BarrelSent(null, 0, "blue", List.of(new FlaskSent(null, null, "new"))));
      assertEquals(1, shop.statistics().getEntityUpdateCount(), path.getKey());
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey());
      assertEquals("blue", stored(ids[0]).getLabel(), path.getKey());
    }
  }

  @Test
  @DisplayName("an edit through a lazy reference to the barrel increments the entity the reference stands for")
  void anEditThroughAReferenceIncrementsTheEntity() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      shop.inSession(session -> {
        final var reference = session.getReference(Barrel.class, ids[0]);
        return path.getValue().patchInto(reference, new BarrelSent(null, 0, null, List.of()));
      });
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey());
      assertEquals(List.of(), stored(ids[0]).getFlasks(), path.getKey());
    }
  }

  @Test
  @DisplayName("an edit of a detached barrel's flasks is written in memory, and nothing is incremented")
  void aDetachedEntityIsNotIncremented() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      final var detached = stored(ids[0]);
      path.getValue().patchInto(detached, new BarrelSent(null, 0, null, List.of(new FlaskSent(null, null, "new"))));
      assertEquals("new", detached.getFlasks().getFirst().getWine(), path.getKey());
      assertEquals(0, detached.getVersion(), path.getKey());
      assertEquals(0, stored(ids[0]).getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName("a collection the provider's optimistic locking includes is incremented by the provider alone")
  void anOptimisticallyLockedCollectionIsTheProvidersAlone() {
    for (final var path : Map.of("generated", KegMappers.KEG, "runtime", Runtime.KEG).entrySet()) {
      final long id = shop.inSession(session -> {
        final var keg = new Keg();
        keg.setLabel("pale");
        session.persist(keg);
        return keg.getId();
      });
      shop.withEntity(
        Keg.class,
        id,
        keg -> keg.getTaps().size(),
        keg -> path.getValue().patchInto(keg, new KegSent(0, null, List.of(new TapSent(null, "ale"))))
      );
      shop.withEntity(
        Keg.class,
        id,
        keg -> keg.getTaps().size(),
        keg -> path.getValue().patchInto(keg, new KegSent(1, "dark", List.of(new TapSent(null, "stout"))))
      );
      final int version = shop.inSession(session -> session.find(Keg.class, id).getVersion());
      assertEquals(2, version, path.getKey() + ": one increment for each edit");
    }
  }
}

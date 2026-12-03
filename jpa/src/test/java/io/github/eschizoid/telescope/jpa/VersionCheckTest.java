package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Cases.cases;
import static io.github.eschizoid.telescope.mapping.Mapping.drop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import io.github.eschizoid.telescope.jpa.fixtures.Barrel;
import io.github.eschizoid.telescope.jpa.fixtures.BarrelMappers;
import io.github.eschizoid.telescope.jpa.fixtures.BarrelSent;
import io.github.eschizoid.telescope.jpa.fixtures.Flask;
import io.github.eschizoid.telescope.jpa.fixtures.FlaskSent;
import io.github.eschizoid.telescope.jpa.fixtures.Ledger;
import io.github.eschizoid.telescope.jpa.fixtures.Pour;
import io.github.eschizoid.telescope.jpa.fixtures.PourSent;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import jakarta.persistence.OptimisticLockException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins that an edit mapper checks the version its source sends against the one the entity it writes
 * into holds, on both paths, before anything is written: a stale {@code patchInto}, {@code into} or
 * {@code patch}, and a stale element merged by identifier, are refused with a {@link
 * StaleEditException} and leave the row as it was, which Hibernate's statistics count as no UPDATE;
 * a current one is written, and the version is the provider's increment of it. A source sending no
 * version, or a {@code drop} of it, checks nothing.
 */
class VersionCheckTest {

  /** The runtime edit mappers of the same pairs. */
  static final class Runtime {

    static final EditMapper<BarrelSent, Barrel> BARREL = edits(BarrelSent.class, Barrel.class);

    static final EditMapper<FlaskSent, Flask> FLASK = edits(FlaskSent.class, Flask.class);

    static final EditMapper<PourSent, Pour> POUR = edits(
      PourSent.class,
      Pour.class,
      cases(PourSent.Wine.class, Pour.Wine.class)
    );
  }

  /** The source of a ledger sending its version as a primitive. */
  record PrimitiveSent(int version, String note) {}

  /** The source of a ledger sending its version as text. */
  record TextSent(String version, String note) {}

  /** The source of a ledger sending its version, which a row drops. */
  record DroppedSent(Integer version, String note) {}

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("version-check");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  private static Map<String, EditMapper<BarrelSent, Barrel>> paths() {
    return Map.of("generated", BarrelMappers.BARREL, "runtime", Runtime.BARREL);
  }

  /**
   * A barrel holding one flask, then its label changed in a session of its own so it is at version
   * 1 while the flask stays at 0; answers the two identifiers.
   */
  private static long[] seed() {
    final var ids = shop.inSession(session -> {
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
    shop.inSession(session -> {
      session.find(Barrel.class, ids[0]).setLabel("white");
      return null;
    });
    return ids;
  }

  private static Barrel stored(final long id) {
    return shop.inSession(session -> {
      final var barrel = session.find(Barrel.class, id);
      barrel.getFlasks().size();
      return barrel;
    });
  }

  @Test
  @DisplayName("a stale patchInto is refused naming the entity, its id and both versions, and issues no UPDATE")
  void stalePatchIntoIsRefused() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      // Each lambda answers the refusal's message, so no method of this class names the exception
      // in its signature, which the run without the module, and its classes, resolves.
      final var refused = shop.withEntity(
        Barrel.class,
        ids[0],
        barrel -> barrel.getFlasks().size(),
        barrel -> {
          final var thrown = assertThrows(StaleEditException.class, () ->
            path.getValue().patchInto(barrel, new BarrelSent(null, 0, "blue", null))
          );
          assertSame(barrel, thrown.getEntity(), path.getKey());
          assertEquals(1, thrown.getHeldVersion(), path.getKey());
          assertEquals(0, thrown.getSentVersion(), path.getKey());
          assertTrue(thrown instanceof OptimisticLockException, path.getKey());
          assertEquals("white", barrel.getLabel(), path.getKey() + ": nothing is written");
          return thrown.getMessage();
        }
      );
      assertEquals(0, shop.statistics().getEntityUpdateCount(), path.getKey());
      assertEquals(
        "Barrel " +
          ids[0] +
          " has changed since the edit read it: Barrel.version is 1, and the edit sends 0." +
          " Read it again and resend the edit.",
        refused,
        path.getKey()
      );
      assertEquals("white", stored(ids[0]).getLabel(), path.getKey());
      assertEquals(1, stored(ids[0]).getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName("a current patchInto issues one UPDATE, and the provider increments the version it sent")
  void currentPatchIntoIsWritten() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      shop.withEntity(
        Barrel.class,
        ids[0],
        barrel -> barrel.getFlasks().size(),
        barrel -> path.getValue().patchInto(barrel, new BarrelSent(null, 1, "blue", null))
      );
      assertEquals(1, shop.statistics().getEntityUpdateCount(), path.getKey());
      assertEquals("blue", stored(ids[0]).getLabel(), path.getKey());
      assertEquals(2, stored(ids[0]).getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName("a patchInto that sends no version is written unchecked")
  void absentVersionIsNotChecked() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      shop.withEntity(
        Barrel.class,
        ids[0],
        barrel -> barrel.getFlasks().size(),
        barrel -> path.getValue().patchInto(barrel, new BarrelSent(null, null, "blue", null))
      );
      assertEquals("blue", stored(ids[0]).getLabel(), path.getKey());
    }
  }

  @Test
  @DisplayName("a stale into is refused before its collection is touched, and a current one is written")
  void staleIntoIsRefused() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      shop.withEntity(
        Barrel.class,
        ids[0],
        barrel -> barrel.getFlasks().size(),
        barrel -> {
          final var held = barrel.getFlasks().getFirst();
          assertThrows(StaleEditException.class, () ->
            path.getValue().into(barrel, new BarrelSent(null, 0, "blue", List.of()))
          );
          assertEquals(List.of(held), barrel.getFlasks(), path.getKey() + ": the flasks are as they were");
          return null;
        }
      );
      assertEquals(0, shop.statistics().getEntityUpdateCount(), path.getKey());
      assertEquals(0, shop.statistics().getEntityDeleteCount(), path.getKey());
      shop.withEntity(
        Barrel.class,
        ids[0],
        barrel -> barrel.getFlasks().size(),
        barrel ->
          path.getValue().into(barrel, new BarrelSent(null, 1, "blue", List.of(new FlaskSent(ids[1], 0L, "new"))))
      );
      assertEquals("blue", stored(ids[0]).getLabel(), path.getKey());
      assertEquals("new", stored(ids[0]).getFlasks().getFirst().getWine(), path.getKey());
    }
  }

  @Test
  @DisplayName("a stale element merged by identifier refuses the whole edit, its owner's properties included")
  void staleElementIsRefused() {
    for (final var path : paths().entrySet()) {
      final var ids = seed();
      shop.inSession(session -> {
        session.find(Flask.class, ids[1]).setWine("young");
        return null;
      });
      final var refused = shop.withEntity(
        Barrel.class,
        ids[0],
        barrel -> barrel.getFlasks().size(),
        barrel ->
          assertThrows(StaleEditException.class, () ->
            path
              .getValue()
              .patchInto(barrel, new BarrelSent(null, 1, "blue", List.of(new FlaskSent(ids[1], 0L, "rioja"))))
          ).getMessage()
      );
      assertEquals(0, shop.statistics().getEntityUpdateCount(), path.getKey());
      assertTrue(refused.startsWith("Flask " + ids[1] + " has changed"), refused);
      final var stored = stored(ids[0]);
      assertEquals("white", stored.getLabel(), path.getKey());
      assertEquals("young", stored.getFlasks().getFirst().getWine(), path.getKey());
    }
  }

  @Test
  @DisplayName("patch refuses a partial made against another version than the base's")
  void stalePatchIsRefused() {
    for (final var path : paths().entrySet()) {
      final var base = new Barrel();
      base.setVersion(4);
      base.setLabel("red");
      assertThrows(StaleEditException.class, () -> path.getValue().patch(base, new BarrelSent(null, 3, "blue", null)));
      assertEquals("blue", path.getValue().patch(base, new BarrelSent(null, 4, "blue", null)).getLabel());
    }
  }

  @Test
  @DisplayName("between two sealed interfaces, the mapper of the target's case checks the version it sends")
  void aSealedCaseChecksItsVersion() {
    final var held = new Pour.Wine(3L, 4L);
    assertThrows(StaleEditException.class, () -> Runtime.POUR.patchInto(held, new PourSent.Wine(3L, "rioja")));
    assertThrows(StaleEditException.class, () -> Runtime.POUR.into(held, new PourSent.Wine(3L, "rioja")));
    assertNull(held.getName(), "nothing is written");
    Runtime.POUR.patchInto(held, new PourSent.Wine(4L, "rioja"));
    assertEquals("rioja", held.getName());
  }

  @Test
  @DisplayName("forward builds a new entity with no version, whatever the source sends")
  void forwardIgnoresTheVersion() {
    for (final var path : paths().entrySet()) {
      assertEquals(0, path.getValue().forward(new BarrelSent(null, 7, "blue", null)).getVersion(), path.getKey());
    }
  }

  @Test
  @DisplayName("explain says the version is checked and never written")
  void explainSaysChecked() {
    final var report = Runtime.BARREL.explain().toString();
    assertTrue(
      report.contains("version") && report.contains("checked against the held version, never written"),
      report
    );
  }

  @Test
  @DisplayName("a version sent as a primitive or as another type is refused when the mapper is built")
  void mistypedVersionIsRefused() {
    final var primitive = assertThrows(IllegalArgumentException.class, () -> edits(PrimitiveSent.class, Ledger.class));
    assertEquals(
      "PrimitiveSent.version is checked against Ledger.version, the version the persistence provider" +
        " increments, and an int is always sent, so an edit that sends no version would be refused as stale." +
        " Send it as an Integer, so an absent version is null, or drop it.",
      primitive.getMessage()
    );
    final var text = assertThrows(IllegalArgumentException.class, () -> edits(TextSent.class, Ledger.class));
    assertEquals(
      "TextSent.version is checked against Ledger.version, the version the persistence provider increments," +
        " so it is sent as an Integer, and it is a String. Send it as an Integer, or drop it.",
      text.getMessage()
    );
  }

  @Test
  @DisplayName("a dropped version is neither checked nor refused")
  void droppedVersionIsNotChecked() {
    final var mapper = edits(DroppedSent.class, Ledger.class, drop(DroppedSent::version));
    final var held = new Ledger(7L, 2);
    mapper.patchInto(held, new DroppedSent(9, "noted"));
    assertEquals("noted", held.getNote());
    assertNull(mapper.forward(new DroppedSent(9, "new")).getId());
  }
}

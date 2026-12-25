package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.jpa.fixtures.Barrel;
import io.github.eschizoid.telescope.jpa.fixtures.Flask;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A two-way mapper's {@code into} that changes a {@code mappedBy} collection increments the owner's
 * version once, at the next flush, which the provider does not do for a collection its elements
 * map; one that changes nothing leaves the version where it was.
 */
class IntoVersionTest {

  /** A barrel as a form sends it. */
  public record BarrelForm(Long id, int version, String label, List<FlaskForm> flasks) {}

  /** A flask as a form sends it. */
  public record FlaskForm(Long id, Long version, String wine) {}

  static final TwoWayMapper<BarrelForm, Barrel> BARREL = Telescope.mapper(BarrelForm.class, Barrel.class);

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("into-version");
  }

  @AfterAll
  static void close() {
    shop.close();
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

  private static int storedVersion(final long id) {
    return shop.inSession(session -> session.find(Barrel.class, id).getVersion());
  }

  private static void into(final long id, final List<FlaskForm> flasks) {
    shop.withEntity(
      Barrel.class,
      id,
      barrel -> barrel.getFlasks().size(),
      barrel -> BARREL.into(barrel, new BarrelForm(id, 0, "red", flasks))
    );
  }

  @Test
  @DisplayName("an into that changes only the flasks increments the barrel's version once at the flush")
  void aChangeOfTheMembersIncrementsTheVersion() {
    final var ids = seed();
    into(ids[0], List.of(new FlaskForm(null, null, "new")));
    assertEquals(1, storedVersion(ids[0]));
  }

  @Test
  @DisplayName("an into that sends the flasks the barrel holds, as they are, leaves the version")
  void anUnchangedCollectionLeavesTheVersion() {
    final var ids = seed();
    into(ids[0], List.of(new FlaskForm(ids[1], 0L, "old")));
    assertEquals(0, storedVersion(ids[0]));
  }
}

package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.drop;
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pins fan-out: one source field feeding several target components, one row per target.
 *
 * <p>A single audit field ({@code businessUnit}) lands on two correlated target columns ({@code
 * cretnUserId} and {@code lastUpdtdUserId}). A forward-only mapper broadcasts the source value to
 * every target its rows name. A mapper that converts both ways rebuilds each source field from one
 * target, so it refuses a second target by name whichever order the rows come in.
 */
class SameSourceMultiTargetTest {

  record SourceRow(String businessUnit, String payload) {}

  record TargetRow(String cretnUserId, String lastUpdtdUserId, String payload) {}

  @Nested
  @DisplayName("a forward-only mapper broadcasts the source value to every target row")
  class ForwardFanout {

    @Test
    @DisplayName("two rows with the same source land on both target columns")
    void fanOutBroadcast() {
      final var mapper = Telescope.mapperForward(
        SourceRow.class,
        TargetRow.class,
        to(SourceRow::businessUnit, TargetRow::cretnUserId),
        to(SourceRow::businessUnit, TargetRow::lastUpdtdUserId)
      );

      final var out = mapper.map(new SourceRow("US-CENTRAL", "hello"));

      assertEquals("US-CENTRAL", out.cretnUserId(), "first row's target receives the source value");
      assertEquals("US-CENTRAL", out.lastUpdtdUserId(), "second row's target receives the same source value");
      assertEquals("hello", out.payload(), "unrelated same-named field still auto-binds");
    }
  }

  record Inner(String businessUnit) {}

  record InnerDto(String cretnUserId, String lastUpdtdUserId) {}

  record Outer(Inner inner) {}

  record OuterDto(InnerDto inner) {}

  @Nested
  @DisplayName("rows keyed to a nested pair are held to the same rule there")
  class NestedFanout {

    @Test
    @DisplayName("a forward-only mapper broadcasts a fan-out keyed to the pair it recurses into")
    void nestedFanOutBroadcast() {
      final var mapper = Telescope.mapperForward(
        Outer.class,
        OuterDto.class,
        to(Inner::businessUnit, InnerDto::cretnUserId),
        to(Inner::businessUnit, InnerDto::lastUpdtdUserId)
      );
      assertEquals(
        new OuterDto(new InnerDto("US-CENTRAL", "US-CENTRAL")),
        mapper.map(new Outer(new Inner("US-CENTRAL")))
      );
    }
  }

  @Nested
  @DisplayName("a field both dropped and written is refused by name on every factory")
  class DroppedAndWritten {

    @Test
    @DisplayName("a drop before a write is refused")
    void dropThenWrite() {
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        Telescope.mapperForward(
          SourceRow.class,
          TargetRow.class,
          drop(SourceRow::businessUnit),
          to(SourceRow::businessUnit, TargetRow::cretnUserId)
        )
      );
      assertEquals(PairingMessages.droppedAndWritten("SourceRow", "TargetRow", "businessUnit"), refused.getMessage());
    }

    @Test
    @DisplayName("a write before a drop is refused")
    void writeThenDrop() {
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        Telescope.mapperForward(
          SourceRow.class,
          TargetRow.class,
          to(SourceRow::businessUnit, TargetRow::cretnUserId),
          drop(SourceRow::businessUnit)
        )
      );
      assertEquals(PairingMessages.droppedAndWritten("SourceRow", "TargetRow", "businessUnit"), refused.getMessage());
    }
  }

  record Src(String n) {}

  record Tgt(String a, String b) {}

  record Three(String a, String b, String c) {}

  record Ad(String a, String b) {}

  record Deep(Ad addr) {}

  record Single(String a) {}

  private static final Telescope<Src, String> SRC_N = Telescope.of(Src.class).field(Src::n);

  private static Telescope<Tgt, String> tgt(final Telescope.Accessor<Tgt, String> property) {
    return Telescope.of(Tgt.class).field(property);
  }

  /** The message of the refusal building {@code mapper} throws. */
  private static String refused(final Runnable mapper) {
    return assertThrows(IllegalArgumentException.class, mapper::run).getMessage();
  }

  @Nested
  @DisplayName("a row with a path on one side writes the property as an accessor row does")
  class PathRows {

    @Test
    @DisplayName("a forward-only mapper broadcasts through path rows")
    void forwardOnlyBroadcasts() {
      final var mapper = Telescope.mapperForward(Src.class, Tgt.class, to(SRC_N, Tgt::a), to(Src::n, tgt(Tgt::b)));
      assertEquals(new Tgt("v", "v"), mapper.map(new Src("v")));
    }

    @Test
    @DisplayName("a drop beside a path row writing the property is refused, either side a path, either order")
    void dropBesidePath() {
      final var dropped = PairingMessages.droppedAndWritten("Src", "Single", "n");
      final var single = Telescope.of(Single.class).field(Single::a);
      assertEquals(
        dropped,
        refused(() -> Telescope.mapperForward(Src.class, Single.class, drop(Src::n), to(Src::n, single)))
      );
      assertEquals(
        dropped,
        refused(() -> Telescope.mapperForward(Src.class, Single.class, to(Src::n, single), drop(Src::n)))
      );
      assertEquals(
        dropped,
        refused(() -> Telescope.mapperForward(Src.class, Single.class, drop(Src::n), to(SRC_N, Single::a)))
      );
      assertEquals(
        dropped,
        refused(() -> Telescope.mapperForward(Src.class, Single.class, to(SRC_N, Single::a), drop(Src::n)))
      );
    }
  }
}

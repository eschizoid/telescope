package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.internal.NativeImage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A two-way {@code to(src, tgt, forward, backward)} row is typed by Java from what both functions
 * take and give, so a {@code backward} giving a class wider than the source property compiles. The
 * mapper decides from the property's own type whether what {@code backward} gives can be written
 * back.
 */
class TwoWayBackwardResultTest {

  record Counted(int count) {}

  record Texted(String text) {}

  /** Conversions between a count and its text; each {@code back} form gives a different class. */
  static final class Counts {

    private Counts() {}

    static String text(final Number count) {
      return String.valueOf(count);
    }

    static Long backLong(final String text) {
      return Long.valueOf(text);
    }

    static Integer backInteger(final String text) {
      return Integer.valueOf(text);
    }

    static int backInt(final String text) {
      return Integer.parseInt(text);
    }

    static Number backNumber(final String text) {
      if (text.startsWith("L")) return Long.valueOf(text.substring(1));
      return Integer.valueOf(text);
    }
  }

  private static final String REFUSAL =
    "Deep map Counted → Texted: the to(...) row converting 'count' converts it back through" +
    " Counts::backLong, which gives Long, and the source's 'count' holds int, which no Long is. Have" +
    " backward give int, or convert 'count' one way with toOneWay(...) in a Telescope.mapperForward(...)" +
    " mapper.";

  @Test
  @DisplayName("a backward giving a class the property cannot hold is refused by name when the mapper is built")
  void aBackwardGivingAnUnheldClassIsRefusedWhenBuilt() {
    if (NativeImage.IN_IMAGE) {
      final var mapper = Telescope.mapper(
        Counted.class,
        Texted.class,
        to(Counted::count, Texted::text, Counts::text, Counts::backLong)
      );
      assertThrows(ClassCastException.class, () -> mapper.backward(new Texted("4")));
      return;
    }
    final var refused = assertThrows(IllegalArgumentException.class, () ->
      Telescope.mapper(Counted.class, Texted.class, to(Counted::count, Texted::text, Counts::text, Counts::backLong))
    );
    assertEquals(REFUSAL, refused.getMessage());
  }

  @Test
  @DisplayName("the same row converts in a forward mapper, which never calls backward")
  void theRowConvertsInAForwardMapper() {
    final var mapper = Telescope.mapperForward(
      Counted.class,
      Texted.class,
      to(Counted::count, Texted::text, Counts::text, Counts::backLong)
    );
    assertEquals(new Texted("3"), mapper.forward(new Counted(3)));
  }

  @Test
  @DisplayName("a backward giving the property's wrapper or its primitive converts both ways")
  void aBackwardGivingTheWrapperOrThePrimitiveConverts() {
    final var boxed = Telescope.mapper(
      Counted.class,
      Texted.class,
      to(Counted::count, Texted::text, Counts::text, Counts::backInteger)
    );
    final var unboxed = Telescope.mapper(
      Counted.class,
      Texted.class,
      to(Counted::count, Texted::text, Counts::text, Counts::backInt)
    );
    assertEquals(new Texted("3"), boxed.forward(new Counted(3)));
    assertEquals(new Counted(4), boxed.backward(new Texted("4")));
    assertEquals(new Texted("3"), unboxed.forward(new Counted(3)));
    assertEquals(new Counted(4), unboxed.backward(new Texted("4")));
  }

  @Test
  @DisplayName("a backward giving a class the property's class extends writes each value after a check of its class")
  void aBackwardGivingAWiderClassIsCheckedOnEachValue() {
    final var mapper = Telescope.mapper(
      Counted.class,
      Texted.class,
      to(Counted::count, Texted::text, Counts::text, Counts::backNumber)
    );
    assertEquals(new Counted(4), mapper.backward(new Texted("4")));
    assertThrows(ClassCastException.class, () -> mapper.backward(new Texted("L4")));
  }

  @Test
  @DisplayName("a lambda, which gives what the row's type gives it, is left to the check of each value")
  void aLambdaIsLeftToTheCheckOfEachValue() {
    final var mapper = Telescope.mapper(
      Counted.class,
      Texted.class,
      to(Counted::count, Texted::text, Counts::text, (String text) -> Long.valueOf(text))
    );
    assertThrows(ClassCastException.class, () -> mapper.backward(new Texted("4")));
  }
}

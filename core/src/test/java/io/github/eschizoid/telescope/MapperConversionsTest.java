package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Pins {@code Telescope.asForwardMapper(...)}, which wraps a path as a {@link Mapper}. */
class MapperConversionsTest {

  record Entity(String id, String email) {}

  record Dto(String id, String email) {}

  @Nested
  @DisplayName("Telescope.asForwardMapper")
  class CrossTierConversions {

    record A(String id) {}

    record B(String id) {}

    @Test
    @DisplayName("Telescope.asForwardMapper(srcClass, tgtClass) wraps a Telescope path as a forward-only mapper")
    void telescopeAsForwardMapper() {
      // Telescope<A, A> identity — the asForwardMapper test cares about the wrapping shape, not
      // the path complexity.
      final var path = Telescope.of(A.class);
      final var fm = path.asForwardMapper(A.class, A.class);
      assertEquals(A.class, fm.sourceClass());
      assertEquals(A.class, fm.targetClass());
      final var out = fm.map(new A("o1"));
      assertEquals("o1", out.id());
    }
  }
}

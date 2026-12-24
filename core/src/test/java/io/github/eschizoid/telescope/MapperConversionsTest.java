package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pins the {@code TwoWayMapper.toForwardMapper()} and {@code Telescope.asForwardMapper(...)}
 * conversions into a {@link Mapper}.
 */
class MapperConversionsTest {

  record Entity(String id, String email) {}

  record Dto(String id, String email) {}

  @Nested
  @DisplayName("Cross-tier conversions: TwoWayMapper.toForwardMapper + Telescope.asForwardMapper")
  class CrossTierConversions {

    record A(String id) {}

    record B(String id) {}

    @Test
    @DisplayName("TwoWayMapper.toForwardMapper() projects a bidirectional TwoWayMapper to a forward-only Mapper")
    void mapperToForwardMapper() {
      final var bidi = Telescope.mapper(A.class, B.class);
      final var fm = bidi.toForwardMapper();
      assertEquals(A.class, fm.sourceClass());
      assertEquals(B.class, fm.targetClass());
      final var out = fm.map(new A("o1"));
      assertEquals("o1", out.id());
    }

    @Test
    @DisplayName(
      "TwoWayMapper.toForwardMapper() carries over afterForward hooks (the projection routes through this::forward)"
    )
    void mapperToForwardMapperCarriesHooks() {
      // Pin the javadoc contract: the projection delegates to TwoWayMapper.forward(A), which runs
      // the
      // configured hook chain. A future refactor that bypassed the chain (e.g. via iso::to) would
      // silently drop the hooks — this test catches that.
      final var bidi = Telescope.mapper(A.class, B.class).afterForward(b -> new B(b.id() + "-STAMPED"));
      final var fm = bidi.toForwardMapper();
      assertEquals("o1-STAMPED", fm.map(new A("o1")).id(), "afterForward hook fired through the projection");
    }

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

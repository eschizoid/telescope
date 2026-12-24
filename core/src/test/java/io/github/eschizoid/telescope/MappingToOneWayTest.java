package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static io.github.eschizoid.telescope.mapping.Mapping.toOneWay;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pins {@code Mapping.toOneWay(src, tgt, fn)}, the row that converts a property with one function,
 * producing a {@code ForwardOnlyTransformTo} sealed permit.
 */
class MappingToOneWayTest {

  record Entity(Instant createdAt, String label) {}

  record Dto(String createdAtIso, String label) {}

  @Nested
  @DisplayName("Telescope.mapperForward(...) — accepts toOneWay(...) rows")
  class ForwardOnly {

    @Test
    @DisplayName("forward direction runs the user's transform via mapperForward")
    void mapperForwardRuns() {
      final var projector = Telescope.mapperForward(
        Entity.class,
        Dto.class,
        toOneWay(Entity::createdAt, Dto::createdAtIso, Instant::toString),
        to(Entity::label, Dto::label)
      );

      final var entity = new Entity(Instant.parse("2026-01-01T00:00:00Z"), "x");
      assertEquals(new Dto("2026-01-01T00:00:00Z", "x"), projector.map(entity));
    }
  }
}

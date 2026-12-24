package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.constant;
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * End-to-end tests for the target-injection rows {@code Mapping.constant} and {@code
 * Mapping.compute}, MapStruct's {@code @Mapping(constant)} and {@code @Mapping(expression)},
 * written among the mapper's other rows: {@code constant} writes its literal on every call, and
 * {@code compute} calls its supplier on every call.
 */
class MappingConstantComputeTest {

  record Src(String id, String name) {}

  record Tgt(
    String id,
    String name,
    String tenant,
    int apiVersion,
    Instant createdAt,
    UUID traceId,
    Map<String, String> metadata
  ) {}

  @Nested
  @DisplayName("Mapping.constant(Tgt::field, value) — eager literal")
  class ConstantRows {

    @Test
    @DisplayName("forward stamps the literal at the target slot")
    void forwardStampsLiteral() {
      final var mapper = Telescope.mapperForward(
        Src.class,
        Tgt.class,
        to(Src::id, Tgt::id),
        to(Src::name, Tgt::name),
        constant(Tgt::tenant, "production"),
        constant(Tgt::apiVersion, 7),
        constant(Tgt::createdAt, Instant.EPOCH),
        constant(Tgt::traceId, new UUID(0, 0)),
        constant(Tgt::metadata, Map.of())
      );

      final var out = mapper.map(new Src("o-1", "Alice"));
      assertEquals("o-1", out.id());
      assertEquals("Alice", out.name());
      assertEquals("production", out.tenant());
      assertEquals(7, out.apiVersion());
      assertEquals(Instant.EPOCH, out.createdAt());
      assertEquals(new UUID(0, 0), out.traceId());
      assertEquals(Map.of(), out.metadata());
    }
  }

  @Nested
  @DisplayName("Mapping.compute(Tgt::field, Supplier) — lazy, fresh per call")
  class ComputeRows {

    @Test
    @DisplayName("forward invokes the supplier on every call (fresh container identity)")
    void freshContainerPerCall() {
      final var mapper = Telescope.mapperForward(
        Src.class,
        Tgt.class,
        to(Src::id, Tgt::id),
        to(Src::name, Tgt::name),
        constant(Tgt::tenant, "x"),
        constant(Tgt::apiVersion, 1),
        constant(Tgt::createdAt, Instant.EPOCH),
        constant(Tgt::traceId, new UUID(0, 0)),
        compute(Tgt::metadata, HashMap::new) // fresh allocation per call
      );

      final var t1 = mapper.map(new Src("a", "A"));
      final var t2 = mapper.map(new Src("b", "B"));
      assertNotSame(t1.metadata(), t2.metadata(), "compute should allocate a fresh map per forward call");
    }

    @Test
    @DisplayName("compute(Tgt::traceId, UUID::randomUUID) yields a different value on each forward")
    void freshUuidPerCall() {
      final var mapper = Telescope.mapperForward(
        Src.class,
        Tgt.class,
        to(Src::id, Tgt::id),
        to(Src::name, Tgt::name),
        constant(Tgt::tenant, "x"),
        constant(Tgt::apiVersion, 1),
        constant(Tgt::createdAt, Instant.EPOCH),
        compute(Tgt::traceId, UUID::randomUUID),
        constant(Tgt::metadata, Map.of())
      );

      final var t1 = mapper.map(new Src("a", "A"));
      final var t2 = mapper.map(new Src("a", "A"));
      assertNotEquals(t1.traceId(), t2.traceId(), "UUID::randomUUID should produce distinct values");
    }
  }
}

package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain on the runtime path builds the record it makes once, with the value of every word, as the
 * class telescope-codegen writes for the chain builds it.
 */
class MapChainOneBuildTest {

  record Sent(String id, String region) {}

  record Stamped(String id, String region, String channel) {
    static final AtomicInteger BUILT = new AtomicInteger();

    Stamped {
      BUILT.incrementAndGet();
      Objects.requireNonNull(region, "region");
      Objects.requireNonNull(channel, "channel");
    }
  }

  static final class Mappers {

    private Mappers() {}

    static final Mapper<Sent, Stamped> STAMPED = map(Sent.class)
      .to(Stamped.class)
      .set(Stamped::region)
      .from(Sent::region)
      .orElse("EMEA")
      .set(Stamped::channel)
      .to("API");
  }

  @Test
  @DisplayName("a record whose constructor refuses an empty property is built once, with the words' values in it")
  void wordsFillTheOneBuild() {
    final var before = Stamped.BUILT.get();
    final var defaulted = Mappers.STAMPED.map(new Sent("a", null));
    final var held = Mappers.STAMPED.map(new Sent("b", "APAC"));
    assertEquals(2, Stamped.BUILT.get() - before);
    assertEquals(new Stamped("a", "EMEA", "API"), defaulted);
    assertEquals(new Stamped("b", "APAC", "API"), held);
    assertNull(Mappers.STAMPED.map(null));
  }
}

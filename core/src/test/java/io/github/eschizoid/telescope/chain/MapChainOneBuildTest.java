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
 * class telescope-codegen writes for the chain builds it, and gives what each step of a word gives
 * however often it is called.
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

  record Leaf(String label, int count) {}

  record Third(Leaf leaf, String label) {}

  record Second(Third third, String label) {}

  record First(Second second, String label) {}

  record Root(First first, String note) {}

  record Steps(String one, String two, String four, String five, int count) {}

  static final class StepMappers {

    private StepMappers() {}

    static final Mapper<Root, Steps> STEPS = map(Root.class)
      .to(Steps.class)
      .set(Steps::one)
      .from(Root::note)
      .orElse("none")
      .set(Steps::two)
      .from(Root::first, First::label)
      .set(Steps::four)
      .from(Root::first, First::second, Second::third, Third::label)
      .set(Steps::five)
      .from(Root::first, First::second, Second::third, Third::leaf, Leaf::label)
      .set(Steps::count)
      .from(Root::first, First::second, Second::third, Third::leaf, Leaf::count)
      .orElse(-1);
  }

  @Test
  @DisplayName("a from of one to five steps gives what its last step gives, its orElse where a step gives null")
  void stepsGiveTheirValues() {
    final var full = new Root(new First(new Second(new Third(new Leaf("five", 5), "four"), "three"), "two"), "one");
    final var cut = new Root(new First(new Second(null, "three"), "two"), null);
    // Called often enough that the mapper calls its composed conversion as a constant.
    for (var i = 0; i < 1_000; i++) {
      assertEquals(new Steps("one", "two", "four", "five", 5), StepMappers.STEPS.map(full));
      assertEquals(new Steps("none", "two", null, null, -1), StepMappers.STEPS.map(cut));
    }
    assertEquals(new Steps("none", null, null, null, -1), StepMappers.STEPS.map(new Root(null, null)));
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

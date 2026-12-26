package io.github.eschizoid.telescope.chain;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.MappedAt;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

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

  /** A step that throws a checked exception it does not declare, as Lombok's or Kotlin's do. */
  static final class Disk {

    private Disk() {}

    static String read(final String name) {
      throw Disk.<RuntimeException>undeclared(new IOException("disk"));
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException undeclared(final Throwable e) throws T {
      throw (T) e;
    }
  }

  record Item(String name) {}

  record ItemShown(String name) {}

  /** A bean an item is shown as. */
  public static class ItemBean {

    private String name;

    public ItemBean() {}

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }
  }

  record Box(List<Item> items) {}

  record BoxShown(List<ItemShown> items) {}

  static final class DiskMappers {

    private DiskMappers() {}

    static final Mapper<Item, ItemShown> SHOWN = map(Item.class)
      .to(ItemShown.class)
      .set(ItemShown::name)
      .from(Item::name, Disk::read);

    static final Mapper<Item, ItemBean> BEAN = map(Item.class)
      .to(ItemBean.class)
      .set(ItemBean::getName)
      .from(Item::name, Disk::read);

    static final Mapper<Box, BoxShown> BOX = map(Box.class).to(BoxShown.class).each(BoxShown::items, SHOWN);
  }

  @Test
  @DisplayName(
    "a checked exception a word throws undeclared arrives as itself, noted with the word's place, on every shape"
  )
  void undeclaredFailureArrivesAsItself() {
    final List<Executable> calls = List.of(
      () -> DiskMappers.SHOWN.map(new Item("a")),
      () -> DiskMappers.BEAN.map(new Item("a")),
      () -> DiskMappers.BOX.map(new Box(List.of(new Item("a"))))
    );
    // Called often enough that each mapper calls its composed conversion as a constant too.
    for (var i = 0; i < 300; i++) {
      for (final var call : calls) {
        final var thrown = assertThrows(IOException.class, call);
        assertEquals("disk", thrown.getMessage());
        assertTrue(
          Arrays.stream(thrown.getSuppressed()).anyMatch(
            note -> note instanceof MappedAt && note.getMessage().contains("::name)")
          ),
          () -> Arrays.toString(thrown.getSuppressed())
        );
      }
    }
  }
}

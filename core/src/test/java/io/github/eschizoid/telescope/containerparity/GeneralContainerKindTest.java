package io.github.eschizoid.telescope.containerparity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.SynchronousQueue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A field declared as the general container interfaces rather than as a {@code List}, {@code Set}
 * or {@code Map}. Widening a collection field to {@code Collection} is an ordinary shape, and so is
 * keeping a {@code Deque} on one side of a pair; neither converted before.
 *
 * <p>The interfaces are what is answerable here, and the last row says why it stops there. A
 * concrete queue may be capacity-bounded, and one that cannot hold its source has to refuse while
 * the plan is built rather than on every conversion.
 */
class GeneralContainerKindTest {

  record Elem(String v) {}

  record Dto(String v) {}

  record CollectionSrc(Collection<Elem> items) {}

  record CollectionDst(Collection<Dto> items) {}

  record CollectionBoth(Collection<Elem> items) {}

  record CollectionBothDto(Collection<Dto> items) {}

  record SetSrc(Set<Elem> items) {}

  record SetDst(Set<Dto> items) {}

  record DequeSrc(Deque<Elem> items) {}

  record DequeDst(Deque<Dto> items) {}

  record QueueSrc(Queue<Elem> items) {}

  record QueueDst(Queue<Dto> items) {}

  record ListSrc(List<Elem> items) {}

  record SyncQueueDst(SynchronousQueue<Dto> items) {}

  @Test
  @DisplayName("a Collection-declared field converts, keeping its elements in order")
  void collectionConverts() {
    final Collection<Elem> items = new LinkedHashSet<>();
    items.add(new Elem("a"));
    items.add(new Elem("b"));

    final var out = Telescope.mapperForward(CollectionSrc.class, CollectionDst.class).map(new CollectionSrc(items));

    assertEquals(List.of(new Dto("a"), new Dto("b")), List.copyOf(out.items()));
  }

  @Test
  @DisplayName("a set widens into a Collection target, and is rebuilt as a set rather than a list")
  void setWidensIntoCollection() {
    // The Collection side has no shape of its own, so it takes the set's: what is built is a set,
    // which is why the round trip below holds. Rebuilding a list here would let a duplicate into a
    // field whose other side cannot hold one.
    final var items = new LinkedHashSet<Elem>();
    items.add(new Elem("a"));
    items.add(new Elem("b"));

    final var mapper = Telescope.mapperForward(SetSrc.class, CollectionDst.class);
    final var out = mapper.map(new SetSrc(items));

    assertEquals(List.of(new Dto("a"), new Dto("b")), List.copyOf(out.items()));
    assertInstanceOf(Set.class, out.items(), "a Collection settled against a set should be a set");
  }

  @Test
  @DisplayName("a list widens into a Collection target, and is rebuilt as a list")
  void listWidensIntoCollection() {
    final var out = Telescope.mapperForward(ListSrc.class, CollectionDst.class).map(
      new ListSrc(List.of(new Elem("a"), new Elem("a")))
    );

    assertEquals(List.of(new Dto("a"), new Dto("a")), List.copyOf(out.items()));
    assertInstanceOf(List.class, out.items(), "a Collection settled against a list keeps its duplicates");
  }

  @Test
  @DisplayName("a list and a set convert into each other's kind, the set dropping a duplicate")
  void listAndSetConvert() {
    // A List and a Set each name a shape, and each side is built as its own: the set keeps the
    // first of two equal elements, and the list takes the set's iteration order.
    final var mapper = Telescope.mapperForward(ListSrc.class, SetDst.class);
    final var forward = mapper.map(new ListSrc(List.of(new Elem("a"), new Elem("b"), new Elem("a"))));

    assertEquals(2, forward.items().size(), "the duplicate is dropped by the set that receives it");
  }

  @Test
  @DisplayName("a Deque-declared field converts, and is rebuilt as something a Deque can hold")
  void dequeConverts() {
    final var items = new ArrayDeque<Elem>();
    items.add(new Elem("a"));
    items.add(new Elem("b"));

    final var out = Telescope.mapperForward(DequeSrc.class, DequeDst.class).map(new DequeSrc(items));

    assertEquals(List.of(new Dto("a"), new Dto("b")), List.copyOf(out.items()));
    assertInstanceOf(ArrayDeque.class, out.items(), "an ArrayList would not satisfy the declaration");
  }

  @Test
  @DisplayName("a Queue-declared field converts too, by the same route as a Deque")
  void queueConverts() {
    // Its own row rather than an assumed consequence of the deque one: the allocator names the
    // two interfaces separately, so a change touching one and not the other would go unnoticed.
    final Queue<Elem> items = new ArrayDeque<>(List.of(new Elem("a"), new Elem("b")));

    final var out = Telescope.mapperForward(QueueSrc.class, QueueDst.class).map(new QueueSrc(items));

    assertEquals(List.of(new Dto("a"), new Dto("b")), List.copyOf(out.items()));
  }

  @Test
  @DisplayName("an empty source yields an empty container rather than nothing")
  void emptySourceConverts() {
    // Nothing about a deque rejecting a zero size: ArrayDeque reads a zero as one slot. What this
    // holds is that an empty source still produces a container to hand back.
    final var out = Telescope.mapperForward(DequeSrc.class, DequeDst.class).map(new DequeSrc(new ArrayDeque<>()));

    assertTrue(out.items().isEmpty());
  }

  @Test
  @DisplayName("a concrete queue that cannot hold its source is still refused while the plan is built")
  void capacityBoundedQueueIsStillRefusedAtPlanTime() {
    // The reason the general kinds are matched by name rather than by subtype. A SynchronousQueue
    // holds nothing at all, so accepting it here would move a refusal from plan time to every
    // conversion -- and the registry the starters build at startup would stop catching it.
    final var items = List.of(new Elem("a"));

    final var thrown = assertThrows(IllegalStateException.class, () ->
      Telescope.mapperForward(ListSrc.class, SyncQueueDst.class).map(new ListSrc(items))
    );

    assertTrue(
      thrown.getMessage().contains("shapes"),
      () -> "and it is the shape mismatch that says so: " + thrown.getMessage()
    );
  }

  @Test
  @DisplayName("a collection converts into a Collection target as a list, in order, which is not equal to a set")
  void collectionToCollectionSettlesOnAList() {
    // With neither side naming a shape there is nothing to settle against, so a list is what a
    // Collection guarantees on its own, and a set handed in comes out as a list, which is not equal
    // to it: equality on a Collection-declared property is not defined.
    final Collection<Elem> asSet = new LinkedHashSet<>(List.of(new Elem("a"), new Elem("b")));
    final var items = Telescope.mapperForward(CollectionBoth.class, CollectionBothDto.class)
      .map(new CollectionBoth(asSet))
      .items();
    assertInstanceOf(List.class, items, "neither side named a shape, so a list is what is built");
    assertEquals(List.of(new Dto("a"), new Dto("b")), List.copyOf(items), "the elements survive, in order");
    assertNotEquals(new LinkedHashSet<>(items), items, "but a set and a list are not equal");
  }
}

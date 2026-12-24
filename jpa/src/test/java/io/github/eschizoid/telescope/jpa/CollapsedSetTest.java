package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.jpa.fixtures.Basket;
import io.github.eschizoid.telescope.jpa.fixtures.BasketEdit;
import io.github.eschizoid.telescope.jpa.fixtures.BasketMappers;
import io.github.eschizoid.telescope.jpa.fixtures.BasketPatch;
import io.github.eschizoid.telescope.jpa.fixtures.Shelf;
import io.github.eschizoid.telescope.jpa.fixtures.ShelfEdit;
import io.github.eschizoid.telescope.jpa.fixtures.ShelfForm;
import io.github.eschizoid.telescope.jpa.fixtures.ShelfMappers;
import io.github.eschizoid.telescope.jpa.fixtures.ShelfTagEdit;
import io.github.eschizoid.telescope.jpa.fixtures.ShelfTagForm;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import io.github.eschizoid.telescope.jpa.fixtures.Tag;
import io.github.eschizoid.telescope.jpa.fixtures.TagEdit;
import io.github.eschizoid.telescope.jpa.fixtures.TagPatch;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Two elements an edit sends with the identifiers of two held elements of a set, which convert into
 * equal values, would leave the set holding one of them, and orphan removal would delete the
 * other's row. An edit mapper refuses them by name before anything is written, on the generated
 * path and the runtime path, whether the set is filled through an adder or through its setter.
 */
class CollapsedSetTest {

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("collapsed-set");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  /** Two tags carrying the identifiers of {@code held}'s, both labelled {@code same}. */
  private static Map<Long, String> sameLabels(final Set<Tag> held) {
    return held.stream().collect(Collectors.toMap(Tag::getId, tag -> "same"));
  }

  private static <T> Set<T> sent(final Map<Long, String> labels, final BiFunction<Long, String, T> tag) {
    final var sent = new LinkedHashSet<T>();
    labels.forEach((id, label) -> sent.add(tag.apply(id, label)));
    return sent;
  }

  private static Set<String> labels(final Set<Tag> tags) {
    return tags.stream().map(Tag::getLabel).collect(Collectors.toCollection(TreeSet::new));
  }

  private static String entities() {
    final var statistics = shop.statistics();
    return (
      statistics.getEntityInsertCount() +
      " INSERT, " +
      statistics.getEntityUpdateCount() +
      " UPDATE, " +
      statistics.getEntityDeleteCount() +
      " DELETE"
    );
  }

  private static void assertRefusedBeforeAnyWrite(final String path, final Runnable write, final Set<Tag> tags) {
    final var refused = assertThrows(IllegalArgumentException.class, write::run, path);
    assertTrue(refused.getMessage().contains("'tags'"), refused::getMessage);
    assertTrue(refused.getMessage().contains("two of its elements would be equal"), refused::getMessage);
    assertEquals(Set.of("green", "red"), labels(tags), () -> path + ": the held tags were written");
  }

  @Test
  @DisplayName("through an adder, two tags that convert equal are refused before anything is written")
  void throughAnAdder() {
    final Map<String, BiConsumer<Basket, Map<Long, String>>> paths = Map.of(
      "generated patchInto",
      (basket, labels) ->
        BasketMappers.PATCH.patchInto(basket, new BasketPatch(null, null, null, sent(labels, TagPatch::new))),
      "runtime patchInto",
      (basket, labels) ->
        BasketMappers.EDIT_PATCH.patchInto(basket, new BasketEdit(null, null, null, sent(labels, TagEdit::new)))
    );
    for (final var path : paths.entrySet()) {
      final var id = shop.seed();
      shop.withBasket(id, basket -> {
        final var labels = sameLabels(basket.getTags());
        assertRefusedBeforeAnyWrite(path.getKey(), () -> path.getValue().accept(basket, labels), basket.getTags());
        return null;
      });
      assertEquals("0 INSERT, 0 UPDATE, 0 DELETE", entities(), path.getKey());
      final var stored = shop.inSession(session -> labels(session.find(Basket.class, id).getTags()));
      assertEquals(Set.of("green", "red"), stored, path.getKey());
    }
  }

  @Test
  @DisplayName("through a setter, two tags that convert equal are refused before anything is written")
  void throughASetter() {
    final Map<String, BiConsumer<Shelf, Map<Long, String>>> paths = Map.of(
      "generated into",
      (shelf, labels) -> ShelfMappers.FORM.into(shelf, new ShelfForm(shelf.getId(), sent(labels, ShelfTagForm::new))),
      "generated patchInto",
      (shelf, labels) -> ShelfMappers.FORM.patchInto(shelf, new ShelfForm(null, sent(labels, ShelfTagForm::new))),
      "runtime into",
      (shelf, labels) -> ShelfMappers.EDIT.into(shelf, new ShelfEdit(shelf.getId(), sent(labels, ShelfTagEdit::new))),
      "runtime patchInto",
      (shelf, labels) -> ShelfMappers.EDIT.patchInto(shelf, new ShelfEdit(null, sent(labels, ShelfTagEdit::new)))
    );
    for (final var path : paths.entrySet()) {
      final var id = shop.inSession(session -> {
        final var shelf = new Shelf();
        shelf.getTags().add(new Tag("red"));
        shelf.getTags().add(new Tag("green"));
        session.persist(shelf);
        return shelf.getId();
      });
      shop.withEntity(
        Shelf.class,
        id,
        shelf -> shelf.getTags().size(),
        shelf -> {
          final var labels = sameLabels(shelf.getTags());
          assertRefusedBeforeAnyWrite(path.getKey(), () -> path.getValue().accept(shelf, labels), shelf.getTags());
          return null;
        }
      );
      assertEquals("0 INSERT, 0 UPDATE, 0 DELETE", entities(), path.getKey());
      final var stored = shop.inSession(session -> labels(session.find(Shelf.class, id).getTags()));
      assertEquals(Set.of("green", "red"), stored, path.getKey());
    }
  }
}

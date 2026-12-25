package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An updater writing a collection its owner holds through a remover, on both paths: a held element
 * a {@code replace} takes out goes through the owner's remover before anything new is added, so a
 * remover that takes out every element equal to the one it is handed leaves a new element equal to
 * it in place.
 */
class ApplyRemoverTest {

  private static ApplyColumns shelf;

  @BeforeAll
  static void compile() {
    shelf = new ApplyColumns(
      ProcessorHarness.source(
        "rm.Tag",
        """
        package rm;

        public class Tag {
          private Long id;
          private String label;
          public Long getId() { return id; }
          public void setId(Long id) { this.id = id; }
          public String getLabel() { return label; }
          public void setLabel(String label) { this.label = label; }
          @Override public boolean equals(Object other) { return other instanceof Tag t && label.equals(t.label); }
          @Override public int hashCode() { return label.hashCode(); }
        }
        """
      ),
      ProcessorHarness.source(
        "rm.Shelf",
        """
        package rm;

        import java.util.ArrayList;
        import java.util.List;

        public class Shelf {
          private final List<Tag> tags = new ArrayList<>();
          private final List<String> removed = new ArrayList<>();
          public List<Tag> getTags() { return tags; }
          public void setTags(List<Tag> given) { tags.clear(); tags.addAll(given); }
          public void removeTag(Tag tag) { tags.removeIf(tag::equals); removed.add(tag.getLabel()); }
          public List<String> removed() { return removed; }
        }
        """
      ),
      ProcessorHarness.source("rm.TagEdit", "package rm;\npublic record TagEdit(Long id, String label) {}\n"),
      ProcessorHarness.source(
        "rm.ShelfEdit",
        "package rm;\npublic record ShelfEdit(java.util.List<TagEdit> tags) {}\n"
      ),
      ProcessorHarness.source(
        "rm.ShelfMappers",
        """
        package rm;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;

        public interface ShelfMappers {
          Updater<TagEdit, Tag> TAG = apply(TagEdit.class).to(Tag.class).matching(Tag::getId);
          Updater<ShelfEdit, Shelf> SHELF = apply(ShelfEdit.class).to(Shelf.class).each(Shelf::getTags, TAG);
        }
        """
      ),
      ProcessorHarness.source(
        "rm.Scenarios",
        """
        package rm;

        import java.util.List;
        import java.util.stream.Collectors;

        public final class Scenarios {
          private Scenarios() {}

          private static Tag tag(long id, String label) {
            final var tag = new Tag();
            tag.setId(id);
            tag.setLabel(label);
            return tag;
          }

          private static String show(Shelf shelf) {
            return shelf.getTags().stream().map(t -> t.getId() + ":" + t.getLabel()).collect(Collectors.joining(", "))
              + " removed " + shelf.removed();
          }

          public static String replaceTakesOneOut() {
            final var shelf = new Shelf();
            shelf.getTags().add(tag(1, "a"));
            shelf.getTags().add(tag(2, "b"));
            ShelfMappers.SHELF.replace(shelf, new ShelfEdit(List.of(new TagEdit(2L, "b"))));
            return show(shelf);
          }

          public static String replacePutsAnEqualBack() {
            final var shelf = new Shelf();
            shelf.getTags().add(tag(1, "a"));
            ShelfMappers.SHELF.replace(shelf, new ShelfEdit(List.of(new TagEdit(null, "a"))));
            return show(shelf);
          }
        }
        """
      )
    );
  }

  private static String both(final String scenario) {
    final var runtime = ApplyColumns.run(shelf.runtime, "rm.Scenarios", scenario);
    final var generated = ApplyColumns.run(shelf.generated, "rm.Scenarios", scenario);
    assertEquals(runtime, generated, scenario + ": the runtime path and the generated code agree");
    return runtime;
  }

  @Test
  @DisplayName("a held element a replace takes out goes through the owner's remover")
  void anElementTakenOutGoesThroughTheRemover() {
    assertEquals("2:b removed [a]", both("replaceTakesOneOut"));
  }

  @Test
  @DisplayName(
    "a held element taken out goes through the remover before an equal new one is added, which therefore stays"
  )
  void theRemoverRunsBeforeAnEqualElementIsAdded() {
    // The remover takes out every element equal to the one it is handed, so had the new tag been
    // added first, it would go too.
    assertEquals("null:a removed [a]", both("replacePutsAnEqualBack"));
  }
}

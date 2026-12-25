package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A nullable object into an {@code Optional} of another class, by name: the object converted by the
 * pair of the two classes and wrapped, and a null into an empty {@code Optional}, as the laws say
 * of a nullable value. The laws' machine and the column hold it for values, not for an object a
 * pair converts. Compiled with the processor and without it, both paths owe the same answer.
 */
class ChainNullableOptionalTest {

  @Test
  @DisplayName("a nullable record maps into an Optional of another record, a null into an empty one, on both paths")
  void aNullableRecordIntoAnOptional() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Author",
        "public record Author(String name) {}",
        "$.AuthorView",
        "public record AuthorView(String name) {}",
        "$.Note",
        "public record Note(String text, Author author) {}",
        "$.NoteView",
        "public record NoteView(String text, java.util.Optional<AuthorView> author) {}",
      },
      holder("M", "  Mapper<Note, NoteView> R = map(Note.class).to(NoteView.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".cno", files, (classes, column) -> {
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
      final var note = classes.get(column + ".Note").getConstructors()[0];
      final var author = classes.get(column + ".Author").getConstructors()[0].newInstance("ann");
      return chain.map(note.newInstance("hi", author)) + " " + chain.map(note.newInstance("hi", null));
    });
    final var owed =
      "NoteView[text=hi, author=Optional[AuthorView[name=ann]]] NoteView[text=hi, author=Optional.empty]";
    assertEquals(List.of(owed, owed), answers);
  }
}

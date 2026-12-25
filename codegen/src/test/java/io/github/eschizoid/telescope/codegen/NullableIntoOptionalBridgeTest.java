package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.annotation.processing.Processor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A nullable property mapped into an {@code Optional} of another class converts alike on the
 * generated path and the runtime path: the value converted by the pair of the two classes and
 * wrapped, and null into an empty {@code Optional}.
 */
class NullableIntoOptionalBridgeTest {

  private static ProcessorHarness.Compilation compile(final boolean bridged) {
    final var field =
      (bridged ? "  @io.github.eschizoid.telescope.annotations.Bridge\n" : "") +
      "  public static final io.github.eschizoid.telescope.conversion.Mapper<Note, NoteView> M =" +
      " io.github.eschizoid.telescope.Telescope.mapperForward(Note.class, NoteView.class);\n";
    return ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      ProcessorHarness.source("no.Author", "package no; public record Author(String name) {}"),
      ProcessorHarness.source("no.AuthorView", "package no; public record AuthorView(String name) {}"),
      ProcessorHarness.source("no.Note", "package no; public record Note(String text, Author author) {}"),
      ProcessorHarness.source(
        "no.NoteView",
        "package no; public record NoteView(String text, java.util.Optional<AuthorView> author) {}"
      ),
      ProcessorHarness.source("no.Mappers", "package no;\npublic final class Mappers {\n" + field + "}\n")
    );
  }

  private static URLClassLoader load(final ProcessorHarness.Compilation c) throws IOException {
    final var dir = Files.createTempDirectory("nullable-into-optional");
    for (final var e : c.classes().entrySet())
      write(dir.resolve(e.getKey().replace('.', '/') + ".class"), e.getValue());
    for (final var e : c.resources().entrySet()) write(dir.resolve(e.getKey()), e.getValue().getBytes());
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, NullableIntoOptionalBridgeTest.class.getClassLoader());
  }

  private static void write(final Path file, final byte[] bytes) throws IOException {
    Files.createDirectories(file.getParent());
    Files.write(file, bytes);
  }

  /**
   * What the mapper of a compilation, bridged or not, gives a note with an author and one without.
   */
  @SuppressWarnings("unchecked")
  private static String converted(final boolean bridged) throws Exception {
    final var c = compile(bridged);
    assertTrue(c.success(), c::errorMessages);
    try (final var loader = load(c)) {
      final var mapper = (Mapper<Object, Object>) loader.loadClass("no.Mappers").getField("M").get(null);
      final var runs = mapper.explain().declared().map(OpticNode.Declared::runs).orElse(OpticNode.Runs.RUNTIME);
      assertEquals(bridged ? OpticNode.Runs.GENERATED : OpticNode.Runs.RUNTIME, runs);
      final var note = loader.loadClass("no.Note").getConstructors()[0];
      final var author = loader.loadClass("no.Author").getConstructors()[0].newInstance("ann");
      return mapper.map(note.newInstance("hi", author)) + " " + mapper.map(note.newInstance("hi", null));
    }
  }

  @Test
  @DisplayName("a nullable record maps into an Optional of another record alike on both paths")
  void bothPathsAgree() throws Exception {
    final var owed =
      "NoteView[text=hi, author=Optional[AuthorView[name=ann]]] NoteView[text=hi, author=Optional.empty]";
    assertEquals(owed, converted(true), "generated");
    assertEquals(owed, converted(false), "runtime");
  }
}

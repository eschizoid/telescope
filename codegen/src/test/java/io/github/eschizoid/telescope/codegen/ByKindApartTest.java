package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code from(FIRST, SECOND, ...)} across compilations, on both paths: a mapper of a case compiled
 * in a library, and a case the source gained after the chain was compiled.
 */
class ByKindApartTest {

  private static final String HEAD = """
    package all;

    import static io.github.eschizoid.telescope.Telescope.map;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;

    import io.github.eschizoid.telescope.conversion.Mapper;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("all." + name, HEAD + text);
  }

  /** {@code compilation}'s classes and resources written to a directory, for a class path. */
  private static Path written(final ProcessorHarness.Compilation compilation) throws IOException {
    final var dir = Files.createTempDirectory("by-kind");
    for (final var e : compilation.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compilation.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      Files.writeString(file, e.getValue());
    }
    return dir;
  }

  /** The classes and resources of {@code first}, then of {@code second} over them, run together. */
  private static ClassLoader together(
    final ProcessorHarness.Compilation first,
    final ProcessorHarness.Compilation second
  ) {
    final var classes = new LinkedHashMap<String, byte[]>(first.classes());
    classes.putAll(second.classes());
    final var resources = new LinkedHashMap<String, String>(first.resources());
    second.resources().forEach((name, text) -> resources.merge(name, text, (a, b) -> a + b));
    return ApplyColumns.loader(new ProcessorHarness.Compilation(true, List.of(), Map.of(), resources, classes));
  }

  private static List<String> classPath(final Path dir) {
    return List.of("-classpath", dir + File.pathSeparator + System.getProperty("java.class.path"));
  }

  private static final String MODEL = """
    sealed interface Ev permits Opened, Moved { String id(); }
    record Opened(String id, String by) implements Ev {}
    sealed interface Moved extends Ev permits Shelved, Sold { String shelf(); }
    record Shelved(String id, String shelf) implements Moved {}
    record Sold(String id, String shelf) implements Moved {}
    record OpenedBody(String by) {}
    record MovedBody(String shelf) {}
    record Note(String id, Object body) {}
    """;

  @Test
  @DisplayName(
    "a library's mapper of a sealed type below the source is taken with a note, and its cases count as read, on both paths"
  )
  void aLibraryMapperOfASealedTypeBelow() throws IOException {
    final var answers = new ArrayList<String>();
    for (final var processor : List.of(true, false)) {
      final var library = ProcessorHarness.compileFully(
        List.of(),
        List.of(),
        source("Model", MODEL),
        source(
          "Lib",
          "public interface Lib {\n  Mapper<Moved, MovedBody> MOVED = map(Moved.class).to(MovedBody.class)" +
            ".set(MovedBody::shelf).from(Moved::shelf);\n}\n"
        )
      );
      assertTrue(library.success(), library::errorMessages);
      final var application = ProcessorHarness.compileFully(
        processor ? List.of(new MapperProcessor()) : List.of(),
        classPath(written(library)),
        source(
          "Job",
          """
          public interface Job {
            Mapper<Opened, OpenedBody> OPENED = map(Opened.class).to(OpenedBody.class);
            Mapper<Ev, Note> NOTE = mapStrict(Ev.class).to(Note.class)
              .set(Note::id).from(Ev::id)
              .set(Note::body).from(OPENED, Lib.MOVED);

            static String run() {
              return NOTE.map(new Sold("s", "B-2")) + " " + NOTE.map(new Opened("o", "Bo"));
            }
          }
          """
        )
      );
      assertTrue(application.success(), application::errorMessages);
      answers.add(ApplyColumns.run(together(library, application), "all.Job", "run"));
    }
    final var made = "Note[id=s, body=MovedBody[shelf=B-2]] Note[id=o, body=OpenedBody[by=Bo]]";
    assertEquals(List.of(made, made), answers);
  }

  @Test
  @DisplayName(
    "a case the source gains after the chain was compiled is refused on both paths in one first line, naming the case and the mappers"
  )
  void aCaseGainedAfterTheChainWasCompiled() throws IOException {
    final var before = """
      sealed interface Ev permits A, B {}
      record A(String a) implements Ev {}
      record B(String b) implements Ev {}
      record Out(Object v) {}
      """;
    final var answers = new ArrayList<String>();
    for (final var processor : List.of(true, false)) {
      final var first = ProcessorHarness.compileFully(
        processor ? List.of(new MapperProcessor()) : List.of(),
        List.of(),
        source("Model", before),
        source(
          "Job",
          """
          public interface Job {
            Mapper<A, A> AM = map(A.class).to(A.class);
            Mapper<B, B> BM = map(B.class).to(B.class);
            Mapper<Ev, Out> OUT = map(Ev.class).to(Out.class).set(Out::v).from(AM, BM);
          }
          """
        )
      );
      assertTrue(first.success(), first::errorMessages);
      final var gained = ProcessorHarness.compileFully(
        List.of(),
        classPath(written(first)),
        source("Model", before.replace("permits A, B", "permits A, B, C") + "record C(String c) implements Ev {}\n"),
        source(
          "Trial",
          """
          public final class Trial {
            public static String run() {
              try {
                return String.valueOf(Job.OUT.map(new C("c")));
              } catch (RuntimeException e) {
                return e.getClass().getSimpleName() + ": " + e.getMessage();
              }
            }
          }
          """
        )
      );
      assertTrue(gained.success(), gained::errorMessages);
      answers.add(ApplyColumns.run(together(first, gained), "all.Trial", "run"));
    }
    // The generated switch meets the case; the runtime path checks the source it runs with when the
    // mapper is built, and so offers the line to write. The first line is the same.
    final var head = "IllegalStateException: Job.OUT cannot fill v for a C: none of AM and BM takes one\n\n";
    assertEquals(
      List.of(
        head + "    Compile Job again; the build names the line to write",
        head +
          "    Ev  A, B, C\n" +
          "    C   no mapper takes it\n" +
          "\n" +
          "    Write  .set(Out::v).from(AM, BM, C)\n" +
          "    with   Mapper<C, …> C = map(C.class).to(….class);  … a class that is an Object"
      ),
      answers
    );
  }
}

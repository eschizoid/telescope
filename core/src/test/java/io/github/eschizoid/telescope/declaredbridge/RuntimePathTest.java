package io.github.eschizoid.telescope.declaredbridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.codegen.BridgeProcessor;
import io.github.eschizoid.telescope.codegen.ProcessorHarness;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Which path a mapper field runs on when no bridge generated from its rows is found, and what is
 * said of it. A {@code @Bridge} field is warned on once per class and pair, naming why: the
 * processor did not compile the class, it did and {@code ServiceLoader} finds no provider, the
 * bridge was generated from other rows, or the class was compiled without the javac tree API. A
 * field without {@code @Bridge}, a mapper a method builds and a field filled through a helper are
 * not. With {@code telescope.require-generated} set, every mapper field on the runtime path whose
 * own initializer calls the factory fails its class's initialisation, and the others still do not.
 * Inside a native image the fields are not read, and what the processor recorded is: a field is
 * warned on and refused only when the record names its pair and no provider is found.
 */
class RuntimePathTest {

  private static final boolean IN_IMAGE = System.getProperty("org.graalvm.nativeimage.imagecode") != null;

  private static final String HEADER = """
    package rp;

    import static io.github.eschizoid.telescope.mapping.MergeStep.auto;

    import io.github.eschizoid.telescope.Sources;
    import io.github.eschizoid.telescope.Telescope;
    import io.github.eschizoid.telescope.annotations.Bridge;
    import io.github.eschizoid.telescope.conversion.EditMapper;
    import io.github.eschizoid.telescope.conversion.ForwardMapper;
    import io.github.eschizoid.telescope.conversion.TwoWayMapper;

    """;

  private static final String MAPPERS = """
    public final class Mappers {
      private Mappers() {}
      @Bridge
      public static final ForwardMapper<Item, ItemDto> DTO = Telescope.mapperForward(Item.class, ItemDto.class);
      @Bridge
      public static final TwoWayMapper<Note, NoteDto> NOTE = Telescope.mapper(Note.class, NoteDto.class);
      @Bridge
      public static final EditMapper<ItemDto, Entry> EDITS = Telescope.edits(ItemDto.class, Entry.class);
      @Bridge
      public static final TwoWayMapper<Sources, Summary> SUMMARY = Telescope.merge(
        Summary.class, auto(Item.class), auto(Note.class));
      public static final ForwardMapper<Tag, TagDto> PLAIN = Telescope.mapperForward(Tag.class, TagDto.class);
    }
    """;

  private static final List<JavaFileObject> MODEL = List.of(
    ProcessorHarness.source("rp.Item", "package rp; public record Item(String name) {}"),
    ProcessorHarness.source("rp.ItemDto", "package rp; public record ItemDto(String name) {}"),
    ProcessorHarness.source("rp.Note", "package rp; public record Note(String text) {}"),
    ProcessorHarness.source("rp.NoteDto", "package rp; public record NoteDto(String text) {}"),
    ProcessorHarness.source("rp.Tag", "package rp; public record Tag(String value) {}"),
    ProcessorHarness.source("rp.TagDto", "package rp; public record TagDto(String value) {}"),
    ProcessorHarness.source("rp.Summary", "package rp; public record Summary(String name, String text) {}"),
    ProcessorHarness.source(
      "rp.Entry",
      """
      package rp;
      public class Entry {
        private String name;
        public String getName() { return name; }
        public void setName(final String v) { name = v; }
      }
      """
    ),
    ProcessorHarness.source("rp.Mappers", HEADER + MAPPERS),
    ProcessorHarness.source(
      "rp.Helper",
      HEADER +
        """
        public final class Helper {
          private Helper() {}
          public static final ForwardMapper<Tag, TagDto> HM = make();
          private static ForwardMapper<Tag, TagDto> make() {
            return Telescope.mapperForward(Tag.class, TagDto.class);
          }
        }
        """
    ),
    ProcessorHarness.source(
      "rp.Method",
      HEADER +
        """
        import java.util.function.Function;

        public final class Method {
          private Method() {}
          public static final Function<Tag, TagDto> FN = Telescope.mapperForward(Tag.class, TagDto.class)::forward;
        }
        """
    ),
    ProcessorHarness.source(
      "rp.Plain",
      HEADER +
        """
        public final class Plain {
          private Plain() {}
          public static final ForwardMapper<Tag, TagDto> PLAIN = Telescope.mapperForward(Tag.class, TagDto.class);
        }
        """
    ),
    ProcessorHarness.source(
      "rp.Built",
      HEADER +
        """
        public final class Built {
          private Built() {}
          public static ForwardMapper<Tag, TagDto> built() {
            return Telescope.mapperForward(Tag.class, TagDto.class);
          }
        }
        """
    )
  );

  private static final List<JavaFileObject> TWICE = List.of(
    ProcessorHarness.source("rp.Item", "package rp; public record Item(String name) {}"),
    ProcessorHarness.source("rp.ItemDto", "package rp; public record ItemDto(String name) {}"),
    ProcessorHarness.source(
      "rp.Twice",
      HEADER +
        """
        public final class Twice {
          private Twice() {}
          @Bridge
          public static final ForwardMapper<Item, ItemDto> FIRST = Telescope.mapperForward(Item.class, ItemDto.class);
          @Bridge
          public static final ForwardMapper<Item, ItemDto> SECOND = Telescope.mapperForward(Item.class, ItemDto.class);
        }
        """
    )
  );

  private static final String NOT_COMPILED =
    "The @Bridge field rp.Mappers.DTO (Item → ItemDto) runs on the runtime path: telescope-codegen did not compile" +
    " rp.Mappers, so no bridge was generated from its rows. Put telescope-codegen on the annotation processor" +
    " path of the module that compiles it.";

  // A forward mapper with no rows still finds the bridge beside its source by name, so the first
  // field that needs the provider is NOTE.
  private static final String NOT_REGISTERED =
    "The @Bridge field rp.Mappers.NOTE (Note → NoteDto) runs on the runtime path: telescope-codegen generated" +
    " rp.NoteToNoteDtoBridge from its rows, but ServiceLoader finds no provider for it. Keep" +
    " META-INF/services/io.github.eschizoid.telescope.conversion.BridgeProvider in the jar and in the native" +
    " image, and in a named module declare rp.NoteToNoteDtoBridgeProvider in its provides directive.";

  @Test
  @DisplayName("without the processor each @Bridge field is warned on once, and no other mapper is")
  void eachBridgeFieldIsWarnedOnOnce() throws Exception {
    final var dir = compiled(MODEL, false);
    final var warnings = warned(() -> {
      try (final var loader = loaderOf(dir)) {
        initialise(loader, "rp.Mappers");
        loader.loadClass("rp.Built").getMethod("built").invoke(null);
        initialise(loader, "rp.Plain");
        return field(loader, "rp.Mappers", "DTO");
      }
    });
    if (IN_IMAGE) {
      assertEquals(List.of(), warnings.messages(), "an image reads no field and the processor recorded none");
      return;
    }
    assertEquals(
      List.of(
        NOT_COMPILED,
        NOT_COMPILED.replace("DTO (Item → ItemDto)", "NOTE (Note → NoteDto)"),
        NOT_COMPILED.replace("DTO (Item → ItemDto)", "EDITS (ItemDto → Entry)"),
        NOT_COMPILED.replace("DTO (Item → ItemDto)", "SUMMARY (Sources → Summary)")
      ),
      warnings.messages()
    );
    final var declared = ((ForwardMapper<?, ?>) warnings.value()).explain().declared().orElseThrow();
    assertEquals(OpticNode.Runs.RUNTIME, declared.runs());
    assertEquals(
      "telescope-codegen did not compile rp.Mappers, so no bridge was generated from its rows",
      declared.why()
    );
  }

  @Test
  @DisplayName("two @Bridge fields of one pair in one class are named in one warning")
  void twoFieldsOfOnePairAreNamedTogether() throws Exception {
    final var dir = compiled(TWICE, false);
    final var warnings = warned(() -> {
      try (final var loader = loaderOf(dir)) {
        initialise(loader, "rp.Twice");
        return null;
      }
    });
    if (IN_IMAGE) {
      assertEquals(List.of(), warnings.messages());
      return;
    }
    assertEquals(
      List.of(
        "The @Bridge fields rp.Twice.FIRST and rp.Twice.SECOND (Item → ItemDto) run on the runtime path:" +
          " telescope-codegen did not compile rp.Twice, so no bridge was generated from their rows. Put" +
          " telescope-codegen on the annotation processor path of the module that compiles it."
      ),
      warnings.messages()
    );
  }

  @Test
  @DisplayName("a bridge the processor generated with no provider registered is warned on as such, in an image too")
  void aMissingRegistrationIsWarnedOn() throws Exception {
    final var dir = compiled(MODEL, true);
    Files.delete(dir.resolve("META-INF/services/" + BridgeProvider.class.getName()));
    final var warnings = warned(() -> {
      try (final var loader = loaderOf(dir)) {
        initialise(loader, "rp.Mappers");
        return null;
      }
    });
    assertEquals(
      List.of(
        NOT_REGISTERED,
        NOT_REGISTERED.replace("NOTE (Note → NoteDto)", "EDITS (ItemDto → Entry)").replace(
          "NoteToNoteDto",
          "ItemDtoToEntry"
        ),
        NOT_REGISTERED.replace("NOTE (Note → NoteDto)", "SUMMARY (Sources → Summary)").replace(
          "NoteToNoteDto",
          "SourcesToSummary"
        )
      ),
      warnings.messages()
    );
  }

  @Test
  @DisplayName("with the processor's bridges registered nothing is warned on")
  void generatedFieldsAreNotWarnedOn() throws Exception {
    final var dir = compiled(MODEL, true);
    final var warnings = warned(() -> {
      try (final var loader = loaderOf(dir)) {
        initialise(loader, "rp.Mappers");
        return field(loader, "rp.Mappers", "DTO");
      }
    });
    assertEquals(List.of(), warnings.messages());
    assertEquals(
      OpticNode.Runs.GENERATED,
      ((ForwardMapper<?, ?>) warnings.value()).explain().declared().orElseThrow().runs()
    );
  }

  @Test
  @DisplayName("required, a @Bridge field the processor did not compile fails its class, and an image has no record")
  void requiredRefusesAnUncompiledBridgeField() throws Exception {
    final var dir = compiled(MODEL, false);
    if (IN_IMAGE) {
      notRefused(dir, "rp.Mappers");
      return;
    }
    assertEquals(
      "telescope.require-generated is set, and the @Bridge field rp.Mappers.DTO (Item → ItemDto) would run on" +
        " the runtime path: telescope-codegen did not compile rp.Mappers, so no bridge was generated from its" +
        " rows. Put telescope-codegen on the annotation processor path of the module that compiles it.",
      required(dir, "rp.Mappers")
    );
  }

  @Test
  @DisplayName("required, a bridge with no provider registered fails its class naming the provider")
  void requiredRefusesAMissingRegistration() throws Exception {
    final var dir = compiled(MODEL, true);
    Files.delete(dir.resolve("META-INF/services/" + BridgeProvider.class.getName()));
    assertEquals(
      "telescope.require-generated is set, and the @Bridge field rp.Mappers.NOTE (Note → NoteDto) would run on the" +
        " runtime path: telescope-codegen generated rp.NoteToNoteDtoBridge from its rows, but ServiceLoader finds" +
        " no provider for it. Keep META-INF/services/io.github.eschizoid.telescope.conversion.BridgeProvider in" +
        " the jar and in the native image, and in a named module declare rp.NoteToNoteDtoBridgeProvider in its" +
        " provides directive.",
      required(dir, "rp.Mappers")
    );
  }

  @Test
  @DisplayName("required, a mapper field without @Bridge fails its class saying to add it, on the JVM")
  void requiredRefusesAFieldWithoutBridge() throws Exception {
    final var dir = compiled(MODEL, true);
    if (IN_IMAGE) {
      notRefused(dir, "rp.Plain");
      return;
    }
    assertEquals(
      "telescope.require-generated is set, and the mapper field rp.Plain.PLAIN (Tag → TagDto) would run on the" +
        " runtime path: the field has no @Bridge, so no bridge is generated from its rows. Add @Bridge to the" +
        " field, with telescope-codegen on the annotation processor path of the module that compiles it.",
      required(dir, "rp.Plain")
    );
  }

  @Test
  @DisplayName("required, a field filled through a helper, or holding a method of a mapper, is not seen")
  void requiredLeavesAFieldItCannotSee() throws Exception {
    final var dir = compiled(MODEL, false);
    notRefused(dir, "rp.Helper");
    notRefused(dir, "rp.Method");
  }

  @Test
  @DisplayName("a bridge generated from other rows is warned on naming the field, on both substrates")
  void aStaleBridgeIsWarnedOnNamingTheField() throws Exception {
    final var dir = compiled(MODEL, true);
    final var changed = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      ProcessorHarness.source(
        "rp.Mappers",
        HEADER.replace(
            "import io.github.eschizoid.telescope.annotations.Bridge;",
            "import io.github.eschizoid.telescope.annotations.Bridge;\nimport io.github.eschizoid.telescope.mapping.Mapping;"
          ) +
          MAPPERS.replace(
            "Telescope.mapper(Note.class, NoteDto.class)",
            "Telescope.mapper(Note.class, NoteDto.class, Mapping.to(Note::text, NoteDto::text))"
          )
      ),
      ProcessorHarness.source("rp.Item", "package rp; public record Item(String name) {}"),
      ProcessorHarness.source("rp.ItemDto", "package rp; public record ItemDto(String name) {}"),
      ProcessorHarness.source("rp.Note", "package rp; public record Note(String text) {}"),
      ProcessorHarness.source("rp.NoteDto", "package rp; public record NoteDto(String text) {}"),
      ProcessorHarness.source("rp.Tag", "package rp; public record Tag(String value) {}"),
      ProcessorHarness.source("rp.TagDto", "package rp; public record TagDto(String value) {}"),
      ProcessorHarness.source("rp.Summary", "package rp; public record Summary(String name, String text) {}"),
      ProcessorHarness.source(
        "rp.Entry",
        "package rp; public class Entry { private String name; public String getName() { return name; }" +
          " public void setName(final String v) { name = v; } }"
      )
    );
    assertTrue(changed.success(), changed::errorMessages);
    Files.write(dir.resolve("rp/Mappers.class"), changed.classes().get("rp.Mappers"));
    final var warnings = warned(() -> {
      try (final var loader = loaderOf(dir)) {
        initialise(loader, "rp.Mappers");
        return null;
      }
    });
    assertEquals(
      List.of(
        "The @Bridge field rp.Mappers.NOTE (Note → NoteDto) runs on the runtime path: the bridge on the class path" +
          " was generated from the rows [], but the mapper is built from [SameTypedTo]; re-run the annotation" +
          " processor on rp.Mappers."
      ),
      warnings.messages()
    );
  }

  @Test
  @DisplayName("a class compiled without the javac tree API is warned on, naming the field on the JVM")
  void aClassCompiledWithoutTheTreeApiIsWarnedOn() throws Exception {
    final var dir = compiled(MODEL, false);
    final var unread = dir.resolve(BridgeProvider.UNREAD_ROWS_PREFIX + "rp.Mappers");
    Files.createDirectories(unread.getParent());
    Files.writeString(unread, "rp.Note -> rp.NoteDto\n");
    final var warnings = warned(() -> {
      try (final var loader = loaderOf(dir)) {
        initialise(loader, "rp.Mappers");
        return null;
      }
    });
    assertTrue(
      warnings
        .messages()
        .contains(
          (IN_IMAGE ? "A @Bridge field of rp.Mappers" : "The @Bridge field rp.Mappers.NOTE") +
            " (Note → NoteDto) runs on the runtime path: rp.Mappers was compiled without the javac tree API, so" +
            " the rows of its @Bridge fields were not compiled into a bridge; compile it with javac to generate" +
            " one."
        ),
      warnings.messages()::toString
    );
  }

  @Test
  @DisplayName("required, a container initialises each recorded class, and is refused naming the field")
  void initialisingTheRecordedClassesRefusesAField() throws Exception {
    final var dir = compiled(MODEL, true);
    Files.delete(dir.resolve("META-INF/services/" + BridgeProvider.class.getName()));
    try (final var loader = ownResourcesLoader(dir)) {
      BridgeRegistry.initialiseRecorded(loader);
    }
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = ownResourcesLoader(dir)) {
      final var refused = assertThrows(IllegalStateException.class, () -> BridgeRegistry.initialiseRecorded(loader));
      assertEquals(
        "telescope.require-generated is set, and the @Bridge field rp.Mappers.NOTE (Note → NoteDto) would run on" +
          " the runtime path: telescope-codegen generated rp.NoteToNoteDtoBridge from its rows, but ServiceLoader" +
          " finds no provider for it. Keep META-INF/services/io.github.eschizoid.telescope.conversion.BridgeProvider" +
          " in the jar and in the native image, and in a named module declare rp.NoteToNoteDtoBridgeProvider in its" +
          " provides directive.",
        refused.getMessage()
      );
      // The class's initialisation has failed, so the JVM does not run it again; asked a second
      // time, the same loader is refused in the same words.
      final var again = assertThrows(IllegalStateException.class, () -> BridgeRegistry.initialiseRecorded(loader));
      assertEquals(refused.getMessage(), again.getMessage());
    } finally {
      System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
    }
  }

  @Test
  @DisplayName("required, a mapper a method builds is the runtime mapper and is not refused")
  void requiredLeavesAMethodsMapper() throws Exception {
    final var dir = compiled(MODEL, false);
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = loaderOf(dir)) {
      final var built = loader.loadClass("rp.Built").getMethod("built").invoke(null);
      assertNotNull(built);
      assertTrue(Telescope.mapperForward(String.class, String.class) != null, "a test's own mapper is built");
    } finally {
      System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
    }
  }

  /** The message {@code type} fails to initialise with while generated code is required. */
  private static String required(final Path dir, final String type) throws Exception {
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = loaderOf(dir)) {
      final var failure = assertThrows(ExceptionInInitializerError.class, () -> initialise(loader, type));
      return assertInstanceOf(IllegalStateException.class, failure.getCause()).getMessage();
    } finally {
      System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
    }
  }

  @Test
  @DisplayName("required, a listed class failing for a reason of its own fails as it did, not as a refusal")
  void aListedClassFailingOtherwiseFailsUnchanged() throws Exception {
    final var dir = compiled(
      List.of(
        ProcessorHarness.source(
          "rp.Broken",
          "package rp; public final class Broken { static { if (Boolean.TRUE) throw new" +
            " IllegalStateException(\"broken on purpose\"); } }"
        )
      ),
      false
    );
    final var list = dir.resolve(BridgeProvider.BRIDGE_FIELD_CLASSES);
    Files.createDirectories(list.getParent());
    Files.writeString(list, "rp.Broken\n");
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = ownResourcesLoader(dir)) {
      final var failure = assertThrows(ExceptionInInitializerError.class, () ->
        BridgeRegistry.initialiseRecorded(loader)
      );
      assertEquals("broken on purpose", failure.getCause().getMessage());
      assertThrows(NoClassDefFoundError.class, () -> BridgeRegistry.initialiseRecorded(loader));
    } finally {
      System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
    }
  }

  /**
   * A loader over {@code dir} whose resources, the processor's lists and the provider registrations
   * among them, are only its own, so no list or provider of the tests' class path is read.
   */
  private static URLClassLoader ownResourcesLoader(final Path dir) throws IOException {
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, RuntimePathTest.class.getClassLoader()) {
      @Override
      public Enumeration<URL> getResources(final String name) throws IOException {
        return findResources(name);
      }
    };
  }

  /** Initialises {@code type} while generated code is required, which it does without a refusal. */
  private static void notRefused(final Path dir, final String type) throws Exception {
    System.setProperty(BridgeRegistry.REQUIRE_GENERATED, "true");
    try (final var loader = loaderOf(dir)) {
      initialise(loader, type);
    } finally {
      System.clearProperty(BridgeRegistry.REQUIRE_GENERATED);
    }
  }

  /** What {@code action} returned, and the warnings naming the model it logged meanwhile. */
  private record Warned(Object value, List<String> messages) {}

  private interface Action {
    Object run() throws Exception;
  }

  private static Warned warned(final Action action) throws Exception {
    final var logger = Logger.getLogger(Telescope.class.getName());
    final var messages = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        if (record.getLevel() == Level.WARNING && record.getMessage().contains(" rp.")) messages.add(
          record.getMessage()
        );
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    logger.addHandler(handler);
    try {
      final var value = action.run();
      return new Warned(value, List.copyOf(messages));
    } finally {
      logger.removeHandler(handler);
    }
  }

  private static void initialise(final ClassLoader loader, final String type) throws ClassNotFoundException {
    Class.forName(type, true, loader);
  }

  private static Object field(final ClassLoader loader, final String type, final String name) throws Exception {
    return loader.loadClass(type).getField(name).get(null);
  }

  /**
   * A directory holding {@code sources} compiled with the processor or with none, with the classes
   * and the resources the compilation wrote.
   */
  private static Path compiled(final List<JavaFileObject> sources, final boolean processed) throws IOException {
    final List<Processor> processors = processed ? List.of(new BridgeProcessor()) : List.of();
    final var compilation = ProcessorHarness.compileFully(
      processors,
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    assertTrue(compilation.success(), compilation::errorMessages);
    final var dir = Files.createTempDirectory("runtime-path");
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

  private static URLClassLoader loaderOf(final Path dir) throws IOException {
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, RuntimePathTest.class.getClassLoader());
  }
}

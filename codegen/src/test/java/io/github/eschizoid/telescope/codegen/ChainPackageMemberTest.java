package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A class with no public way in, whose {@code builder()}, constructor taking its fields or
 * no-argument constructor only its own package calls, is built through that member by a chain
 * declared in that package, on both paths. A chain declared in another package is refused by the
 * processor in the words that say so, and built by its runtime path all the same: generated Java
 * can only call what Java can, and the runtime path may reach further, as far as the class's module
 * opens its package to telescope. The difference stays, since refusing at run time would refuse the
 * protected constructor a persistence provider needs. A protected member counts as a
 * package-private one does, since its own package calls it too.
 */
class ChainPackageMemberTest {

  private static final String BUILDER = """
    package other;
    public class Tgt {
      private final String name;
      private Tgt(final String name) { this.name = name; }
      static Builder builder() { return new Builder(); }
      public String getName() { return name; }
      public static final class Builder {
        private String name;
        public Builder name(final String name) { this.name = name; return this; }
        public Tgt build() { return new Tgt(name); }
      }
    }
    """;

  private static final String FIELDS_CONSTRUCTOR = """
    package other;
    public class Tgt {
      private final String name;
      Tgt(final String name) { this.name = name; }
      public String getName() { return name; }
    }
    """;

  private static final String NO_ARGUMENT_CONSTRUCTOR = """
    package other;
    public class Tgt {
      private String name;
      Tgt() {}
      public String getName() { return name; }
      public void setName(final String name) { this.name = name; }
    }
    """;

  /**
   * An entity's shape: a protected no-argument constructor for its persistence provider, a
   * protected constructor taking its fields, and no setters.
   */
  private static final String ENTITY = """
    package other;
    public class Tgt {
      private String name;
      protected Tgt() {}
      protected Tgt(final String name) { this.name = name; }
      public String getName() { return name; }
    }
    """;

  /** {@code shape}, a target declared above, with its package-private members made protected. */
  private static String protectedOf(final String shape) {
    return shape
      .replace("\n  static Builder builder()", "\n  protected static Builder builder()")
      .replace("\n  Tgt(final String name)", "\n  protected Tgt(final String name)")
      .replace("\n  Tgt() {}", "\n  protected Tgt() {}");
  }

  private static final JavaFileObject SOURCE = ProcessorHarness.source(
    "demo.Src",
    "package demo;\npublic record Src(String name) {}\n"
  );

  private static JavaFileObject mappers(final String pkg) {
    return ProcessorHarness.source(
      pkg + ".M",
      "package " +
        pkg +
        ";\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "public interface M {\n  Mapper<demo.Src, other.Tgt> X = map(demo.Src.class).to(other.Tgt.class);\n}\n"
    );
  }

  private static ProcessorHarness.Compilation compile(final boolean processed, final String pkg, final String target) {
    return ProcessorHarness.compileFully(
      processed ? List.<Processor>of(new BridgeProcessor()) : List.of(),
      List.of("-parameters"),
      SOURCE,
      ProcessorHarness.source("other.Tgt", target),
      mappers(pkg)
    );
  }

  /**
   * What {@code pkg.M.X} makes of a {@code Src} named {@code "x"}, and whether it ran generated.
   */
  private static String mapped(final ProcessorHarness.Compilation compiled, final String pkg, final boolean generated)
    throws IOException, ReflectiveOperationException {
    assertTrue(compiled.success(), compiled::errorMessages);
    final var dir = Files.createTempDirectory("chain-package-member");
    for (final var e : compiled.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compiled.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      Files.writeString(file, e.getValue());
    }
    try (
      final var loader = new URLClassLoader(
        new URL[] { dir.toUri().toURL() },
        ChainPackageMemberTest.class.getClassLoader()
      )
    ) {
      @SuppressWarnings("unchecked")
      final var mapper = (Mapper<Object, Object>) loader.loadClass(pkg + ".M").getField("X").get(null);
      assertEquals(generated, mapper.explain().generated());
      final var source = loader.loadClass("demo.Src").getConstructor(String.class).newInstance("x");
      final var made = mapper.map(source);
      return (String) made.getClass().getMethod("getName").invoke(made);
    }
  }

  @Test
  @DisplayName("a builder() only the target's package calls builds it from a chain in that package, on both paths")
  void builderInThePackage() throws Exception {
    assertEquals("x", mapped(compile(true, "other", BUILDER), "other", true));
    assertEquals("x", mapped(compile(false, "other", BUILDER), "other", false));
  }

  @Test
  @DisplayName(
    "a constructor taking the fields only the target's package calls builds it from a chain in that package, on both paths"
  )
  void fieldsConstructorInThePackage() throws Exception {
    assertEquals("x", mapped(compile(true, "other", FIELDS_CONSTRUCTOR), "other", true));
    assertEquals("x", mapped(compile(false, "other", FIELDS_CONSTRUCTOR), "other", false));
  }

  @Test
  @DisplayName(
    "a no-argument constructor only the target's package calls builds it from a chain in that package, on both paths"
  )
  void noArgumentConstructorInThePackage() throws Exception {
    assertEquals("x", mapped(compile(true, "other", NO_ARGUMENT_CONSTRUCTOR), "other", true));
    assertEquals("x", mapped(compile(false, "other", NO_ARGUMENT_CONSTRUCTOR), "other", false));
  }

  @Test
  @DisplayName("each, protected, builds the target from a chain in its package, on both paths, as package-private does")
  void protectedInThePackage() throws Exception {
    for (final var shape : List.of(BUILDER, FIELDS_CONSTRUCTOR, NO_ARGUMENT_CONSTRUCTOR)) {
      final var target = protectedOf(shape);
      assertTrue(target.contains("protected"), target);
      assertEquals("x", mapped(compile(true, "other", target), "other", true));
      assertEquals("x", mapped(compile(false, "other", target), "other", false));
    }
  }

  @Test
  @DisplayName(
    "an entity with protected constructors and no setters is built through the one taking its fields from a chain in" +
      " its package, on both paths"
  )
  void entityInThePackage() throws Exception {
    assertEquals("x", mapped(compile(true, "other", ENTITY), "other", true));
    assertEquals("x", mapped(compile(false, "other", ENTITY), "other", false));
  }

  @Test
  @DisplayName(
    "from a chain in another package each, package-private or protected, is refused by the processor in its words," +
      " and built by the runtime path"
  )
  void anotherPackage() throws Exception {
    final var refusals = List.of(
      List.of(BUILDER, "M.X cannot be built: other.Tgt has no builder() a rebuild can call."),
      List.of(
        FIELDS_CONSTRUCTOR,
        "M.X cannot be built: other.Tgt has no constructor taking its fields a rebuild can call."
      ),
      List.of(NO_ARGUMENT_CONSTRUCTOR, "other.Tgt has no no-argument constructor a rebuild can call."),
      List.of(protectedOf(BUILDER), "M.X cannot be built: other.Tgt has no builder() a rebuild can call."),
      List.of(
        protectedOf(FIELDS_CONSTRUCTOR),
        "M.X cannot be built: other.Tgt has no constructor taking its fields a rebuild can call."
      ),
      List.of(protectedOf(NO_ARGUMENT_CONSTRUCTOR), "other.Tgt has no no-argument constructor a rebuild can call."),
      List.of(ENTITY, "other.Tgt has no no-argument constructor a rebuild can call.")
    );
    for (final var refusal : refusals) {
      final var processed = compile(true, "demo", refusal.get(0));
      assertTrue(processed.hasError(refusal.get(1)), processed::errorMessages);
      assertTrue(
        processed
          .diagnostics()
          .stream()
          .noneMatch(d -> d.getMessage(Locale.ROOT).contains("no setters")),
        processed::errorMessages
      );
      assertEquals("x", mapped(compile(false, "demo", refusal.get(0)), "demo", false));
    }
  }

  @Test
  @DisplayName(
    "from a chain in another package declaring its source beside the target, the refusal names the member the chain's" +
      " package cannot call"
  )
  void anotherPackageWithTheSourceBesideTheTarget() {
    final var processed = ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor()),
      List.of("-parameters"),
      ProcessorHarness.source("other.Tgt", protectedOf(FIELDS_CONSTRUCTOR)),
      ProcessorHarness.source("other.Src", "package other;\npublic record Src(String name) {}\n"),
      ProcessorHarness.source(
        "demo.M",
        "package demo;\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n  Mapper<other.Src, other.Tgt> X = map(other.Src.class).to(other.Tgt.class);\n}\n"
      )
    );
    assertTrue(
      processed.hasError("M.X cannot be built: other.Tgt has no constructor taking its fields a rebuild can call."),
      processed::errorMessages
    );
    assertTrue(
      processed
        .diagnostics()
        .stream()
        .noneMatch(d -> d.getMessage(Locale.ROOT).contains("no setters")),
      processed::errorMessages
    );
  }
}

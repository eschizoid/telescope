package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A library compiled apart declares a {@code @Bridge} field for a pair, with a row; an application
 * compiled with the library's jar on its class path declares a {@code @Bridge} field for a pair
 * holding that pair below it. Both paths convert the nested pair through the library's field, as
 * its row says, and never by name.
 */
class LibraryNestedBridgeTest {

  @TempDir
  Path dir;

  /** The compiling JVM's own class path followed by {@code jar}. */
  private static List<String> classPath(final Path jar) {
    return List.of("-classpath", System.getProperty("java.class.path") + File.pathSeparator + jar);
  }

  /** {@code compilation}'s classes and resources, written into a jar named {@code name}. */
  private Path jar(final String name, final ProcessorHarness.Compilation compilation) throws IOException {
    assertTrue(compilation.success(), () -> name + " should compile: " + compilation.errorMessages());
    final var jar = dir.resolve(name + ".jar");
    try (final var out = new JarOutputStream(Files.newOutputStream(jar))) {
      for (final var entry : compilation.classes().entrySet()) {
        out.putNextEntry(new JarEntry(entry.getKey().replace('.', '/') + ".class"));
        out.write(entry.getValue());
        out.closeEntry();
      }
      for (final var entry : compilation.resources().entrySet()) {
        out.putNextEntry(new JarEntry(entry.getKey()));
        out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
      }
    }
    return jar;
  }

  private Path library() throws IOException {
    return library(
      "lib",
      "  @io.github.eschizoid.telescope.annotations.Bridge\n" +
        "  public static final io.github.eschizoid.telescope.conversion.Mapper<GemForm, GemDto> GEM =" +
        " io.github.eschizoid.telescope.Telescope.mapperForward(GemForm.class, GemDto.class," +
        " io.github.eschizoid.telescope.mapping.Mapping.constant(GemDto::cut, \"brilliant\"));\n"
    );
  }

  /**
   * A library whose class {@code Gems} declares {@code field}, compiled into a jar named {@code
   * name}.
   */
  private Path library(final String name, final String field) throws IOException {
    return jar(
      name,
      ProcessorHarness.compileFully(
        List.of(new BridgeProcessor()),
        List.of(),
        ProcessorHarness.source("ln.lib.GemForm", "package ln.lib;\npublic record GemForm(String color) {}\n"),
        ProcessorHarness.source(
          "ln.lib.GemDto",
          "package ln.lib;\npublic record GemDto(String color, String cut) {}\n"
        ),
        // The field's class sits in a package of its own, so its bridge is not where a bridge
        // of the
        // pair derived by name would be.
        ProcessorHarness.source(
          "ln.lib.mappers.Gems",
          "package ln.lib.mappers;\nimport ln.lib.GemDto;\nimport ln.lib.GemForm;\npublic final class Gems {\n" +
            field +
            "}\n"
        )
      )
    );
  }

  @Test
  @DisplayName("a nested pair a library's @Bridge field converts goes through that field on both paths")
  void nestedPairThroughTheLibrarysField() throws Exception {
    final var lib = library();
    final var app = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      classPath(lib),
      ProcessorHarness.source(
        "ln.app.TrayForm",
        "package ln.app;\npublic record TrayForm(java.util.List<ln.lib.GemForm> gems) {}\n"
      ),
      ProcessorHarness.source(
        "ln.app.TrayDto",
        "package ln.app;\npublic record TrayDto(java.util.List<ln.lib.GemDto> gems) {}\n"
      ),
      ProcessorHarness.source(
        "ln.app.Trays",
        "package ln.app;\npublic final class Trays {\n" +
          "  @io.github.eschizoid.telescope.annotations.Bridge\n" +
          "  public static final io.github.eschizoid.telescope.conversion.Mapper<TrayForm, TrayDto> TRAY =" +
          " io.github.eschizoid.telescope.Telescope.mapperForward(TrayForm.class, TrayDto.class);\n" +
          // A hint of the default strategy makes the runtime mapper walk the pair rather
          // than take
          // the field's bridge above.
          "  public static final class Runtime {\n" +
          "    public static final io.github.eschizoid.telescope.conversion.Mapper<TrayForm, TrayDto> TRAY =" +
          " io.github.eschizoid.telescope.Telescope.mapperForward(TrayForm.class, TrayDto.class," +
          " io.github.eschizoid.telescope.mapping.NullHint.nullSourceValues(" +
          "io.github.eschizoid.telescope.mapping.NullHint.NullStrategy.PROPAGATE));\n" +
          "  }\n}\n"
      )
    );
    final var appJar = jar("app", app);
    try (
      final var loader = new URLClassLoader(
        new URL[] { lib.toUri().toURL(), appJar.toUri().toURL() },
        LibraryNestedBridgeTest.class.getClassLoader()
      )
    ) {
      final var gem = loader.loadClass("ln.lib.GemForm").getConstructors()[0].newInstance("red");
      final var tray = loader.loadClass("ln.app.TrayForm").getConstructors()[0].newInstance(List.of(gem));
      final var gave = new ArrayList<String>();
      for (final var owner : List.of("ln.app.Trays", "ln.app.Trays$Runtime")) {
        @SuppressWarnings("unchecked")
        final var mapper = (Mapper<Object, Object>) loader.loadClass(owner).getField("TRAY").get(null);
        final var converted = mapper.map(tray);
        final var gems = (List<?>) converted.getClass().getMethod("gems").invoke(converted);
        gave.add(owner + ": " + gems.getFirst().getClass().getMethod("cut").invoke(gems.getFirst()));
      }
      assertEquals(List.of("ln.app.Trays: brilliant", "ln.app.Trays$Runtime: brilliant"), gave);
    }
  }

  @Test
  @DisplayName("a bridge converting both ways is refused where the library's mapper of its nested pair has no backward")
  void bothWaysOverAForwardOnlyLibraryBridge() throws Exception {
    // A chain's generated class converts forward alone.
    final var lib = library(
      "chain",
      "  public static final io.github.eschizoid.telescope.conversion.Mapper<GemForm, GemDto> GEM =" +
        " io.github.eschizoid.telescope.Telescope.map(GemForm.class).to(GemDto.class).set(GemDto::cut).to(\"brilliant\");\n"
    );
    final var app = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      classPath(lib),
      ProcessorHarness.source(
        "ln.app.Tray",
        "package ln.app;\n@io.github.eschizoid.telescope.annotations.Bridge(TrayView.class)\n" +
          "public record Tray(java.util.List<ln.lib.GemForm> gems) {}\n"
      ),
      ProcessorHarness.source(
        "ln.app.TrayView",
        "package ln.app;\npublic record TrayView(java.util.List<ln.lib.GemDto> gems) {}\n"
      )
    );
    assertTrue(
      app.hasError(
        "@Bridge Tray -> TrayView: the pair GemForm -> GemDto converts through ln.lib.mappers.Gems_GEM, compiled" +
          " apart, which converts forward alone, and this bridge converts both ways."
      ),
      app::errorMessages
    );
  }
}

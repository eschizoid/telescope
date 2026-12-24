package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.processing.Processor;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Mappers of different pairs that share a nested pair, in one compilation. On the generated path a
 * nested pair is built by one bridge, derived by name or declared by the pair's own {@code @Bridge}
 * field, so whatever one field says of a nested pair it shares with another is refused by name: a
 * row keyed to the nested pair, a write hint keyed to its target, and a write default reaching it.
 * With none of them, every kind of mapper converts the shared pair by name, whichever is declared
 * first, in one class or in two. A merge converts no nested pair: it takes a property of another
 * type only through a row.
 */
class SharedNestedBridgeTest {

  private static final String HEAD = "package nb;\nimport io.github.eschizoid.telescope.Telescope;\n";

  private static final Map<String, String> MODEL = Map.of(
    "nb.BeadForm",
    "package nb;\npublic record BeadForm(String color) {}\n",
    "nb.BeadDto",
    "package nb;\npublic class BeadDto {\n  private String color;\n  private String how = \"setters\";\n" +
      "  public BeadDto() {}\n" +
      "  public BeadDto(final String color) { this.color = color; this.how = \"constructor\"; }\n" +
      "  public String getColor() { return color; }\n  public void setColor(final String v) { color = v; }\n" +
      "  public String how() { return how; }\n}\n",
    "nb.PackForm",
    "package nb;\npublic record PackForm(String name, java.util.List<BeadForm> beads) {}\n",
    "nb.PackChanges",
    "package nb;\npublic record PackChanges(String name, java.util.List<BeadForm> beads) {}\n",
    "nb.PackDto",
    "package nb;\npublic record PackDto(String name, java.util.List<BeadDto> beads) {}\n",
    "nb.PackSheet",
    "package nb;\n@io.github.eschizoid.telescope.annotations.Bridge(PackDto.class)\n" +
      "public record PackSheet(String name, java.util.List<BeadForm> beads) {}\n"
  );

  /** A {@code @Bridge} field of {@code PackChanges} to {@code PackDto}, with {@code rows}. */
  private static String other(final String rows) {
    return (
      "  @io.github.eschizoid.telescope.annotations.Bridge\n" +
      "  public static final io.github.eschizoid.telescope.conversion.Mapper<PackChanges, PackDto> R =" +
      " Telescope.mapperForward(PackChanges.class, PackDto.class" +
      rows +
      ");\n"
    );
  }

  /** Each kind of mapper with no row: its field {@code P}, or none for a class-level bridge. */
  private static Map<String, String> kinds() {
    final var kinds = new LinkedHashMap<String, String>();
    kinds.put(
      "mapperForward",
      "  @io.github.eschizoid.telescope.annotations.Bridge\n" +
        "  public static final io.github.eschizoid.telescope.conversion.Mapper<PackForm, PackDto> P =" +
        " Telescope.mapperForward(PackForm.class, PackDto.class);\n"
    );
    kinds.put("class-level @Bridge", "");
    kinds.put(
      "map(...).to(...)",
      "  io.github.eschizoid.telescope.conversion.Mapper<PackForm, PackDto> P =" +
        " Telescope.map(PackForm.class).to(PackDto.class);\n"
    );
    return kinds;
  }

  private static ProcessorHarness.Compilation compile(final Map<String, String> classes) {
    final var sources = new ArrayList<JavaFileObject>();
    for (final var declared : classes.entrySet())
      sources.add(ProcessorHarness.source("nb." + declared.getKey(), HEAD + declared.getValue()));
    for (final var model : MODEL.entrySet()) sources.add(ProcessorHarness.source(model.getKey(), model.getValue()));
    return ProcessorHarness.compileFully(
      List.<Processor>of(new BridgeProcessor(), new MapperVerifierProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
  }

  private static URLClassLoader load(final ProcessorHarness.Compilation c) throws IOException {
    final var dir = Files.createTempDirectory("shared-nested-bridge");
    for (final var e : c.classes().entrySet())
      write(dir.resolve(e.getKey().replace('.', '/') + ".class"), e.getValue());
    for (final var e : c.resources().entrySet()) write(dir.resolve(e.getKey()), e.getValue().getBytes());
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, SharedNestedBridgeTest.class.getClassLoader());
  }

  private static void write(final Path file, final byte[] bytes) throws IOException {
    Files.createDirectories(file.getParent());
    Files.write(file, bytes);
  }

  private static Object sentBeads(final ClassLoader loader) throws Exception {
    return List.of(loader.loadClass("nb.BeadForm").getConstructors()[0].newInstance("red"));
  }

  /** How the first bead of {@code converted} was built, and its color. */
  private static String bead(final Object converted) throws Exception {
    final var bead = ((List<?>) converted.getClass().getMethod("beads").invoke(converted)).getFirst();
    return bead.getClass().getMethod("how").invoke(bead) + ":" + bead.getClass().getMethod("getColor").invoke(bead);
  }

  /** How the mapper of {@code kind} builds the first bead, and how the other field does. */
  @SuppressWarnings("unchecked")
  private static String beads(final String kind, final Map<String, String> classes) throws Exception {
    final var c = compile(classes);
    assertTrue(c.success(), () -> kind + ": " + c.errorMessages());
    try (final var loader = load(c)) {
      final var form = loader.loadClass("nb.PackForm").getConstructors()[0].newInstance("p", sentBeads(loader));
      final Object converted = switch (kind) {
        case "class-level @Bridge" -> {
          final var sheet = loader.loadClass("nb.PackSheet");
          yield loader
            .loadClass("nb.PackSheetBridge")
            .getMethod("forward", sheet)
            .invoke(null, sheet.getConstructors()[0].newInstance("p", sentBeads(loader)));
        }
        default -> ((Mapper<Object, Object>) loader.loadClass("nb.Kind").getField("P").get(null)).map(form);
      };
      final var changes = loader.loadClass("nb.PackChanges").getConstructors()[0].newInstance("p", sentBeads(loader));
      final var owner = classes.containsKey("Other") ? "nb.Other" : "nb.Kind";
      final var other = ((Mapper<Object, Object>) loader.loadClass(owner).getField("R").get(null)).map(changes);
      return bead(converted) + " " + bead(other);
    }
  }

  private static String type(final String kind, final String name, final String body) {
    final var chain = kind.equals("map(...).to(...)");
    return "public " + (chain ? "interface " : "final class ") + name + " {\n" + body + "}\n";
  }

  private static Map<String, String> classes(final String... nameAndBody) {
    final var classes = new LinkedHashMap<String, String>();
    for (var i = 0; i < nameAndBody.length; i += 2) classes.put(nameAndBody[i], nameAndBody[i + 1]);
    return classes;
  }

  @Test
  @DisplayName("every kind of mapper converts a nested pair it shares with a @Bridge field by name, in any order")
  void everyKindConvertsASharedNestedPairByName() throws Exception {
    final var failures = new ArrayList<String>();
    final var other = other("");
    for (final var kind : kinds().entrySet()) {
      final var name = kind.getKey();
      final var body = kind.getValue();
      final var cases = new LinkedHashMap<String, Map<String, String>>();
      if (!name.equals("map(...).to(...)")) {
        cases.put("the other first, in one class", classes("Kind", type(name, "Kind", other + body)));
        cases.put("the other after, in one class", classes("Kind", type(name, "Kind", body + other)));
      }
      cases.put(
        "the other first, in another class",
        classes("Other", type("", "Other", other), "Kind", type(name, "Kind", body))
      );
      cases.put(
        "the other after, in another class",
        classes("Kind", type(name, "Kind", body), "Other", type("", "Other", other))
      );
      for (final var shared : cases.entrySet()) {
        final var gave = beads(name, shared.getValue());
        if (!gave.equals("constructor:red constructor:red")) failures.add(name + ", " + shared.getKey() + ": " + gave);
      }
    }
    assertEquals(List.of(), failures, () -> String.join("\n", failures));
  }

  @Test
  @DisplayName("what one @Bridge field would say of a nested pair it shares with another is refused by name")
  void sayingSomethingOfASharedNestedPairIsRefused() {
    final var plain = kinds().get("mapperForward");
    final Map<String, String> said = Map.of(
      ", io.github.eschizoid.telescope.mapping.Mapping.constant(BeadDto::getColor, \"fixed\")",
      "a row keyed to a nested pair has no generated form yet",
      ", io.github.eschizoid.telescope.mapping.Mapping.writeBean(BeadDto.class," +
        " io.github.eschizoid.telescope.mapping.WriteStrategy.SETTERS)",
      "a nested pair the generated bridge has no hint for yet",
      ", io.github.eschizoid.telescope.mapping.Mapping.writeBeans(io.github.eschizoid.telescope.mapping.WriteStrategy.SETTERS)",
      "builds the nested pair BeadForm -> BeadDto through its own bridge, which the hint does not reach"
    );
    for (final var rows : said.entrySet()) {
      final var c = compile(classes("Kind", type("", "Kind", other(rows.getKey()) + plain)));
      assertFalse(c.success(), rows::getKey);
      assertTrue(c.hasError(rows.getValue()), c::errorMessages);
    }
  }
}

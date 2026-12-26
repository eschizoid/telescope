package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code from(step, MAPPER)} over every pairing of a source property and a target property, each of
 * an object, a generic object, a list, a set, a map, an {@code Optional} or a raw list, with a
 * mapper of an element, a mapper of a generic class and a mapper taking another class. The word's
 * signature names no types, so what javac checked once is decided when the mapper is built, by one
 * rule for both paths: each cell gives the same answer on the runtime path and as generated code,
 * no cell throws a {@code ClassCastException}, and the cells that convert are the ones the rule
 * accepts.
 */
class FromMapperShapesTest {

  private static final String HEAD =
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "import java.util.*;\n";

  /** Each source shape: its name, the type of its property, and the value a cell maps. */
  private static final Map<String, String> SOURCES = new LinkedHashMap<>();

  /** Each target shape: its name and the type of its property. */
  private static final Map<String, String> TARGETS = new LinkedHashMap<>();

  /** Each mapper a cell names: its field and its declaration. */
  private static final Map<String, String> MAPPERS = new LinkedHashMap<>();

  static {
    SOURCES.put("obj", "X");
    SOURCES.put("gen", "Bx<String>");
    SOURCES.put("list", "List<X>");
    SOURCES.put("set", "Set<X>");
    SOURCES.put("map", "Map<String, X>");
    SOURCES.put("opt", "Optional<X>");
    SOURCES.put("raw", "List");
    SOURCES.put("ext", "List<? extends X>");
    TARGETS.put("obj", "Y");
    TARGETS.put("gen", "By<String>");
    TARGETS.put("geni", "By<Integer>");
    TARGETS.put("list", "List<Y>");
    TARGETS.put("set", "Set<Y>");
    TARGETS.put("map", "Map<String, Y>");
    TARGETS.put("opt", "Optional<Y>");
    MAPPERS.put("LINE", "Mapper<X, Y> LINE = map(X.class).to(Y.class);");
    MAPPERS.put("GEN", "@SuppressWarnings(\"rawtypes\") Mapper<Bx, By> GEN = map(Bx.class).to(By.class);");
    MAPPERS.put("OTHER", "Mapper<Z, Y> OTHER = map(Z.class).to(Y.class);");
  }

  /** The value a source of {@code shape} holds in a cell. */
  private static Object value(final Map<String, Class<?>> classes, final String q, final String shape)
    throws ReflectiveOperationException {
    final var x = classes.get(q + ".X").getConstructors()[0].newInstance("a");
    return switch (shape) {
      case "obj" -> x;
      case "gen" -> classes.get(q + ".Bx").getConstructors()[0].newInstance("a");
      case "list", "raw", "ext" -> List.of(x);
      case "set" -> Set.of(x);
      case "map" -> Map.of("k", x);
      case "opt" -> Optional.of(x);
      default -> throw new IllegalArgumentException(shape);
    };
  }

  private static String field(final String source, final String target, final String mapper) {
    return "F_" + source + "_" + target + "_" + mapper;
  }

  /** The sources of the table, the holder of the cells holding only {@code cells}. */
  private static List<JavaFileObject> sources(final String q, final List<String> cells) {
    final var files = new ArrayList<String>();
    files.add("$.X");
    files.add("public record X(String v) {}");
    files.add("$.Y");
    files.add("public record Y(String v) {}");
    files.add("$.Z");
    files.add("public record Z(String v) {}");
    files.add("$.Bx");
    files.add("public record Bx<T>(T q) {}");
    files.add("$.By");
    files.add("public record By<T>(T q) {}");
    for (final var source : SOURCES.entrySet()) {
      files.add("$.S_" + source.getKey());
      files.add(
        "import java.util.*;\n@SuppressWarnings(\"rawtypes\") public record S_" +
          source.getKey() +
          "(" +
          source.getValue() +
          " p) {}"
      );
    }
    for (final var target : TARGETS.entrySet()) {
      files.add("$.T_" + target.getKey());
      files.add("import java.util.*;\npublic record T_" + target.getKey() + "(" + target.getValue() + " p) {}");
    }
    final var body = new StringBuilder(HEAD + "public interface M {\n");
    for (final var mapper : MAPPERS.values()) body.append("  ").append(mapper).append('\n');
    for (final var cell : cells) {
      final var parts = cell.split("_");
      body
        .append("  Mapper<S_")
        .append(parts[1])
        .append(", T_")
        .append(parts[2])
        .append("> ")
        .append(cell)
        .append(" = map(S_")
        .append(parts[1])
        .append(".class).to(T_")
        .append(parts[2])
        .append(".class).set(T_")
        .append(parts[2])
        .append("::p).from(S_")
        .append(parts[1])
        .append("::p, ")
        .append(parts[3])
        .append(");\n");
    }
    files.add("$.M");
    files.add(body.append("}\n").toString());
    return List.of(CrossPathCorpusTest.sourcesOf(q, files.toArray(String[]::new)));
  }

  /**
   * What the cell {@code field} answers over {@code classes}: the value it maps, or its refusal.
   */
  @SuppressWarnings("unchecked")
  private static String answer(final Map<String, Class<?>> classes, final String q, final String field) {
    try {
      final var mapper = (Mapper<Object, Object>) classes.get(q + ".M").getField(field).get(null);
      final var shape = field.split("_")[1];
      final var source = classes.get(q + ".S_" + shape).getConstructors()[0].newInstance(value(classes, q, shape));
      return String.valueOf(mapper.map(source));
    } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (cause.getCause() != null && !(cause instanceof IllegalStateException)) cause = cause.getCause();
      final var message = cause.getMessage() == null ? "" : cause.getMessage().lines().findFirst().orElse("");
      return "refused " + cause.getClass().getSimpleName() + ": " + message;
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName("every pairing of shapes and mappers gives one answer on both paths, and no ClassCastException")
  void everyShapeGivesOneAnswer() {
    final var q = CrossPathCorpusTest.PACKAGE + ".fms";
    final var cells = new ArrayList<String>();
    for (final var source : SOURCES.keySet()) {
      for (final var target : TARGETS.keySet()) {
        for (final var mapper : MAPPERS.keySet()) cells.add(field(source, target, mapper));
      }
    }
    // The processor refuses some cells; each refusal names its cell, and the rest are generated.
    final var refusedAt = new TreeMap<String, String>();
    final var all = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of("-Xmaxerrs", "100000"),
      sources(q, cells).toArray(JavaFileObject[]::new)
    );
    for (final var error : all.errors()) {
      final var message = error.getMessage(Locale.ROOT);
      for (final var cell : cells) {
        if (message.startsWith("M." + cell + ": ")) refusedAt.putIfAbsent(cell, message.lines().findFirst().orElse(""));
      }
    }
    final var accepted = cells
      .stream()
      .filter(cell -> !refusedAt.containsKey(cell))
      .toList();
    final var generated = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources(q, accepted).toArray(JavaFileObject[]::new)
    );
    assertTrue(generated.success(), generated::errorMessages);
    final var plain = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      sources(q, cells).toArray(JavaFileObject[]::new)
    );
    assertTrue(plain.success(), plain::errorMessages);
    final Map<String, Class<?>> generatedClasses;
    final Map<String, Class<?>> runtimeClasses;
    try {
      generatedClasses = CrossPathCorpusTest.loadedApart(generated);
      runtimeClasses = CrossPathCorpusTest.loadedApart(plain);
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException(e);
    }
    final var differ = new ArrayList<String>();
    final var converts = new ArrayList<String>();
    for (final var cell : cells) {
      final var onGenerated = refusedAt.containsKey(cell)
        ? "refused IllegalStateException: " + refusedAt.get(cell)
        : answer(generatedClasses, q, cell);
      final var onRuntime = answer(runtimeClasses, q, cell);
      if (!onGenerated.equals(onRuntime) || onRuntime.contains("ClassCast") || onGenerated.contains("ClassCast")) {
        differ.add(cell + "\n    generated " + onGenerated + "\n    runtime   " + onRuntime);
      }
      if (!onRuntime.startsWith("refused")) converts.add(cell + " " + onRuntime);
    }
    assertTrue(differ.isEmpty(), () -> differ.size() + " cells differ:\n  " + String.join("\n  ", differ));
    assertEquals(
      List.of(
        "F_obj_obj_LINE T_obj[p=Y[v=a]]",
        "F_gen_gen_GEN T_gen[p=By[q=a]]",
        "F_list_list_LINE T_list[p=[Y[v=a]]]",
        "F_list_set_LINE T_set[p=[Y[v=a]]]",
        "F_set_list_LINE T_list[p=[Y[v=a]]]",
        "F_set_set_LINE T_set[p=[Y[v=a]]]",
        "F_map_map_LINE T_map[p={k=Y[v=a]}]",
        "F_opt_opt_LINE T_opt[p=Optional[Y[v=a]]]",
        "F_ext_list_LINE T_list[p=[Y[v=a]]]",
        "F_ext_set_LINE T_set[p=[Y[v=a]]]"
      ),
      converts
    );
  }
}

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
 * {@code from(step, MAPPER)} over every pairing of a source property, a target property and a
 * mapper. The word's signature names no types, so what javac checked once is decided when the
 * mapper is built, by one rule for both paths: each cell gives the same answer on the runtime path
 * and as generated code, no cell throws a {@code ClassCastException}, and the cells that convert
 * are the ones the rule accepts. One table pairs the shapes a property takes, an object, a generic
 * object, a list, a set, a map, an {@code Optional}, a raw list and a wildcard list; the other a
 * class hierarchy, a generic class, a subclass fixing its argument and one passing it through, on
 * the source, the target and the mapper.
 */
class FromMapperShapesTest {

  private static final String HEAD =
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import static io.github.eschizoid.telescope.Telescope.mapStrict;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "import java.util.*;\n";

  /**
   * A table: the type of each source and each target property by name, each mapper's declaration by
   * field, and the cells that convert, each with its value, in the order the table walks them.
   */
  private record Table(
    String pkg,
    List<String> kinds,
    Map<String, String> sources,
    Map<String, String> targets,
    Map<String, String> mappers,
    List<String> converts
  ) {}

  /** The classes both tables read. */
  private static final String[] CLASSES = {
    "$.X",
    "public record X(String v) {}",
    "$.Y",
    "public record Y(String v) {}",
    "$.Z",
    "public record Z(String v) {}",
    "$.Bx",
    "public record Bx<T>(T q) {}",
    "$.By",
    "public record By<T>(T q) {}",
    "$.Base",
    "public class Base<T> {\n" +
    "  private T v;\n" +
    "  public Base() {}\n" +
    "  public T getV() { return v; }\n" +
    "  public void setV(final T v) { this.v = v; }\n" +
    "  public String toString() { return getClass().getSimpleName() + \"[\" + v + \"]\"; }\n" +
    "}",
    "$.StrBase",
    "public class StrBase extends Base<String> {\n  public StrBase() {}\n}",
    "$.PassBase",
    "public class PassBase<T> extends Base<T> {\n  public PassBase() {}\n}",
  };

  private static Table shapes() {
    final var sources = new LinkedHashMap<String, String>();
    sources.put("obj", "X");
    sources.put("gen", "Bx<String>");
    sources.put("list", "List<X>");
    sources.put("set", "Set<X>");
    sources.put("map", "Map<String, X>");
    sources.put("opt", "Optional<X>");
    sources.put("raw", "List");
    sources.put("ext", "List<? extends X>");
    sources.put("mext", "Map<String, ? extends X>");
    sources.put("oxt", "Optional<? extends X>");
    final var targets = new LinkedHashMap<String, String>();
    targets.put("obj", "Y");
    targets.put("gen", "By<String>");
    targets.put("geni", "By<Integer>");
    targets.put("list", "List<Y>");
    targets.put("set", "Set<Y>");
    targets.put("map", "Map<String, Y>");
    targets.put("opt", "Optional<Y>");
    final var mappers = new LinkedHashMap<String, String>();
    mappers.put("LINE", "Mapper<X, Y> LINE = map(X.class).to(Y.class);");
    mappers.put("GEN", "@SuppressWarnings(\"rawtypes\") Mapper<Bx, By> GEN = map(Bx.class).to(By.class);");
    mappers.put("OTHER", "Mapper<Z, Y> OTHER = map(Z.class).to(Y.class);");
    return new Table(
      "fms",
      List.of("F", "A"),
      sources,
      targets,
      mappers,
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
        "F_ext_set_LINE T_set[p=[Y[v=a]]]",
        "F_mext_map_LINE T_map[p={k=Y[v=a]}]",
        "F_oxt_opt_LINE T_opt[p=Optional[Y[v=a]]]"
      )
    );
  }

  private static Table hierarchy() {
    final var sources = new LinkedHashMap<String, String>();
    sources.put("obj", "X");
    sources.put("list", "List<X>");
    sources.put("sb", "StrBase");
    sources.put("bs", "Base<String>");
    sources.put("pbs", "PassBase<String>");
    sources.put("lbs", "List<Base<String>>");
    sources.put("lsb", "List<StrBase>");
    sources.put("lpbs", "List<PassBase<String>>");
    sources.put("lext", "List<? extends StrBase>");
    sources.put("oext", "Optional<? extends StrBase>");
    final var targets = new LinkedHashMap<String, String>();
    targets.put("obj", "Y");
    targets.put("tbs", "Base<String>");
    targets.put("tbi", "Base<Integer>");
    targets.put("tbn", "Base<? extends Number>");
    targets.put("tbq", "Base<?>");
    targets.put("tbc", "Base<? extends CharSequence>");
    targets.put("tsb", "StrBase");
    targets.put("tpbs", "PassBase<String>");
    targets.put("list", "List<Y>");
    targets.put("tcol", "Collection<Y>");
    targets.put("topt", "Optional<Y>");
    targets.put("tlbs", "List<Base<String>>");
    targets.put("tlbi", "List<Base<Integer>>");
    final var mappers = new LinkedHashMap<String, String>();
    mappers.put("LINE", "Mapper<X, Y> LINE = map(X.class).to(Y.class);");
    mappers.put("XSB", "Mapper<X, StrBase> XSB = map(X.class).to(StrBase.class);");
    mappers.put(
      "XPB",
      "@SuppressWarnings(\"rawtypes\") Mapper<X, PassBase> XPB = map(X.class).to(PassBase.class)" +
        ".set(PassBase::getV).from(X::v);"
    );
    mappers.put("SBY", "Mapper<StrBase, Y> SBY = map(StrBase.class).to(Y.class);");
    mappers.put(
      "BY",
      "@SuppressWarnings(\"rawtypes\") Mapper<Base, Y> BY = map(Base.class).to(Y.class)" +
        ".set(Y::v).from(Base::getV, String::valueOf);"
    );
    return new Table(
      "fmh",
      List.of("F"),
      sources,
      targets,
      mappers,
      List.of(
        "F_obj_obj_LINE T_obj[p=Y[v=a]]",
        "F_obj_tbs_XSB T_tbs[p=StrBase[a]]",
        "F_obj_tbq_XSB T_tbq[p=StrBase[a]]",
        "F_obj_tbq_XPB T_tbq[p=PassBase[a]]",
        "F_obj_tbc_XSB T_tbc[p=StrBase[a]]",
        "F_obj_tsb_XSB T_tsb[p=StrBase[a]]",
        "F_list_list_LINE T_list[p=[Y[v=a]]]",
        "F_list_tcol_LINE T_tcol[p=[Y[v=a]]]",
        "F_list_tlbs_XSB T_tlbs[p=[StrBase[a]]]",
        "F_sb_obj_SBY T_obj[p=Y[v=a]]",
        "F_sb_obj_BY T_obj[p=Y[v=a]]",
        "F_bs_obj_BY T_obj[p=Y[v=a]]",
        "F_pbs_obj_BY T_obj[p=Y[v=a]]",
        "F_lbs_list_BY T_list[p=[Y[v=a]]]",
        "F_lbs_tcol_BY T_tcol[p=[Y[v=a]]]",
        "F_lsb_list_SBY T_list[p=[Y[v=a]]]",
        "F_lsb_list_BY T_list[p=[Y[v=a]]]",
        "F_lsb_tcol_SBY T_tcol[p=[Y[v=a]]]",
        "F_lsb_tcol_BY T_tcol[p=[Y[v=a]]]",
        "F_lpbs_list_BY T_list[p=[Y[v=a]]]",
        "F_lpbs_tcol_BY T_tcol[p=[Y[v=a]]]",
        "F_lext_list_SBY T_list[p=[Y[v=a]]]",
        "F_lext_list_BY T_list[p=[Y[v=a]]]",
        "F_lext_tcol_SBY T_tcol[p=[Y[v=a]]]",
        "F_lext_tcol_BY T_tcol[p=[Y[v=a]]]",
        "F_oext_topt_SBY T_topt[p=Optional[Y[v=a]]]",
        "F_oext_topt_BY T_topt[p=Optional[Y[v=a]]]"
      )
    );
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
      case "map", "mext" -> Map.of("k", x);
      case "opt", "oxt" -> Optional.of(x);
      case "sb" -> base(classes, q, "StrBase");
      case "bs" -> base(classes, q, "Base");
      case "pbs" -> base(classes, q, "PassBase");
      case "lbs" -> List.of(base(classes, q, "Base"));
      case "lsb" -> List.of(base(classes, q, "StrBase"));
      case "lpbs" -> List.of(base(classes, q, "PassBase"));
      case "lext" -> List.of(base(classes, q, "StrBase"));
      case "oext" -> Optional.of(base(classes, q, "StrBase"));
      default -> throw new IllegalArgumentException(shape);
    };
  }

  /** A {@code name}, a class of the hierarchy, holding {@code "a"}. */
  private static Object base(final Map<String, Class<?>> classes, final String q, final String name)
    throws ReflectiveOperationException {
    final var made = classes.get(q + "." + name).getConstructor().newInstance();
    made.getClass().getMethod("setV", Object.class).invoke(made, "a");
    return made;
  }

  /** The sources of {@code table}, the holder of the cells holding only {@code cells}. */
  private static JavaFileObject[] sources(final Table table, final String q, final List<String> cells) {
    final var files = new ArrayList<>(List.of(CLASSES));
    for (final var source : table.sources().entrySet()) {
      files.add("$.S_" + source.getKey());
      files.add(
        "import java.util.*;\n@SuppressWarnings(\"rawtypes\") public record S_" +
          source.getKey() +
          "(" +
          source.getValue() +
          " p) {}"
      );
    }
    for (final var target : table.targets().entrySet()) {
      files.add("$.T_" + target.getKey());
      files.add("import java.util.*;\npublic record T_" + target.getKey() + "(" + target.getValue() + " p) {}");
    }
    // The mappers are declared once; the cells of each source shape in a holder of their own, so
    // no class initialiser grows past what a method may hold.
    final var mappers = new StringBuilder(HEAD + "public interface Ms {\n");
    for (final var mapper : table.mappers().values()) mappers.append("  ").append(mapper).append('\n');
    files.add("$.Ms");
    files.add(mappers.append("}\n").toString());
    final var holders = new LinkedHashMap<String, StringBuilder>();
    for (final var cell : cells) {
      final var parts = cell.split("_");
      holders
        .computeIfAbsent(parts[1], shape -> new StringBuilder(HEAD + "public interface M_" + shape + " {\n"))
        .append("  Mapper<S_")
        .append(parts[1])
        .append(", T_")
        .append(parts[2])
        .append("> ")
        .append(cell)
        .append(parts[0].equals("A") ? " = mapStrict(S_" : " = map(S_")
        .append(parts[1])
        .append(".class).to(T_")
        .append(parts[2])
        .append(".class).set(T_")
        .append(parts[2])
        .append("::p).from(S_")
        .append(parts[1])
        .append("::p, Ms.")
        .append(parts[3])
        .append(");\n");
    }
    for (final var holder : holders.entrySet()) {
      files.add("$.M_" + holder.getKey());
      files.add(holder.getValue().append("}\n").toString());
    }
    return CrossPathCorpusTest.sourcesOf(q, files.toArray(String[]::new));
  }

  /**
   * What the cell {@code field} answers over {@code classes}: the value it maps, or its refusal.
   */
  @SuppressWarnings("unchecked")
  private static String answer(final Map<String, Class<?>> classes, final String q, final String field) {
    try {
      final var shape = field.split("_")[1];
      final var mapper = (Mapper<Object, Object>) classes.get(q + ".M_" + shape).getField(field).get(null);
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

  /** Holds every cell of {@code table} to one answer on both paths and its cells that convert. */
  private static void holds(final Table table) {
    final var q = CrossPathCorpusTest.PACKAGE + "." + table.pkg();
    // Each pairing is said with map, F, and where the table says so with mapStrict, A, which decide
    // it
    // once.
    final var cells = new ArrayList<String>();
    for (final var kind : table.kinds()) {
      for (final var source : table.sources().keySet()) {
        for (final var target : table.targets().keySet()) {
          for (final var mapper : table.mappers().keySet())
            cells.add(kind + "_" + source + "_" + target + "_" + mapper);
        }
      }
    }
    // The processor refuses some cells; each refusal names its cell, and the rest are generated.
    final var refusedAt = new TreeMap<String, String>();
    final var all = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of("-Xmaxerrs", "100000"),
      sources(table, q, cells)
    );
    for (final var error : all.errors()) {
      final var message = error.getMessage(Locale.ROOT);
      for (final var cell : cells) {
        final var label = "M_" + cell.split("_")[1] + "." + cell + " ";
        if (message.startsWith(label)) refusedAt.putIfAbsent(cell, message.lines().findFirst().orElse(""));
      }
    }
    final var accepted = cells
      .stream()
      .filter(cell -> !refusedAt.containsKey(cell))
      .toList();
    final var generated = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources(table, q, accepted)
    );
    assertTrue(generated.success(), generated::errorMessages);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources(table, q, cells));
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
    final var owed = new ArrayList<String>(table.converts());
    if (table.kinds().contains("A")) for (final var cell : table.converts()) owed.add("A" + cell.substring(1));
    assertEquals(owed, converts);
  }

  @Test
  @DisplayName("every pairing of shapes and mappers gives one answer on both paths, and no ClassCastException")
  void everyShapeGivesOneAnswer() {
    holds(shapes());
  }

  @Test
  @DisplayName("a class, a subclass fixing its argument and one passing it through, on every side, give one answer")
  void everyHierarchyGivesOneAnswer() {
    holds(hierarchy());
  }
}

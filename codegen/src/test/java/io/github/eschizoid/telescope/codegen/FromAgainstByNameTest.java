package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code from} renaming a property gives what a property of the same name gives, for every pair
 * of the types below, on both paths. Each pair is mapped twice: by name, a source property {@code
 * v} into a target property {@code v}, and through {@code set(T::v).from(G::w)}. The two agree on
 * every value, or the {@code from} is refused, with the same words on both paths, where the
 * property of the same name is refused too; a {@code from} the property of the same name refuses
 * runs only where Java assigns the value as it is. A value put into an {@code Optional} or taken
 * out of one converts as a property of the same name does.
 */
class FromAgainstByNameTest {

  private static final String HEAD =
    "package fx;\n\n" +
    "import static io.github.eschizoid.telescope.Telescope.*;\n" +
    "import io.github.eschizoid.telescope.conversion.*;\n" +
    "import java.math.*;\n" +
    "import java.time.*;\n" +
    "import java.util.*;\n\n";

  /** Each source type, with the values each pair maps from it. */
  static final Map<String, List<String>> SOURCES = sources();

  private static Map<String, List<String>> sources() {
    final var sources = new LinkedHashMap<String, List<String>>();
    sources.put(
      "String",
      List.of(
        "\"12\"",
        "\" 12 \"",
        "\"\"",
        "\"true\"",
        "\"yes\"",
        "\"TRUE\"",
        "\"1.0\"",
        "\"X\"",
        "\"x\"",
        "\"a\"",
        "\"-1\"",
        "null",
        "\"99999999999\""
      )
    );
    sources.put("int", List.of("7", "0"));
    sources.put("Integer", List.of("7", "null"));
    sources.put("long", List.of("7L"));
    sources.put("Long", List.of("7L", "null"));
    sources.put("double", List.of("1.5"));
    sources.put("Double", List.of("1.5", "null"));
    sources.put("float", List.of("1.5f"));
    sources.put("short", List.of("(short) 3"));
    sources.put("byte", List.of("(byte) 3"));
    sources.put("char", List.of("'a'"));
    sources.put("Character", List.of("'a'", "null"));
    sources.put("boolean", List.of("true"));
    sources.put("Boolean", List.of("true", "null"));
    sources.put("E1", List.of("E1.X", "E1.Y", "null"));
    sources.put("BigDecimal", List.of("new BigDecimal(\"1.50\")", "null"));
    sources.put("BigInteger", List.of("BigInteger.TEN"));
    sources.put("List<String>", List.of("List.of(\"b\", \"a\", \"b\")", "Arrays.asList(\"a\", null)", "null"));
    sources.put("Set<String>", List.of("new LinkedHashSet<>(List.of(\"b\", \"a\"))"));
    sources.put("List<Integer>", List.of("List.of(3, 1)"));
    sources.put("ArrayList<String>", List.of("new ArrayList<>(List.of(\"b\", \"a\"))"));
    sources.put("LocalDate", List.of("LocalDate.of(2026, 1, 2)"));
    sources.put("UUID", List.of("new UUID(1, 2)"));
    sources.put("Optional<String>", List.of("Optional.of(\"a\")", "Optional.empty()"));
    sources.put("String[]", List.of("new String[] { \"a\" }"));
    return sources;
  }

  /** Each target type. */
  static final List<String> TARGETS = List.of(
    "int",
    "Integer",
    "long",
    "Long",
    "double",
    "Double",
    "float",
    "short",
    "Byte",
    "char",
    "Character",
    "boolean",
    "Boolean",
    "E2",
    "BigDecimal",
    "BigInteger",
    "List<String>",
    "Set<String>",
    "SortedSet<String>",
    "List<Integer>",
    "Set<Integer>",
    "Collection<String>",
    "ArrayList<String>",
    "LocalDate",
    "Instant",
    "UUID",
    "Optional<String>",
    "Object",
    "Number",
    "CharSequence",
    "String[]",
    "String"
  );

  /** The targets Java assigns any value of the sources above into, boxed. */
  static final Set<String> WIDER = Set.of("Object", "Number", "CharSequence");

  private record Pair(int index, String source, String target) {}

  private static List<Pair> pairs() {
    final var pairs = new ArrayList<Pair>();
    for (final var source : SOURCES.keySet()) {
      for (final var target : TARGETS) if (!source.equals(target)) pairs.add(new Pair(pairs.size(), source, target));
    }
    return pairs;
  }

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("fx." + name, HEAD + text);
  }

  /** The classes of pair {@code p}: the records, and the two mappers with what each maps. */
  private static List<JavaFileObject> sourcesOf(final Pair p) {
    final var i = p.index();
    final var files = new ArrayList<JavaFileObject>();
    files.add(
      source(
        "P" + i,
        "record N" +
          i +
          "(" +
          p.source() +
          " v) {}\n\nrecord G" +
          i +
          "(" +
          p.source() +
          " w) {}\n\nrecord T" +
          i +
          "(" +
          p.target() +
          " v) {}\n\npublic final class P" +
          i +
          " {}\n"
      )
    );
    for (final var kind : List.of("N", "F")) {
      final var holder = (kind.equals("N") ? "N" : "G") + i;
      final var words = kind.equals("N") ? "" : ".set(T" + i + "::v).from(G" + i + "::w)";
      final var runs = new StringBuilder();
      for (final var value : SOURCES.get(p.source())) {
        runs
          .append("    out.append(Shown.of(() -> M.map(new ")
          .append(holder)
          .append("(")
          .append(value)
          .append(")).v())).append(\" ; \");\n");
      }
      files.add(
        source(
          "M" + kind + i,
          "public interface M" +
            kind +
            i +
            " {\n  Mapper<" +
            holder +
            ", T" +
            i +
            "> M = map(" +
            holder +
            ".class).to(T" +
            i +
            ".class)" +
            words +
            ";\n\n  static String run() {\n    final var out = new StringBuilder();\n" +
            runs +
            "    return out.toString();\n  }\n}\n"
        )
      );
    }
    return files;
  }

  private static JavaFileObject[] model(final List<Pair> pairs, final Set<String> left) {
    final var files = new ArrayList<JavaFileObject>();
    files.add(source("E1", "public enum E1 { X, Y }\n"));
    files.add(source("E2", "public enum E2 { X }\n"));
    files.add(
      source(
        "Shown",
        """
        public final class Shown {
          public static String of(final java.util.function.Supplier<Object> value) {
            try {
              return show(value.get());
            } catch (Throwable e) {
              while (e.getCause() != null && !(e instanceof IllegalArgumentException) && !(e instanceof IllegalStateException)) {
                e = e.getCause();
              }
              // A null refused for a primitive names the source property it was read from, w under
              // the other name and v by name, so the words after it are what is compared.
              var message = String.valueOf(e.getMessage());
              if (message.startsWith("w: a value is needed here")) message = "v" + message.substring(1);
              return e.getClass().getSimpleName() + "!" + (e instanceof ClassCastException ? "cast" : message);
            }
          }

          private static String show(final Object o) {
            if (o == null) return "null";
            if (o instanceof Object[] a) return "arr" + Arrays.toString(a);
            if (o instanceof Collection<?> c) {
              final var shown = new ArrayList<String>();
              for (final var e : c) shown.add(e == null ? "null" : e.getClass().getSimpleName() + ":" + e);
              return (o instanceof SortedSet ? "SS" : o instanceof Set ? "S" : "L") + shown;
            }
            return o.getClass().getSimpleName() + ":" + o;
          }
        }
        """
      )
    );
    for (final var p : pairs) {
      for (final var file : sourcesOf(p)) {
        final var name = file.getName();
        final var simple = name.substring(name.lastIndexOf('/') + 1, name.length() - ".java".length());
        if (left.contains(simple)) continue;
        files.add(file);
      }
    }
    return files.toArray(JavaFileObject[]::new);
  }

  private static final Pattern MAPPER_FILE = Pattern.compile("(M[NF]\\d+)(_M)?\\.java$");

  @Test
  @DisplayName("a renamed property gives what a property of its name gives, or is refused alike, on both paths")
  void fromAgainstByName() {
    final var pairs = pairs();
    final var failures = new ArrayList<String>();
    // In batches, so no compilation holds every pair's source and trees at once.
    for (var from = 0; from < pairs.size(); from += BATCH) {
      check(pairs.subList(from, Math.min(pairs.size(), from + BATCH)), failures);
    }
    assertTrue(
      failures.isEmpty(),
      () ->
        failures.size() + " pairs disagree:\n" + String.join("\n", failures.subList(0, Math.min(30, failures.size())))
    );
  }

  /** How many pairs one compilation holds. */
  private static final int BATCH = 130;

  /** Compiles {@code pairs} on both paths and adds what disagrees to {@code failures}. */
  private static void check(final List<Pair> pairs, final List<String> failures) {
    final var plain = ProcessorHarness.compileFully(List.of(), List.of("-Xmaxerrs", "100000"), model(pairs, Set.of()));
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    final var runtime = ApplyColumns.loader(plain);

    // The generated column leaves out each mapper the processor refuses, keeping what it said, and
    // keeps no failed compilation past the next one's start.
    final var refusedAtCompile = new HashMap<String, String>();
    final var left = new HashSet<String>();
    ClassLoader generated = null;
    String unbuilt = null;
    for (var round = 0; round < 6 && generated == null; round++) {
      final var processed = ProcessorHarness.compileFully(
        List.of(new MapperProcessor()),
        List.of("-Xmaxerrs", "100000"),
        model(pairs, left)
      );
      if (processed.success()) {
        generated = ApplyColumns.loader(processed);
        break;
      }
      unbuilt = processed.errorMessages();
      for (final var diagnostic : processed.diagnostics()) {
        if (diagnostic.getKind() != Diagnostic.Kind.ERROR || diagnostic.getSource() == null) continue;
        final var matched = MAPPER_FILE.matcher(diagnostic.getSource().getName());
        if (!matched.find()) continue;
        final var file = matched.group(1);
        final var message =
          (matched.group(2) == null ? "" : "GENERATED CODE: ") +
          diagnostic.getMessage(Locale.ROOT).replace("\n  ", "\n");
        refusedAtCompile.merge(file, message, (x, y) -> x);
        left.add(file);
      }
    }
    final var lastErrors = unbuilt;
    assertTrue(generated != null, () -> "compiles with the processor: " + lastErrors);

    for (final var p : pairs) {
      final var i = p.index();
      final var pair = p.source() + " -> " + p.target();
      final var byName = ApplyColumns.run(runtime, "fx.MN" + i, "run");
      final var from = ApplyColumns.run(runtime, "fx.MF" + i, "run");
      final var fromRefused = from.startsWith("IllegalStateException!MF" + i + ".M ");
      final var atCompile = refusedAtCompile.get("MF" + i);
      if (atCompile != null) {
        if (!fromRefused || !from.startsWith("IllegalStateException!" + atCompile + " ; ")) {
          failures.add(
            pair + ": refused by the processor as\n  " + atCompile + "\nwhile the runtime path gives\n  " + from
          );
        }
      } else {
        final var fromGenerated = ApplyColumns.run(generated, "fx.MF" + i, "run");
        if (!fromGenerated.equals(from)) {
          failures.add(pair + ": the generated path gives\n  " + fromGenerated + "\nand the runtime path\n  " + from);
        }
      }
      final var byNameRefused = Pattern.compile("IllegalStateException!MN|Deep map|is not|no conversion")
        .matcher(byName)
        .find();
      if (fromRefused) {
        if (!byNameRefused) {
          failures.add(pair + ": from is refused where a property of its name gives\n  " + byName + "\n  " + from);
        }
      } else if (
        !from.replace("MF" + i + ".M ", "MN" + i + ".M ").replaceAll(": w(?=[ \\[])", ": v").equals(byName) &&
        !(byNameRefused && WIDER.contains(p.target()))
      ) {
        failures.add(pair + ": from gives\n  " + from + "\nwhere a property of its name gives\n  " + byName);
      }
    }
  }
}

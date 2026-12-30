package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A change of {@code apply(...).to(...)} converts a property as {@code map(...).to(...)} converts
 * one of the same name, for every pair of the types {@link FromAgainstByNameTest} holds {@code map}
 * to, on both paths. Each pair is written twice: mapped by name into a record, and replaced into a
 * held bean. The two agree on every value, or both refuse: the build, or the value, which {@code
 * apply} refuses naming the property sent, never repeating the value. A null into a primitive is
 * refused by both in one sentence, {@code map} with an {@code IllegalArgumentException}, since what
 * it maps is trusted, and {@code replace} with a refused value, since a client sent it. A sent
 * class holds no primitive, so the primitive sources are left out.
 */
class ApplyAgainstMapTest {

  private static final String HEAD =
    "package ax;\n\n" +
    "import static io.github.eschizoid.telescope.Telescope.*;\n" +
    "import io.github.eschizoid.telescope.conversion.*;\n" +
    "import java.math.*;\n" +
    "import java.time.*;\n" +
    "import java.util.*;\n\n";

  private static final Set<String> PRIMITIVES = Set.of(
    "int",
    "long",
    "double",
    "float",
    "short",
    "byte",
    "char",
    "boolean"
  );

  private record Pair(int index, String source, String target) {}

  private static List<Pair> pairs() {
    final var pairs = new ArrayList<Pair>();
    for (final var source : FromAgainstByNameTest.SOURCES.keySet()) {
      if (PRIMITIVES.contains(source)) continue;
      for (final var target : FromAgainstByNameTest.TARGETS) {
        if (!source.equals(target)) pairs.add(new Pair(pairs.size(), source, target));
      }
    }
    return pairs;
  }

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("ax." + name, HEAD + text);
  }

  /**
   * The classes of pair {@code p}: the sent record, the record map makes, the held bean, both
   * mappers.
   */
  private static List<JavaFileObject> sourcesOf(final Pair p) {
    final var i = p.index();
    final var files = new ArrayList<JavaFileObject>();
    files.add(
      source(
        "P" + i,
        "record S" +
          i +
          "(" +
          p.source() +
          " v) {}\n\nrecord T" +
          i +
          "(" +
          p.target() +
          " v) {}\n\npublic final class P" +
          i +
          " {}\n"
      )
    );
    files.add(
      source(
        "H" + i,
        "public class H" +
          i +
          " {\n  private " +
          p.target() +
          " v;\n  public " +
          p.target() +
          " getV() { return v; }\n  public void setV(final " +
          p.target() +
          " v) { this.v = v; }\n}\n"
      )
    );
    final var maps = new StringBuilder();
    final var applies = new StringBuilder();
    for (final var value : FromAgainstByNameTest.SOURCES.get(p.source())) {
      maps.append("    out.append(Shown.of(() -> M.map(new S").append(i).append("(").append(value).append(")).v()))");
      maps.append(".append(\" ; \");\n");
      applies
        .append("    out.append(Shown.of(() -> { final var h = new H")
        .append(i)
        .append("(); U.replace(h, new S")
        .append(i)
        .append("(")
        .append(value)
        .append(")); return h.getV(); })).append(\" ; \");\n");
    }
    files.add(
      source(
        "MM" + i,
        "public interface MM" +
          i +
          " {\n  Mapper<S" +
          i +
          ", T" +
          i +
          "> M = map(S" +
          i +
          ".class).to(T" +
          i +
          ".class);\n\n  static String run() {\n    final var out = new StringBuilder();\n" +
          maps +
          "    return out.toString();\n  }\n}\n"
      )
    );
    files.add(
      source(
        "MA" + i,
        "public interface MA" +
          i +
          " {\n  Updater<S" +
          i +
          ", H" +
          i +
          "> U = apply(S" +
          i +
          ".class).to(H" +
          i +
          ".class);\n\n  static String run() {\n    final var out = new StringBuilder();\n" +
          applies +
          "    return out.toString();\n  }\n}\n"
      )
    );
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
            } catch (RefusedValueException e) {
              return "REFUSED!" + e.getMessage();
            } catch (Throwable e) {
              while (e.getCause() != null && !(e instanceof IllegalArgumentException) && !(e instanceof IllegalStateException)) {
                e = e.getCause();
              }
              return e.getClass().getSimpleName() + "!" + (e instanceof ClassCastException ? "cast" : e.getMessage());
            }
          }

          private static String show(final Object o) {
            if (o == null) return "null";
            if (o instanceof Object[] a) return "arr" + Arrays.toString(a);
            if (o instanceof Collection<?> c) {
              final var shown = new ArrayList<String>();
              for (final var e : c) shown.add(e == null ? "null" : e.getClass().getSimpleName() + ":" + e);
              if (o instanceof Set && !(o instanceof SortedSet)) Collections.sort(shown);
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

  private static final Pattern MAPPER_FILE = Pattern.compile("(M[MA]\\d+)(_[MU])?\\.java$");

  @Test
  @DisplayName("apply converts a property as map converts one of its name, or both refuse, on both paths")
  void applyAgainstMap() {
    final var pairs = pairs();
    final var failures = new ArrayList<String>();
    for (var from = 0; from < pairs.size(); from += BATCH) {
      check(pairs.subList(from, Math.min(pairs.size(), from + BATCH)), failures);
    }
    assertTrue(
      failures.isEmpty(),
      () ->
        failures.size() + " pairs disagree:\n" + String.join("\n", failures.subList(0, Math.min(30, failures.size())))
    );
  }

  /** The elements a shown collection holds, in order of their text, whatever its kind. */
  private static List<String> elements(final String shown) {
    final var open = shown.indexOf('[');
    if (open < 0 || !shown.endsWith("]")) return List.of(shown);
    final var each = new ArrayList<>(List.of(shown.substring(open + 1, shown.length() - 1).split(", ")));
    each.sort(null);
    return each;
  }

  /** How many pairs one compilation holds. */
  private static final int BATCH = 130;

  private static void check(final List<Pair> pairs, final List<String> failures) {
    final var plain = ProcessorHarness.compileFully(List.of(), List.of("-Xmaxerrs", "100000"), model(pairs, Set.of()));
    assertTrue(plain.success(), () -> "compiles without the processor: " + plain.errorMessages());
    final var runtime = ApplyColumns.loader(plain);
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
        final var message =
          (matched.group(2) == null ? "" : "GENERATED CODE: ") +
          diagnostic.getMessage(Locale.ROOT).replace("\n  ", "\n");
        refusedAtCompile.merge(matched.group(1), message, (x, y) -> x);
        left.add(matched.group(1));
      }
    }
    final var lastErrors = unbuilt;
    assertTrue(generated != null, () -> "compiles with the processor: " + lastErrors);
    for (final var p : pairs) {
      final var i = p.index();
      final var pair = p.source() + " -> " + p.target();
      final var mapped = ApplyColumns.run(runtime, "ax.MM" + i, "run").split(" ; ");
      final var applied = ApplyColumns.run(runtime, "ax.MA" + i, "run");
      final var atCompile = refusedAtCompile.get("MA" + i);
      final var builtRefused = applied.startsWith("IllegalStateException!MA" + i + ".U ");
      if (atCompile != null) {
        if (!builtRefused || !applied.startsWith("IllegalStateException!" + atCompile + " ; ")) {
          failures.add(
            pair + ": refused by the processor as\n  " + atCompile + "\nwhile the runtime path gives\n  " + applied
          );
        }
      } else {
        final var fromGenerated = ApplyColumns.run(generated, "ax.MA" + i, "run");
        if (!fromGenerated.equals(applied)) {
          failures.add(
            pair + ": the generated path gives\n  " + fromGenerated + "\nand the runtime path\n  " + applied
          );
        }
      }
      // A value refused is no refusal of the mapper, though its reason says what the value is not.
      final var mapRefused = Pattern.compile("IllegalStateException!MM|Deep map|is not|no conversion")
        .matcher(
          String.join(
            " ; ",
            Arrays.stream(mapped)
              .filter(m -> !m.startsWith("ValueRefused!"))
              .toList()
          )
        )
        .find();
      if (builtRefused || mapRefused) {
        if (builtRefused != mapRefused && !(mapRefused && FromAgainstByNameTest.WIDER.contains(p.target()))) {
          failures.add(
            pair +
              ": apply " +
              (builtRefused ? "refuses" : "accepts") +
              "\n  " +
              applied +
              "\nwhere map gives\n  " +
              String.join(" ; ", mapped)
          );
        }
        continue;
      }
      final var values = FromAgainstByNameTest.SOURCES.get(p.source());
      final var each = applied.split(" ; ");
      for (var v = 0; v < values.size(); v++) {
        final var value = values.get(v);
        final var byApply = each[v];
        final var byMap = mapped[v];
        if (value.equals("null") && PRIMITIVES.contains(p.target())) {
          if (
            !(byApply.startsWith("REFUSED!") && byApply.endsWith(" could not change the H" + i + ": v is missing")) ||
            !byMap.startsWith("ValueRefused!MM") ||
            !byMap.contains(": v is missing")
          ) failures.add(pair + " " + value + ": replace writes\n  " + byApply + "\nwhere map gives\n  " + byMap);
          continue;
        }
        // Where map fails on a value, even with an error of its own, apply refuses the value.
        final var mapFailed =
          byMap.startsWith("IllegalArgumentException!") ||
          byMap.startsWith("ValueRefused!") ||
          byMap.startsWith("REFUSED!") ||
          byMap.startsWith("NullPointerException!");
        // Where nothing is held, a container is made as the class its declared type is rebuilt as.
        if (p.target().equals("Collection<String>") && elements(byApply).equals(elements(byMap))) continue;
        if (mapFailed) {
          if (!(byApply.startsWith("REFUSED!") && byApply.contains(": v is "))) failures.add(
            pair + " " + value + ": map refuses\n  " + byMap + "\nwhile apply gives\n  " + byApply
          );
          // The updater's name, which may hold the pair's number, leads the refusal; the value is
          // not in it.
          else if (
            value.length() > 3 && byApply.substring(byApply.indexOf(": ") + 2).contains(value.replace("\"", ""))
          ) failures.add(pair + " " + value + ": apply repeats the value\n  " + byApply);
          continue;
        }
        if (!byApply.equals(byMap)) failures.add(
          pair + " " + value + ": apply gives\n  " + byApply + "\nwhere map gives\n  " + byMap
        );
      }
    }
  }
}

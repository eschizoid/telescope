package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.answer;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every word that reads through steps, with the target property named as the first, a middle or the
 * last step, over records and over beans.
 *
 * <p>A word filling a property takes nothing from the source property of its name, whatever that
 * property holds. The older form paired a path's first property with its namesake still, so no
 * corpus cell wrote a path whose first step shares the target's name with another type, and a chain
 * that does was refused by the processor alone.
 */
class ChainNamesakeStepsTest {

  /** One class of a cell: its name and its properties, each {@code "Type name"}. */
  private record Type(String name, String... properties) {}

  /**
   * One cell: its name, its classes, the words of chain {@code M.R} from {@code S} to {@code T}
   * with {@code $T::who}-style references, the extra fields of {@code M}, the source written as
   * calls of each class's {@code of}, and what the chain owes.
   */
  private record Cell(String name, List<Type> types, String words, String extra, String sample, String owed) {}

  private static final List<Cell> CELLS = List.of(
    new Cell(
      "the first step named as the target property",
      List.of(new Type("S", "A who"), new Type("A", "String city"), new Type("T", "String who")),
      ".set(T::@who).from(S::@who, A::@city)",
      "",
      "S.of(A.of(\"c\"))",
      "T[who=c]"
    ),
    new Cell(
      "the first of three steps named as the target property",
      List.of(new Type("S", "A who"), new Type("A", "B b"), new Type("B", "String city"), new Type("T", "String who")),
      ".set(T::@who).from(S::@who, A::@b, B::@city)",
      "",
      "S.of(A.of(B.of(\"c\")))",
      "T[who=c]"
    ),
    new Cell(
      "a middle step named as the target property",
      List.of(new Type("S", "A a"), new Type("A", "B who"), new Type("B", "String city"), new Type("T", "String who")),
      ".set(T::@who).from(S::@a, A::@who, B::@city)",
      "",
      "S.of(A.of(B.of(\"c\")))",
      "T[who=c]"
    ),
    new Cell(
      "the last step named as the target property, the source holding a namesake of another type",
      List.of(new Type("S", "A a", "Integer who"), new Type("A", "String who"), new Type("T", "String who")),
      ".set(T::@who).from(S::@a, A::@who)",
      "",
      "S.of(A.of(\"c\"), 7)",
      "T[who=c]"
    ),
    new Cell(
      "the first step named as the target property, falling back where it gives null",
      List.of(new Type("S", "A who"), new Type("A", "String city"), new Type("T", "String who")),
      ".set(T::@who).from(S::@who, A::@city).orElse(\"x\")",
      "",
      "S.of(null)",
      "T[who=x]"
    ),
    new Cell(
      "the first step named as the target property, then a method of another class",
      List.of(new Type("S", "A who"), new Type("A", "String city"), new Type("T", "String who")),
      ".set(T::@who).from(S::@who, A::@city, F::up)",
      "",
      "S.of(A.of(\"c\"))",
      "T[who=C]"
    ),
    new Cell(
      "the one step named as the target property, through a named mapper",
      List.of(
        new Type("S", "Ad who"),
        new Type("Ad", "String c"),
        new Type("T", "AdD who"),
        new Type("AdD", "String c")
      ),
      ".set(T::@who).from(S::@who, UP)",
      "  Mapper<Ad, AdD> UP = map(Ad.class).to(AdD.class).set(AdD::@c).from(Ad::@c, F::up);\n",
      "S.of(Ad.of(\"c\"))",
      "T[who=AdD[c=C]]"
    ),
    new Cell(
      "a collection named on both sides, each element through a named mapper",
      List.of(
        new Type("S", "java.util.List<Ad> who"),
        new Type("Ad", "String c"),
        new Type("T", "java.util.List<AdD> who"),
        new Type("AdD", "String c")
      ),
      ".each(T::@who, UP)",
      "  Mapper<Ad, AdD> UP = map(Ad.class).to(AdD.class).set(AdD::@c).from(Ad::@c, F::up);\n",
      "S.of(java.util.List.of(Ad.of(\"c\")))",
      "T[who=[AdD[c=C]]]"
    )
  );

  /** {@code type} as a record, or as a bean with a getter and a setter per property. */
  private static String declared(final Type type, final boolean bean) {
    final var parameters = new ArrayList<String>();
    final var names = new ArrayList<String>();
    for (final var property : type.properties()) {
      parameters.add("final " + property);
      names.add(property.substring(property.lastIndexOf(' ') + 1));
    }
    if (!bean) {
      return (
        "public record " +
        type.name() +
        "(" +
        String.join(", ", type.properties()) +
        ") {\n  public static " +
        type.name() +
        " of(" +
        String.join(", ", parameters) +
        ") { return new " +
        type.name() +
        "(" +
        String.join(", ", names) +
        "); }\n}\n"
      );
    }
    final var out = new StringBuilder("public class " + type.name() + " {\n");
    final var shown = new ArrayList<String>();
    final var sets = new StringBuilder();
    for (var i = 0; i < names.size(); i++) {
      final var property = type.properties()[i];
      final var javaType = property.substring(0, property.lastIndexOf(' '));
      final var name = names.get(i);
      final var capital = Character.toUpperCase(name.charAt(0)) + name.substring(1);
      out.append("  private ").append(javaType).append(' ').append(name).append(";\n");
      out.append("  public ").append(javaType).append(" get").append(capital).append("() { return ").append(name);
      out.append("; }\n  public void set").append(capital).append("(final ").append(javaType).append(" v) { ");
      out.append(name).append(" = v; }\n");
      shown.add("\"" + name + "=\" + " + name);
      sets.append(" o.set").append(capital).append('(').append(name).append(");");
    }
    return out
      .append("  public static ")
      .append(type.name())
      .append(" of(")
      .append(String.join(", ", parameters))
      .append(") { final var o = new ")
      .append(type.name())
      .append("();")
      .append(sets)
      .append(" return o; }\n  public String toString() { return \"")
      .append(type.name())
      .append("[\" + ")
      .append(String.join(" + \", \" + ", shown))
      .append(" + \"]\"; }\n}\n")
      .toString();
  }

  /** {@code words} with each {@code ::@name} written as its record accessor or bean getter. */
  private static String accessors(final String words, final boolean bean) {
    final var out = new StringBuilder();
    var at = 0;
    for (var i = words.indexOf("::@"); i >= 0; i = words.indexOf("::@", at)) {
      out.append(words, at, i).append("::");
      var end = i + 3;
      while (end < words.length() && Character.isJavaIdentifierPart(words.charAt(end))) end++;
      final var name = words.substring(i + 3, end);
      out.append(bean ? "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1) : name);
      at = end;
    }
    return out.append(words.substring(at)).toString();
  }

  @Test
  @DisplayName("a word reading through steps named as the target property maps on both paths, records and beans")
  void namesakeStepsMapOnBothPaths() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var cell : CELLS) {
      for (final var bean : List.of(false, true)) {
        final var files = new ArrayList<String>();
        for (final var type : cell.types()) {
          files.add("$." + type.name());
          files.add(declared(type, bean));
        }
        files.add("$.F");
        files.add("public class F { public static String up(final String s) { return s.toUpperCase(); } }");
        final var holder = holder(
          "M",
          accessors(cell.extra(), bean),
          "  Mapper<S, T> R = map(S.class).to(T.class)" + accessors(cell.words(), bean) + ";\n"
        );
        final var q = PACKAGE + ".cns" + index++;
        final var answers = bothColumns(q, join(files.toArray(String[]::new), holder), (classes, column) -> {
          final var sample = new SampleReader(classes, column).read(cell.sample());
          return answer(classes, column + ".M", "R", sample);
        });
        final var form = bean ? "beans" : "records";
        if (!answers.equals(List.of(cell.owed(), cell.owed()))) {
          failures.add(cell.name() + ", " + form + ": owed " + cell.owed() + ", generated and runtime gave " + answers);
        }
      }
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " cell(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * Builds a sample written as nested {@code X.of(...)} calls, string literals, integers, {@code
   * null} and {@code java.util.List.of(...)}, from the classes of one column.
   */
  private record SampleReader(java.util.Map<String, Class<?>> classes, String q) {
    /** The arguments {@code text} lists, split at each comma outside parentheses and quotes. */
    private static List<String> arguments(final String text) {
      final var out = new ArrayList<String>();
      var depth = 0;
      var quoted = false;
      var from = 0;
      for (var i = 0; i < text.length(); i++) {
        final var c = text.charAt(i);
        if (c == '"' && (i == 0 || text.charAt(i - 1) != '\\')) quoted = !quoted;
        else if (!quoted && c == '(') depth++;
        else if (!quoted && c == ')') depth--;
        else if (!quoted && c == ',' && depth == 0) {
          out.add(text.substring(from, i));
          from = i + 1;
        }
      }
      if (!text.substring(from).isBlank()) out.add(text.substring(from));
      return out;
    }

    Object read(final String text) throws ReflectiveOperationException {
      final var t = text.strip();
      if (t.equals("null")) return null;
      if (t.startsWith("\"")) return t.substring(1, t.length() - 1);
      if (Character.isDigit(t.charAt(0))) return Integer.valueOf(t);
      final var open = t.indexOf('(');
      final var callee = t.substring(0, open);
      final var arguments = new ArrayList<Object>();
      for (final var argument : arguments(t.substring(open + 1, t.length() - 1))) {
        arguments.add(read(argument));
      }
      if (callee.equals("java.util.List.of")) return List.copyOf(arguments);
      final var type = classes.get(q + "." + callee.substring(0, callee.indexOf('.')));
      for (final var method : type.getMethods()) {
        if (method.getName().equals("of") && method.getParameterCount() == arguments.size()) {
          return method.invoke(null, arguments.toArray());
        }
      }
      throw new NoSuchMethodException(callee);
    }
  }
}

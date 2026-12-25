package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A mapper from a class to itself that a word names is run on both paths, as any named mapper is:
 * {@code from(step, NAME)}, with {@code orElse}, {@code from(NAME)} and {@code each} over a list, a
 * set and a map's values, for a record, a bean and a value of the bean's subclass, in {@code map}
 * and in {@code apply}.
 */
class NamedSameClassMapperTest {

  /**
   * One chain: its name, the class its property holds, the property's type, the words, the value
   * sent.
   */
  private record Shape(String name, String held, String type, String words, String value, boolean apply) {}

  private static final String RECORD = "XR";
  private static final String BEAN = "XB";

  private static List<Shape> shapes() {
    final var out = new ArrayList<Shape>();
    for (final var kind : List.of("Rec", "Bean", "Sub")) {
      final var held = kind.equals("Rec") ? RECORD : BEAN;
      final var one = kind.equals("Rec")
        ? "new %1$sXR(\"real\", \"b\")"
        : kind.equals("Bean")
          ? "new %1$sXB(\"real\", \"b\")"
          : "new %1$sXS(\"real\", \"b\")";
      out.add(new Shape(kind + "Step", held, "%1$s" + held, ".set(%1$sT::v).from(%1$sS::v, %1$sM.ANON)", one, false));
      out.add(
        new Shape(
          kind + "Else",
          held,
          "%1$s" + held,
          ".set(%1$sT::v).from(%1$sS::v, %1$sM.ANON).orElse(" + one.replace("real", "fallback") + ")",
          one,
          false
        )
      );
      out.add(
        new Shape(
          kind + "List",
          held,
          "java.util.List<%1$s" + held + ">",
          ".each(%1$sT::v, %1$sM.ANON)",
          "java.util.List.of(" + one + ")",
          false
        )
      );
      out.add(
        new Shape(
          kind + "Set",
          held,
          "java.util.Set<%1$s" + held + ">",
          ".each(%1$sT::v, %1$sM.ANON)",
          "java.util.Set.of(" + one + ")",
          false
        )
      );
      out.add(
        new Shape(
          kind + "Map",
          held,
          "java.util.Map<String, %1$s" + held + ">",
          ".each(%1$sT::v, %1$sM.ANON)",
          "java.util.Map.of(\"k\", " + one + ")",
          false
        )
      );
      out.add(
        new Shape(kind + "Apply", held, "%1$s" + held, ".set(%1$sB::getV).from(%1$sS::v, %1$sM.ANON)", one, true)
      );
    }
    return out;
  }

  /** The classes of {@code shape}, led by its name. */
  private static List<String> files(final Shape shape) {
    final var p = shape.name();
    final var type = shape.type().formatted(p);
    final var files = new ArrayList<>(
      List.of(
        "$." + p + "XR",
        "public record " + p + "XR(String a, String b) {}",
        "$." + p + "XB",
        (
          "public class %1$sXB { private String a, b; public %1$sXB() {} public %1$sXB(String a, String b) { this.a = a;" +
          " this.b = b; } public String getA() { return a; } public void setA(String v) { a = v; } public String" +
          " getB() { return b; } public void setB(String v) { b = v; } public String toString() { return" +
          " getClass().getSimpleName() + \"[\" + a + \",\" + b + \"]\"; } }"
        ).formatted(p),
        "$." + p + "XS",
        (
          "public class %1$sXS extends %1$sXB { public %1$sXS() {} public %1$sXS(String a, String b) { super(a, b); } }"
        ).formatted(p),
        "$." + p + "S",
        "public record " + p + "S(" + type + " v) {}",
        "$." + p + "T",
        "public record " + p + "T(" + type + " v) {}",
        "$." + p + "B",
        (
          "public class %1$sB { private " +
          type +
          " v; public " +
          type +
          " getV() { return v; } public void setV(" +
          type +
          " x) { v = x; } public String toString() { return \"B[\" + v + \"]\"; } }"
        ).formatted(p)
      )
    );
    final var anon = shape.held().equals(RECORD)
      ? "map(%1$sXR.class).to(%1$sXR.class).set(%1$sXR::a).to(\"***\")"
      : "map(%1$sXB.class).to(%1$sXB.class).set(%1$sXB::getA).to(\"***\")";
    final var chain = shape.apply()
      ? "  Updater<%1$sS, %1$sB> R = apply(%1$sS.class).to(%1$sB.class)" + shape.words() + ";\n"
      : "  Mapper<%1$sS, %1$sT> R = map(%1$sS.class).to(%1$sT.class)" + shape.words() + ";\n";
    files.add("$." + p + "M");
    files.add(
      (
        "import static io.github.eschizoid.telescope.Telescope.apply;\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\nimport io.github.eschizoid.telescope.conversion.Updater;\n" +
        "public interface %1$sM {\n  Mapper<%1$s" +
        shape.held() +
        ", %1$s" +
        shape.held() +
        "> ANON = " +
        anon +
        ";\n" +
        chain +
        "}\n"
      ).formatted(p)
    );
    files.add("$." + p + "Run");
    files.add(
      (
        "public class %1$sRun {\n  public static String run() {\n    final var s = new %1$sS(" +
        shape.value().formatted(p) +
        ");\n" +
        (shape.apply()
          ? "    final var b = new %1$sB();\n    %1$sM.R.replace(b, s);\n    return String.valueOf(b);\n"
          : "    return String.valueOf(%1$sM.R.map(s));\n") +
        "  }\n}\n"
      ).formatted(p)
    );
    return files;
  }

  @Test
  @DisplayName(
    "a mapper from a class to itself a word names runs on both paths: from a step, with orElse, each over a list, a" +
      " set and a map's values, a record, a bean and a subclass's value, in map and in apply"
  )
  void aNamedMapperOfOneClassRuns() throws ReflectiveOperationException {
    final var all = new ArrayList<String>();
    for (final var shape : shapes()) all.addAll(files(shape));
    final var answers = bothColumns(PACKAGE + ".nsc", all.toArray(String[]::new), (classes, q) -> {
      final var out = new StringBuilder();
      for (final var shape : shapes()) {
        final var run = classes.get(q + "." + shape.name() + "Run").getMethod("run");
        String answer;
        try {
          answer = String.valueOf(run.invoke(null));
        } catch (final ReflectiveOperationException e) {
          answer = "refused: " + e.getCause();
        }
        out.append(shape.name()).append(": ").append(answer.replace(shape.name(), "")).append('\n');
      }
      return out.toString();
    });
    final var owed = new StringBuilder();
    for (final var shape : shapes()) {
      final var anon = shape.held().equals(RECORD) ? "XR[a=***, b=b]" : "XB[***,b]";
      final var held = switch (shape.name().replaceAll("^(Rec|Bean|Sub)", "")) {
        case "List", "Set" -> "[" + anon + "]";
        case "Map" -> "{k=" + anon + "}";
        default -> anon;
      };
      owed
        .append(shape.name())
        .append(": ")
        .append(shape.apply() ? "B[" + held + "]" : "T[v=" + held + "]")
        .append('\n');
    }
    assertEquals(List.of(owed.toString(), owed.toString()), answers);
  }

  @Test
  @DisplayName(
    "each from a container of a subclass into a container of its superclass runs the superclass's mapper on each" +
      " element, on both paths"
  )
  void eachFromASubclassIntoItsSuperclass() throws ReflectiveOperationException {
    final var files = new ArrayList<String>(
      List.of(
        "$.P",
        "public class P { private String a; public String getA() { return a; } public void setA(String v) { a = v; }" +
          " public String toString() { return getClass().getSimpleName() + a; } }",
        "$.Q",
        "public class Q extends P {}"
      )
    );
    final var shapes = List.of(
      List.of("L", "java.util.List<Q>", "java.util.List<P>", "java.util.List.of(q)"),
      List.of("St", "java.util.Set<Q>", "java.util.Set<P>", "java.util.Set.of(q)"),
      List.of("Mp", "java.util.Map<String, Q>", "java.util.Map<String, P>", "java.util.Map.of(\"k\", q)")
    );
    final var mappers = new StringBuilder(
      "  Mapper<P, P> PP = map(P.class).to(P.class).set(P::getA).from(P::getA, String::toUpperCase);\n"
    );
    final var runs = new StringBuilder();
    for (final var shape : shapes) {
      final var p = shape.get(0);
      files.addAll(
        List.of(
          "$." + p + "S",
          "public record " + p + "S(" + shape.get(1) + " one) {}",
          "$." + p + "T",
          "public record " + p + "T(" + shape.get(2) + " one) {}"
        )
      );
      mappers
        .append("  Mapper<")
        .append(p)
        .append("S, ")
        .append(p)
        .append("T> ")
        .append(p)
        .append(" = map(")
        .append(p)
        .append("S.class).to(")
        .append(p)
        .append("T.class).each(")
        .append(p)
        .append("T::one, PP);\n");
      runs
        .append("    out.append(M.")
        .append(p)
        .append(".map(new ")
        .append(p)
        .append("S(")
        .append(shape.get(3))
        .append("))).append(' ');\n");
    }
    files.addAll(
      List.of(
        "$.M",
        "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n" +
          mappers +
          "}\n",
        "$.Run",
        "public class Run {\n  public static String run() {\n    final var q = new Q(); q.setA(\"a\");\n" +
          "    final var out = new StringBuilder();\n" +
          runs +
          "    return out.toString().strip();\n  }\n}\n"
      )
    );
    final var answers = bothColumns(PACKAGE + ".nsw", files.toArray(String[]::new), (classes, q) ->
      String.valueOf(classes.get(q + ".Run").getMethod("run").invoke(null))
    );
    final var owed = "LT[one=[PA]] StT[one=[PA]] MpT[one={k=PA}]";
    assertEquals(List.of(owed, owed), answers);
  }
}

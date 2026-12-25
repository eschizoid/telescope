package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Chains the law machine of {@code docs/laws.md} broke, each compiled with no processor and with
 * the telescope processor and held to one answer on both paths.
 */
class MapLawFindsTest {

  private static final String HEAD =
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "import java.util.*;\n\n";

  private static String both(final ApplyColumns columns, final String type) {
    final var runtime = ApplyColumns.run(columns.runtime, type, "run");
    final var generated = ApplyColumns.run(columns.generated, type, "run");
    assertEquals(runtime, generated, "the runtime path and the generated code agree");
    return runtime;
  }

  @Test
  @DisplayName("a chain asking a bean and filling a set from a list of one name generates code that compiles")
  void aBeanBesideAListFillingASet() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source("u.S", "package u;\n\nimport java.util.List;\n\npublic record S(List<String> tags) {}\n"),
      ProcessorHarness.source(
        "u.T",
        "package u;\n\nimport java.util.Set;\n\npublic record T(Set<String> tags, String label) {}\n"
      ),
      ProcessorHarness.source(
        "u.Labels",
        "package u;\n\npublic class Labels {\n  public String label(final S s) { return \"L\" + s.tags().size(); }\n}\n"
      ),
      ProcessorHarness.source(
        "u.Mappers",
        "package u;\n\n" +
          HEAD +
          "public interface Mappers {\n" +
          "  Mapper<S, T> MAP = map(S.class).to(T.class).set(T::label).using(Labels::label);\n\n" +
          "  static String run() {\n" +
          "    final var t = MAP.with(new Labels()).map(new S(List.of(\"b\", \"a\", \"b\")));\n" +
          "    return new TreeSet<>(t.tags()) + \" \" + t.label();\n" +
          "  }\n" +
          "}\n"
      )
    );
    assertEquals("[a, b] L3", both(columns, "u.Mappers"));
  }

  @Test
  @DisplayName("two chains of one class and field name in two packages, one with a lambda, compile and run apart")
  void oneNameInTwoPackages() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source("a.S", "package a;\n\npublic record S(String first, String last) {}\n"),
      ProcessorHarness.source("a.T", "package a;\n\npublic record T(String name) {}\n"),
      ProcessorHarness.source(
        "a.M",
        "package a;\n\n" +
          HEAD +
          "public interface M {\n" +
          "  Mapper<S, T> MAP = map(S.class).to(T.class).set(T::name).from(s -> s.first() + \" \" + s.last());\n\n" +
          "  static String run() {\n" +
          "    return MAP.map(new S(\"Ada\", \"Lovelace\")).name() + \" \" + b.M.MAP.map(new b.S(\"Bo\")).name();\n" +
          "  }\n" +
          "}\n"
      ),
      ProcessorHarness.source("b.S", "package b;\n\npublic record S(String name) {}\n"),
      ProcessorHarness.source("b.T", "package b;\n\npublic record T(String name) {}\n"),
      ProcessorHarness.source(
        "b.M",
        "package b;\n\n" + HEAD + "public interface M {\n  Mapper<S, T> MAP = map(S.class).to(T.class);\n}\n"
      )
    );
    assertEquals("Ada Lovelace Bo", both(columns, "a.M"));
  }

  @Test
  @DisplayName(
    "of two refusals in one value both paths name the same: properties of one name first, then those words fill," +
      " each in the order the target declares them"
  )
  void twoRefusalsNameTheSameProperty() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source("o.S", "package o;\n\npublic record S(String x, String b, String z) {}\n"),
      ProcessorHarness.source("o.T", "package o;\n\npublic record T(Integer a, Integer b, Integer c) {}\n"),
      ProcessorHarness.source(
        "o.V",
        "package o;\n\npublic class V {\n" +
          "  private Integer a; private Integer b; private Integer c;\n" +
          "  public Integer getA() { return a; } public void setA(final Integer v) { a = v; }\n" +
          "  public Integer getB() { return b; } public void setB(final Integer v) { b = v; }\n" +
          "  public Integer getC() { return c; } public void setC(final Integer v) { c = v; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "o.Mappers",
        "package o;\n\n" +
          HEAD +
          "public interface Mappers {\n" +
          "  Mapper<S, T> RECORD = map(S.class).to(T.class).set(T::c).from(S::z).set(T::a).from(S::x);\n" +
          "  Mapper<S, V> BEAN = map(S.class).to(V.class).set(V::getC).from(S::z).set(V::getA).from(S::x);\n\n" +
          "  static String refused(final Mapper<S, ?> mapper, final S s) {\n" +
          "    try {\n" +
          "      return String.valueOf(mapper.map(s));\n" +
          "    } catch (final RuntimeException e) {\n" +
          "      return e.getMessage();\n" +
          "    }\n" +
          "  }\n\n" +
          "  static String run() {\n" +
          "    return refused(RECORD, new S(\"x1\", \"b1\", \"z1\")) + \" | \" + refused(RECORD, new S(\"x1\", \"7\", \"z1\"))" +
          " + \" | \" + refused(BEAN, new S(\"x1\", \"b1\", \"z1\")) + \" | \" + refused(BEAN, new S(\"x1\", \"7\", \"z1\"));\n" +
          "  }\n" +
          "}\n"
      )
    );
    assertEquals(
      "'b' got \"b1\", not an Integer | 'a' got \"x1\", not an Integer" +
        " | 'b' got \"b1\", not an Integer | 'a' got \"x1\", not an Integer",
      both(columns, "o.Mappers")
    );
  }
}

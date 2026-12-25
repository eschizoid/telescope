package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import javax.tools.JavaFileObject;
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
  @DisplayName(
    "a chain asking a bean beside containers whose elements convert, nested ones included, generates code that compiles"
  )
  void aBeanBesideConvertedContainers() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source(
        "w.S",
        "package w;\n\nimport java.util.*;\n\n" +
          "public record S(List<String> tags, List<List<String>> rows, Map<String, List<String>> byKey) {}\n"
      ),
      ProcessorHarness.source(
        "w.T",
        "package w;\n\nimport java.util.*;\n\n" +
          "public record T(Set<Integer> tags, List<List<Integer>> rows, Map<String, List<Integer>> byKey, String label) {}\n"
      ),
      ProcessorHarness.source(
        "w.Labels",
        "package w;\n\npublic class Labels {\n  public String label(final S s) { return \"L\"; }\n}\n"
      ),
      ProcessorHarness.source(
        "w.Mappers",
        "package w;\n\n" +
          HEAD +
          "public interface Mappers {\n" +
          "  Mapper<S, T> MAP = map(S.class).to(T.class).set(T::label).using(Labels::label);\n\n" +
          "  static String run() {\n" +
          "    final var t = MAP.with(new Labels()).map(new S(List.of(\"2\", \"1\"), List.of(List.of(\"3\")), Map.of(\"k\", List.of(\"4\"))));\n" +
          "    return new TreeSet<>(t.tags()) + \" \" + t.rows() + \" \" + t.byKey() + \" \" + t.label();\n" +
          "  }\n" +
          "}\n"
      )
    );
    assertEquals("[1, 2] [[3]] {k=[4]} L", both(columns, "w.Mappers"));
  }

  @Test
  @DisplayName("two chains of one class and field name in two packages, each asking a bean of its own, get their own")
  void ownBeansInTwoPackages() {
    final var files = new ArrayList<JavaFileObject>();
    for (final var pkg : List.of("p", "q")) {
      files.add(ProcessorHarness.source(pkg + ".S", "package " + pkg + ";\n\npublic record S(String name) {}\n"));
      files.add(
        ProcessorHarness.source(pkg + ".T", "package " + pkg + ";\n\npublic record T(String name, String label) {}\n")
      );
      files.add(
        ProcessorHarness.source(
          pkg + ".Labels",
          "package " +
            pkg +
            ";\n\npublic class Labels {\n  public String label(final S s) { return \"" +
            pkg +
            "\"; }\n}\n"
        )
      );
      files.add(
        ProcessorHarness.source(
          pkg + ".M",
          "package " +
            pkg +
            ";\n\n" +
            HEAD +
            "public interface M {\n" +
            "  Mapper<S, T> ITEM = map(S.class).to(T.class).set(T::label).using(Labels::label);\n\n" +
            "  static String run() {\n" +
            "    return ITEM.with(new Labels()).map(new S(\"n\")).label();\n" +
            "  }\n" +
            "}\n"
        )
      );
    }
    final var columns = new ApplyColumns(files.toArray(JavaFileObject[]::new));
    assertEquals("p q", both(columns, "p.M") + " " + both(columns, "q.M"));
  }

  @Test
  @DisplayName("of two refusals into a bean built by a constructor, both paths name the first property it declares")
  void twoRefusalsIntoAConstructor() {
    final var columns = new ApplyColumns(
      List.of("-parameters"),
      ProcessorHarness.source("c.S", "package c;\n\npublic record S(String x, String y) {}\n"),
      ProcessorHarness.source(
        "c.T",
        "package c;\n\npublic class T {\n" +
          "  private final Integer a;\n  private final Integer b;\n" +
          "  public T(final Integer b, final Integer a) { this.a = a; this.b = b; }\n" +
          "  public Integer getA() { return a; }\n  public Integer getB() { return b; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "c.Mappers",
        "package c;\n\n" +
          HEAD +
          "public interface Mappers {\n" +
          "  Mapper<S, T> MAP = map(S.class).to(T.class).set(T::getA).from(S::x).set(T::getB).from(S::y);\n\n" +
          "  static String run() {\n" +
          "    try {\n      return String.valueOf(MAP.map(new S(\"x1\", \"y1\")));\n" +
          "    } catch (final RuntimeException e) {\n      return e.getMessage();\n    }\n" +
          "  }\n" +
          "}\n"
      )
    );
    assertEquals(
      "'a' got \"x1\", not an Integer\n    If a client sent this value, call check in place of map: it names the field in a 422",
      both(columns, "c.Mappers")
    );
  }

  @Test
  @DisplayName("of two refusals into a constructor, a @Bridge mapper names the same on both paths as before")
  void twoRefusalsIntoAConstructorByTheOlderForm() {
    final var columns = new ApplyColumns(
      List.of("-parameters"),
      ProcessorHarness.source("d.S", "package d;\n\npublic record S(String a, String b) {}\n"),
      ProcessorHarness.source(
        "d.T",
        "package d;\n\npublic class T {\n" +
          "  private final Integer a;\n  private final Integer b;\n" +
          "  public T(final Integer b, final Integer a) { this.a = a; this.b = b; }\n" +
          "  public Integer getA() { return a; }\n  public Integer getB() { return b; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "d.U",
        "package d;\n\npublic class U {\n" +
          "  private final Integer a;\n  private final Integer b;\n" +
          "  public U(final Integer b, final Integer a) { this.a = a; this.b = b; }\n" +
          "  public Integer getA() { return a; }\n  public Integer getB() { return b; }\n" +
          "}\n"
      ),
      ProcessorHarness.source(
        "d.Mappers",
        "package d;\n\n" +
          "import io.github.eschizoid.telescope.Telescope;\n" +
          "import io.github.eschizoid.telescope.annotations.Bridge;\n" +
          "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "import io.github.eschizoid.telescope.conversion.TwoWayMapper;\n" +
          "import java.util.function.Supplier;\n\n" +
          "public final class Mappers {\n" +
          "  @Bridge public static final Mapper<S, T> FORWARD = Telescope.mapperForward(S.class, T.class);\n" +
          "  @Bridge public static final TwoWayMapper<S, U> BOTH = Telescope.mapper(S.class, U.class);\n\n" +
          "  static String refused(final Supplier<?> run) {\n" +
          "    try {\n      return String.valueOf(run.get());\n" +
          "    } catch (final RuntimeException e) {\n      return e.getMessage();\n    }\n" +
          "  }\n\n" +
          "  public static String run() {\n" +
          "    final var s = new S(\"x1\", \"y1\");\n" +
          "    return refused(() -> FORWARD.map(s)) + \" | \" + refused(() -> BOTH.forward(s));\n" +
          "  }\n" +
          "}\n"
      )
    );
    assertEquals("'b' got \"y1\", not an Integer | 'b' got \"y1\", not an Integer", both(columns, "d.Mappers"));
  }

  @Test
  @DisplayName("a chain asking a bean and converting the value of an Optional of one name generates code that compiles")
  void aBeanBesideAnOptionalConverted() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source(
        "v.S",
        "package v;\n\nimport java.util.Optional;\n\npublic record S(Optional<Boolean> on) {}\n"
      ),
      ProcessorHarness.source(
        "v.T",
        "package v;\n\nimport java.util.Optional;\n\npublic record T(Optional<String> on, String label) {}\n"
      ),
      ProcessorHarness.source(
        "v.Labels",
        "package v;\n\npublic class Labels {\n  public String label(final S s) { return \"L\"; }\n}\n"
      ),
      ProcessorHarness.source(
        "v.Mappers",
        "package v;\n\n" +
          HEAD +
          "public interface Mappers {\n" +
          "  Mapper<S, T> MAP = map(S.class).to(T.class).set(T::label).using(Labels::label);\n\n" +
          "  static String run() {\n" +
          "    final var t = MAP.with(new Labels()).map(new S(Optional.of(true)));\n" +
          "    return t.on() + \" \" + t.label();\n" +
          "  }\n" +
          "}\n"
      )
    );
    assertEquals("Optional[true] L", both(columns, "v.Mappers"));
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
      "'b' got \"b1\", not an Integer\n    If a client sent this value, call check in place of map: it names the field in a 422 | 'a' got \"x1\", not an Integer\n    If a client sent this value, call check in place of map: it names the field in a 422" +
        " | 'b' got \"b1\", not an Integer\n    If a client sent this value, call check in place of map: it names the field in a 422 | 'a' got \"x1\", not an Integer\n    If a client sent this value, call check in place of map: it names the field in a 422",
      both(columns, "o.Mappers")
    );
  }
}

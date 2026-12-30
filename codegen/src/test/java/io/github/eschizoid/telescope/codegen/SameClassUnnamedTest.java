package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A class held by both sides of a chain's pair, which another mapper of the module maps to itself,
 * is not copied as it is in silence: the processor refuses the chain until a word names the mapper
 * or copies the property, as for a pair of two classes another mapper maps.
 */
class SameClassUnnamedTest {

  private static final String ANON = "  Mapper<XR, XR> ANON = map(XR.class).to(XR.class).set(XR::a).to(\"***\");\n";

  /**
   * The refusal of a chain {@code R} from {@code S(type v)} to {@code T(type v)} with {@code
   * words}, or {@code compiled}.
   */
  private static String refusal(final String q, final String type, final String words, final String... more) {
    return refusalOf(q, type, type, words, more);
  }

  /**
   * As {@link #refusal(String, String, String, String...)}, with {@code S} and {@code T} holding
   * two types.
   */
  private static String refusalOf(
    final String q,
    final String type,
    final String targetType,
    final String words,
    final String... more
  ) {
    final var files = new ArrayList<>(
      List.of(
        "$.XR",
        "public record XR(String a, String b) {}",
        "$.S",
        "public record S(" + type + " v) {}",
        "$.T",
        "public record T(" + targetType + " v) {}"
      )
    );
    files.addAll(List.of(more));
    files.add("$.M");
    files.add(
      "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "public interface M {\n" +
        ANON +
        "  Mapper<S, T> R = map(S.class).to(T.class)" +
        words +
        ";\n}\n"
    );
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sourcesOf(q, files.toArray(String[]::new))
    );
    return compiled.success()
      ? "compiled"
      : compiled.errors().getFirst().getMessage(Locale.ROOT).replace(q + ".", "").replace("\n  ", "\n");
  }

  @Test
  @DisplayName("a class mapped to itself and copied by name is refused with the word naming the mapper or copying it")
  void aClassMappedToItselfCopiedByNameIsRefused() {
    assertEquals(
      "M.R cannot choose how to fill S.v: both sides hold XR, and ANON maps XR to XR\n" +
        "\n" +
        "  WRITE  .set(T::v).from(S::v, ANON)\n" +
        "         through ANON\n" +
        "  OR     .set(T::v).from(S::v)\n" +
        "         the same XR, as it is",
      refusal(PACKAGE + ".scu1", "XR", "")
    );
    assertEquals(
      "M.R cannot choose how to fill S.v: both sides hold XR, and ANON maps XR to XR\n" +
        "\n" +
        "  WRITE  .each(T::v, ANON)\n" +
        "         through ANON\n" +
        "  OR     .set(T::v).from(S::v)\n" +
        "         the same XR, as it is",
      refusal(PACKAGE + ".scu2", "java.util.List<XR>", "")
    );
    assertEquals(
      "M.R cannot choose how to fill S.v: both sides hold XR, and ANON maps XR to XR\n" +
        "\n" +
        "  WRITE  .set(T::v).from(s -> s.v() == null ? null : s.v().map(ANON))\n" +
        "         through ANON\n" +
        "  OR     .set(T::v).from(S::v)\n" +
        "         the same XR, as it is",
      refusal(PACKAGE + ".scu3", "java.util.Optional<XR>", "")
    );
    assertEquals(
      "M.R cannot choose how to fill S.v: both sides hold XR, and ANON maps XR to XR\n" +
        "\n" +
        "  WRITE  …\n" +
        "         a lambda that converts its elements through ANON\n" +
        "  OR     .set(T::v).from(S::v)\n" +
        "         the same XR, as it is",
      refusal(PACKAGE + ".scu4", "java.util.List<java.util.List<XR>>", "")
    );
  }

  @Test
  @DisplayName("below the chain's own pair, the refusal says to name the mapper in a mapper of the pair holding it")
  void belowTheChainsPairTheMapperIsNamedWhereThePairIs() {
    assertEquals(
      "M.R cannot choose how to fill H.x: both sides hold XR, and ANON maps XR to XR\n" +
        "\n" +
        "  WRITE  …\n" +
        "         a mapper of the class that holds H.x, naming ANON or copying it as it is",
      refusalOf(
        PACKAGE + ".scu5",
        "H",
        "HD",
        "",
        "$.H",
        "public record H(XR x) {}",
        "$.HD",
        "public record HD(XR x) {}"
      )
    );
  }

  @Test
  @DisplayName("a word copying the property, or one naming the mapper, is accepted")
  void aWordCopyingOrNamingIsAccepted() {
    assertEquals("compiled", refusal(PACKAGE + ".scu6", "XR", ".set(T::v).from(S::v)"));
    assertEquals("compiled", refusal(PACKAGE + ".scu7", "java.util.List<XR>", ".set(T::v).from(S::v)"));
    assertEquals("compiled", refusal(PACKAGE + ".scu8", "XR", ".set(T::v).from(S::v, ANON)"));
    assertEquals("compiled", refusal(PACKAGE + ".scu9", "java.util.List<XR>", ".each(T::v, ANON)"));
  }

  @Test
  @DisplayName("a list into a set and an array of the class are refused as its other containers are")
  void aListIntoASetAndAnArrayAreRefused() {
    assertEquals(
      "M.R cannot choose how to fill S.v: both sides hold XR, and ANON maps XR to XR\n" +
        "\n" +
        "  WRITE  .each(T::v, ANON)\n" +
        "         through ANON\n" +
        "  OR     .set(T::v).from(S::v)\n" +
        "         the same XR, as it is",
      refusalOf(PACKAGE + ".scu10", "java.util.List<XR>", "java.util.Set<XR>", "")
    );
    assertEquals(
      "M.R cannot choose how to fill S.v: both sides hold XR, and ANON maps XR to XR\n" +
        "\n" +
        "  WRITE  …\n" +
        "         a lambda that converts its elements through ANON\n" +
        "  OR     .set(T::v).from(S::v)\n" +
        "         the same XR, as it is",
      refusal(PACKAGE + ".scu11", "XR[]", "")
    );
  }

  @Test
  @DisplayName(
    "a chain mapping a class that holds itself is not asked about itself, and a mapper of another class leaves the copy"
  )
  void theChainItselfAndAnotherClassesMapperAreNotAsked() {
    final var q = PACKAGE + ".scu12";
    final var self = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sourcesOf(
        q,
        "$.P",
        "public record P(String name, P friend) {}",
        "$.A",
        "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface A {\n  Mapper<P, P> A = map(P.class).to(P.class).set(P::name).to(\"***\");\n}\n"
      )
    );
    assertEquals(List.of(), self.errors(), "a chain of a class holding itself compiles");
    final var elsewhere = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sourcesOf(
        PACKAGE + ".scu13",
        "$.XR",
        "public record XR(String a, String b) {}",
        "$.S",
        "public record S(XR v) {}",
        "$.T",
        "public record T(XR v) {}",
        "$.Other",
        "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface Other {\n" +
          ANON +
          "}\n",
        "$.M",
        "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n  Mapper<S, T> R = map(S.class).to(T.class);\n}\n"
      )
    );
    assertEquals(List.of(), elsewhere.errors(), "a mapper of the class in another class leaves the copy");
  }

  @Test
  @DisplayName("a mapper in a class of the same simple name in another package is another class's, and leaves the copy")
  void aClassOfTheSameSimpleNameElsewhereIsAnotherClass() {
    final var a = PACKAGE + ".scu14a";
    final var b = PACKAGE + ".scu14b";
    final var head =
      "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n";
    final var compiled = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source(a + ".XR", "package " + a + ";\npublic record XR(String a, String b) {}\n"),
      ProcessorHarness.source(a + ".S", "package " + a + ";\npublic record S(XR v) {}\n"),
      ProcessorHarness.source(a + ".T", "package " + a + ";\npublic record T(XR v) {}\n"),
      ProcessorHarness.source(
        a + ".M",
        "package " + a + ";\n" + head + "public interface M {\n  Mapper<S, T> R = map(S.class).to(T.class);\n}\n"
      ),
      ProcessorHarness.source(
        b + ".M",
        "package " +
          b +
          ";\n" +
          head +
          "import " +
          a +
          ".XR;\npublic interface M {\n  Mapper<XR, XR> ANON = map(XR.class).to(XR.class).set(XR::a).to(\"***\");\n}\n"
      )
    );
    assertEquals(List.of(), compiled.errors(), "a mapper of q.M is not one of m.M's");
  }
}

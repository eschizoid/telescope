package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pairs a chain reaches whose classes are generic or share a simple name: generic records and the
 * generic cases of sealed interfaces, converted property by property with each case's type variable
 * read as the other's, a case outside the type arguments a property gives refused, and nested pairs
 * of two classes of one simple name in two packages, alone and inside a list, a raw list subtype, a
 * map and an {@code Optional}. Each case is a chain compiled with the processor and without it, and
 * both paths owe the same answer.
 */
class ChainGenericPairsTest {

  private static final String REFUSED = "refused: ";

  private static final String[] GENERIC = {
    "$.Res",
    "public sealed interface Res<T> permits Ok, Count {}",
    "$.Ok",
    "public record Ok<T>(T v) implements Res<T> {}",
    "$.Count",
    "public record Count(Integer n) implements Res<Integer> {}",
    "$.ResDto",
    "public sealed interface ResDto<T> permits OkDto, CountDto {}",
    "$.OkDto",
    "public record OkDto<U>(U v) implements ResDto<U> {}",
    "$.CountDto",
    "public record CountDto(Integer n) implements ResDto<Integer> {}",
    "$.Holder",
    "public record Holder(Res<Integer> r, java.util.List<Res<Integer>> rs) {}",
    "$.HolderDto",
    "public record HolderDto(ResDto<Integer> r, java.util.List<ResDto<Integer>> rs) {}",
    "$.Box",
    "public record Box<T>(T v) {}",
    "$.BoxDto",
    "public record BoxDto<U>(U v) {}",
    "$.Pair",
    "public sealed interface Pair<A, B> permits Both {}",
    "$.Both",
    "public record Both<A, B>(A a, B b) implements Pair<A, B> {}",
    "$.PairDto",
    "public sealed interface PairDto<A, B> permits Swapped {}",
    "$.Swapped",
    "public record Swapped<A, B>(A a, B b) implements PairDto<B, A> {}",
    "$.Pairs",
    "public record Pairs(Pair<Integer, String> p) {}",
    "$.OnlyOk",
    "public sealed interface OnlyOk<T> permits OnlyOkDto {}",
    "$.OnlyOkDto",
    "public record OnlyOkDto<U>(U v) implements OnlyOk<U> {}",
    "$.Texts",
    "public record Texts(Res<String> r) {}",
    "$.TextsDto",
    "public record TextsDto(OnlyOk<String> r) {}",
    "$.PairsDto",
    "public record PairsDto(PairDto<Integer, String> p) {}",
  };

  private static final String[] TWO_DOCS = {
    "$.db.Doc",
    "public record Doc(String docId) {}",
    "$.db.Docs",
    "@SuppressWarnings(\"serial\") public class Docs extends java.util.ArrayList<Doc> {}",
    "$.db.Source",
    "public record Source(Doc doc, java.util.List<Doc> list, Docs raw, java.util.Map<String, Doc> byId," +
    " java.util.Optional<Doc> opt, String name) {}",
    "$.bo.Doc",
    "public record Doc(String docId) {}",
    "$.db.Pair",
    "public record Pair(Doc doc, java.util.List<Doc> list) {}",
    "$.bo.Pair",
    "public record Pair(Doc doc, java.util.List<Doc> list) {}",
    "$.bo.Target",
    "public record Target(Doc doc, java.util.List<Doc> list, java.util.List<Doc> raw," +
    " java.util.Map<String, Doc> byId, java.util.Optional<Doc> opt, String name) {}",
  };

  /** One case: the models, the chains, the field run, the source it maps, and the owed answer. */
  private record Case(String name, String[] models, String[] chains, String field, Input input, String owed) {}

  @FunctionalInterface
  private interface Input {
    Object of(Map<String, Class<?>> classes, String q) throws ReflectiveOperationException;
  }

  private static Object record(final Map<String, Class<?>> classes, final String name, final Object... arguments)
    throws ReflectiveOperationException {
    return classes.get(name).getConstructors()[0].newInstance(arguments);
  }

  private static String[] chains(final String imports, final String... fields) {
    final var h = holder("M", fields);
    return new String[] { h[0], imports + h[1] };
  }

  @SuppressWarnings("unchecked")
  private static Object docs(final Map<String, Class<?>> classes, final String q) throws ReflectiveOperationException {
    final var raw = (List<Object>) classes.get(q + ".db.Docs").getConstructor().newInstance();
    raw.add(record(classes, q + ".db.Doc", "d-2"));
    return record(
      classes,
      q + ".db.Source",
      record(classes, q + ".db.Doc", "d-1"),
      List.of(record(classes, q + ".db.Doc", "d-3"), record(classes, q + ".db.Doc", "d-4")),
      raw,
      Map.of("a", record(classes, q + ".db.Doc", "d-5")),
      Optional.of(record(classes, q + ".db.Doc", "d-6")),
      "n"
    );
  }

  private static final List<Case> CASES = List.of(
    new Case(
      "a generic case into a generic case, its variable read as the other's",
      GENERIC,
      chains("", "  @SuppressWarnings(\"rawtypes\") Mapper<Ok, OkDto> R = map(Ok.class).to(OkDto.class);\n"),
      "R",
      (classes, q) -> record(classes, q + ".Ok", 3),
      "OkDto[v=3]"
    ),
    new Case(
      "a generic record that is no case of a sealed interface into another",
      GENERIC,
      chains("", "  @SuppressWarnings(\"rawtypes\") Mapper<Box, BoxDto> R = map(Box.class).to(BoxDto.class);\n"),
      "R",
      (classes, q) -> record(classes, q + ".Box", 3),
      "BoxDto[v=3]"
    ),
    new Case(
      "a generic sealed property and a list of them, given type arguments, converted case by case",
      GENERIC,
      chains("", "  Mapper<Holder, HolderDto> R = map(Holder.class).to(HolderDto.class);\n"),
      "R",
      (classes, q) ->
        record(
          classes,
          q + ".Holder",
          record(classes, q + ".Ok", 3),
          List.of(record(classes, q + ".Count", 4), record(classes, q + ".Ok", 5))
        ),
      "HolderDto[r=OkDto[v=3], rs=[CountDto[n=4], OkDto[v=5]]]"
    ),
    new Case(
      "a case giving its interface the type arguments in another order",
      GENERIC,
      chains("", "  Mapper<Pairs, PairsDto> R = map(Pairs.class).to(PairsDto.class);\n"),
      "R",
      (classes, q) -> record(classes, q + ".Pairs", record(classes, q + ".Both", 1, "s")),
      REFUSED + "the type arguments <A, B>"
    ),
    new Case(
      "a case outside the type arguments a property gives, refused since it cannot hold the component's type",
      GENERIC,
      chains("", "  Mapper<Texts, TextsDto> R = map(Texts.class).to(TextsDto.class);\n"),
      "R",
      (classes, q) -> record(classes, q + ".Texts", record(classes, q + ".Ok", "s")),
      REFUSED +
        "its case $.Count gives the interface the type arguments <java.lang.Integer>, which are not the component's"
    ),
    new Case(
      "nested pairs of one simple name in two packages, alone and in containers",
      TWO_DOCS,
      chains(
        "import $.db.Source;\nimport $.bo.Target;\n",
        "  Mapper<Source, Target> R = map(Source.class).to(Target.class);\n"
      ),
      "R",
      ChainGenericPairsTest::docs,
      "Target[doc=Doc[docId=d-1], list=[Doc[docId=d-3], Doc[docId=d-4]], raw=[Doc[docId=d-2]]," +
        " byId={a=Doc[docId=d-5]}, opt=Optional[Doc[docId=d-6]], name=n]"
    ),
    new Case(
      "pairs of one simple name in two packages, the nested one named by a mapper",
      TWO_DOCS,
      chains(
        "",
        "  Mapper<$.db.Doc, $.bo.Doc> DOC = map($.db.Doc.class).to($.bo.Doc.class);\n",
        "  Mapper<$.db.Pair, $.bo.Pair> R = map($.db.Pair.class).to($.bo.Pair.class)" +
          ".set($.bo.Pair::doc).from($.db.Pair::doc, DOC).each($.bo.Pair::list, DOC);\n"
      ),
      "R",
      (classes, q) ->
        record(
          classes,
          q + ".db.Pair",
          record(classes, q + ".db.Doc", "d-1"),
          List.of(record(classes, q + ".db.Doc", "d-2"))
        ),
      "Pair[doc=Doc[docId=d-1], list=[Doc[docId=d-2]]]"
    )
  );

  @Test
  @DisplayName("generic pairs and pairs of one simple name convert property by property, or are refused by name")
  void genericAndNamesakePairsConvert() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var answers = bothColumns(PACKAGE + ".cgp" + index++, join(c.models(), c.chains()), (classes, q) ->
        answer(classes, q, c.field(), c.input().of(classes, q))
      );
      final var held = c.owed().startsWith(REFUSED)
        ? answers.stream().allMatch(a -> a.startsWith(REFUSED) && a.contains(c.owed().substring(REFUSED.length())))
        : answers.equals(List.of(c.owed(), c.owed()));
      if (!held) failures.add(c.name() + ": " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /** {@code M.field} applied to {@code input}, as a string, or what refused it. */
  @SuppressWarnings("unchecked")
  private static String answer(
    final Map<String, Class<?>> classes,
    final String q,
    final String field,
    final Object input
  ) {
    try {
      return String.valueOf(((Mapper<Object, Object>) classes.get(q + ".M").getField(field).get(null)).map(input));
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return REFUSED + String.valueOf(cause.getMessage()).lines().findFirst().orElse("");
    }
  }
}

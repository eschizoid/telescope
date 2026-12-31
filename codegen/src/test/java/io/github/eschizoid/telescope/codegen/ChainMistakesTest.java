package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.Processor;
import javax.annotation.processing.RoundEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.TypeElement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain with several mistakes is refused for each of them in one build: each refused word is one
 * error on that word, in the order written, in the words it is refused with alone, and each target
 * property nothing fills is one error. No error follows from another: a refused word still writes
 * the property it names and reads what its steps name, and where what it reads is not known, what a
 * {@code mapStrict} leaves unread is not said. The running program refuses the chain with the first
 * of them.
 */
class ChainMistakesTest {

  private static int compilations = 0;

  /** An error javac printed: the source text from where it points to the end of that line. */
  private record Reported(String at, String message) {}

  /** What one compilation of {@code mappers} over {@code types} says, and its source. */
  private record Said(String pkg, String source, List<Reported> errors) {}

  /** The interface {@code M} declaring {@code mappers}, with {@code types} beside it. */
  private static String model(final String pkg, final String mappers, final String types) {
    return (
      "package " +
      pkg +
      ";\n" +
      "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
      "import static io.github.eschizoid.telescope.Telescope.map;\n" +
      "import static io.github.eschizoid.telescope.Telescope.mapStrict;\n" +
      "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
      "import io.github.eschizoid.telescope.conversion.Updater;\n" +
      "public interface M {\n" +
      mappers +
      "\n}\n" +
      types
    );
  }

  /** The errors the processor reports for {@code mappers} over {@code types}, with {@code more}. */
  private static Said said(final String mappers, final String types, final Processor... more) {
    final var pkg = "mistakes" + ++compilations;
    final var source = model(pkg, mappers, types);
    final var processors = new ArrayList<Processor>(List.of(more));
    processors.add(new MapperProcessor());
    final var compiled = ProcessorHarness.compileFully(
      processors,
      List.of(),
      ProcessorHarness.source(pkg + ".M", source)
    );
    final var errors = new ArrayList<Reported>();
    for (final var error : compiled.errors()) {
      final var start = (int) error.getPosition();
      final var end = source.indexOf('\n', start);
      // javac indents each line of a message after the first by two spaces.
      errors.add(new Reported(source.substring(start, end), error.getMessage(Locale.ROOT).replace("\n  ", "\n")));
    }
    return new Said(pkg, source, errors);
  }

  /**
   * What {@code M}'s field {@code name} throws when it is first used, compiled with no processor: a
   * mapper is asked to map, an updater what it needs.
   */
  @SuppressWarnings("unchecked")
  private static String thrown(final Said said, final String name) {
    final var plain = ProcessorHarness.compileFully(
      List.of(),
      List.of(),
      ProcessorHarness.source(said.pkg() + ".M", said.source())
    );
    assertTrue(plain.success(), plain::errorMessages);
    try {
      final var field = loadedApart(plain).get(said.pkg() + ".M").getField(name).get(null);
      if (field instanceof Mapper<?, ?> mapper) ((Mapper<Object, Object>) mapper).map(null);
      else ((Updater<?, ?>) field).services();
      return "accepted";
    } catch (final RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) cause = cause.getCause();
      return cause.getMessage();
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Asserts that {@code said} reports {@code expected}, each pair a place and a message. */
  private static void reports(final Said said, final String... expected) {
    final var wanted = new ArrayList<String>();
    for (var i = 0; i < expected.length; i += 2) wanted.add(expected[i] + "\n" + expected[i + 1]);
    final var got = new ArrayList<String>();
    for (var i = 0; i < said.errors().size(); i++) {
      final var error = said.errors().get(i);
      final var place = i * 2 < expected.length ? expected[i * 2] : "";
      got.add((error.at().startsWith(place) ? place : error.at()) + "\n" + error.message());
    }
    assertEquals(String.join("\n\n----\n", wanted), String.join("\n\n----\n", got));
  }

  private static final String AB = """
    record A(String s, String t) {}
    record B(String x, String y) {}
    """;

  private static final String X_OR_ELSE_NULL = """
    M.X cannot use orElse(null) for x: the field is null already when nothing fills it

      WRITE  .orElse(…)
             a value, or no orElse at all""";

  @Test
  @DisplayName("two refused words are two errors, each on its word, in the order written")
  void twoWords() {
    final var said = said(
      "Mapper<A, B> X = map(A.class).to(B.class).set(B::x).from(A::s).orElse((String) null)\n" +
        "    .set(B::y).from(a -> { return a.t(); });",
      AB
    );
    reports(
      said,
      "(String) null)",
      X_OR_ELSE_NULL,
      "a -> {",
      """
      M.X cannot read the lambda for y: it has a block body

        WRITE  .set(B::y).from(…)
               a method of yours holding the body, taking an A"""
    );
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  @Test
  @DisplayName("a refused word and a property nothing fills are two errors, and the word's own property is filled")
  void wordAndUnfilled() {
    final var said = said("Mapper<A, B> X = map(A.class).to(B.class).set(B::x).from(A::s).orElse((String) null);", AB);
    reports(
      said,
      "(String) null)",
      X_OR_ELSE_NULL,
      "X = map",
      """
      M.X cannot fill y: A has no y

        FIELD  TYPE    COMES FROM
        y      String  nothing: A has no y

        WRITE  .set(B::y).from(…)
               the property of A that holds it
        OR     .set(B::y).to(null)
               left empty on purpose"""
    );
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  @Test
  @DisplayName("two properties nothing fills are two errors")
  void twoUnfilled() {
    final var said = said("Mapper<A, B> X = map(A.class).to(B.class);", AB);
    reports(
      said,
      "X = map",
      """
      M.X cannot fill x: A has no x

        FIELD  TYPE    COMES FROM
        x      String  nothing: A has no x

        WRITE  .set(B::x).from(…)
               the property of A that holds it
        OR     .set(B::x).to(null)
               left empty on purpose""",
      "X = map",
      """
      M.X cannot fill y: A has no y

        FIELD  TYPE    COMES FROM
        y      String  nothing: A has no y

        WRITE  .set(B::y).from(…)
               the property of A that holds it
        OR     .set(B::y).to(null)
               left empty on purpose"""
    );
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  private static final String A_TO_X = """
    record A(String s, String t) {}
    record B(String x) {}
    """;

  @Test
  @DisplayName("a mapStrict counts what a refused word's steps read, and refuses what nothing reads")
  void strictReadsRefusedWord() {
    final var said = said(
      "Mapper<A, B> X = mapStrict(A.class).to(B.class).set(B::x).from(A::t).orElse((String) null);",
      A_TO_X
    );
    assertEquals(2, said.errors().size(), said.errors()::toString);
    assertTrue(said.errors().getFirst().at().startsWith("(String) null)"), said.errors()::toString);
    assertTrue(said.errors().get(1).message().contains("A.s"), said.errors()::toString);
    assertTrue(
      said
        .errors()
        .stream()
        .noneMatch(error -> error.message().contains("A.t")),
      said.errors()::toString
    );
  }

  @Test
  @DisplayName("a mapStrict says nothing of what is unread while a refused word may read anything")
  void strictWaitsForAnUnknownRead() {
    final var said = said(
      "Mapper<A, B> X = mapStrict(A.class).to(B.class).set(B::x).from(a -> { return a.t(); });",
      A_TO_X
    );
    reports(
      said,
      "a -> {",
      """
      M.X cannot read the lambda for x: it has a block body

        WRITE  .set(B::x).from(…)
               a method of yours holding the body, taking an A"""
    );
  }

  @Test
  @DisplayName("two steps naming methods their class lacks are two errors, each on its step")
  void twoUnknownSteps() {
    final var said = said(
      "Mapper<A, B> X = map(A.class).to(B.class).set(B::x).from(A::nope).set(B::y).from(A::nada);",
      AB
    );
    reports(
      said,
      "A::nope",
      """
      M.X cannot read A::nope: A has no method nope

        A  s, t

        WRITE  A::…
               one of those""",
      "A::nada",
      """
      M.X cannot read A::nada: A has no method nada

        A  s, t

        WRITE  A::…
               one of those"""
    );
  }

  private static final String ORDER = """
    class Order {
      private String note;
      private String gift;
      private Long id;
      public String getNote() { return note; }
      public void setNote(String v) { note = v; }
      public String getGift() { return gift; }
      public void setGift(String v) { gift = v; }
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
    }
    """;

  @Test
  @DisplayName("two refused words of an updater are two errors, each on its word, together what the program throws")
  void updaterTwoWords() {
    final var said = said(
      "Updater<Change, Order> U = apply(Change.class).to(Order.class).set(Order::getNote).to(null)\n" +
        "    .set(Order::getGift).to(null).protect(Order::getId);",
      ORDER + "record Change(String note, String gift) {}\n"
    );
    reports(
      said,
      "(null)",
      """
      M.U cannot write .set(Order::getNote).to(null): it would clear the property on every change

        WRITE  take .set(Order::getNote).to(null) out
               a property no line names is left as it is

        To clear it in one change, call order.setNote(null) in your service.""",
      "(null)",
      """
      M.U cannot write .set(Order::getGift).to(null): it would clear the property on every change

        WRITE  take .set(Order::getGift).to(null) out
               a property no line names is left as it is

        To clear it in one change, call order.setGift(null) in your service."""
    );
    assertEquals(String.join("\n\n", said.errors().stream().map(Reported::message).toList()), thrown(said, "U"));
  }

  @Test
  @DisplayName(
    "a property whose types nothing converts and the properties of its class nothing fills are each an error"
  )
  void unconvertedAndUnfilled() {
    final var said = said(
      "Mapper<A, B> X = map(A.class).to(B.class).set(B::x).from(A::s);",
      """
      record A(String s, java.util.Date when) {}
      record B(String x, String when, String gift, String wrap) {}
      """
    );
    reports(
      said,
      "X = map",
      """
      M.X cannot fill when: nothing turns a Date into a String

        FIELD  TYPE    COMES FROM
        when   String  A.when, a Date

        WRITE  .set(B::when).from(A::when, …)
               a method of yours that takes a Date""",
      "X = map",
      """
      M.X cannot fill gift: A has no gift

        FIELD  TYPE    COMES FROM
        gift   String  nothing: A has no gift

        WRITE  .set(B::gift).from(…)
               the property of A that holds it
        OR     .set(B::gift).to(null)
               left empty on purpose""",
      "X = map",
      """
      M.X cannot fill wrap: A has no wrap

        FIELD  TYPE    COMES FROM
        wrap   String  nothing: A has no wrap

        WRITE  .set(B::wrap).from(…)
               the property of A that holds it
        OR     .set(B::wrap).to(null)
               left empty on purpose"""
    );
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  @Test
  @DisplayName("a page that does not say what it holds and a property nothing fills are two errors")
  void unknownPageAndUnfilled() {
    final var said = said(
      "Mapper<A, B> X = map(A.class).to(B.class);",
      """
      record Order(String sku) {}
      record OrderView(String sku) {}
      record Page<T>(java.util.List<T> items, int number) {}
      record A(Page<?> results) {}
      record B(Page<OrderView> results, String gift) {}
      """
    );
    reports(
      said,
      "X = map",
      """
      M.X cannot fill results: A.results is a Page<?> that does not say what it holds

        FIELD    TYPE             COMES FROM
        results  Page<OrderView>  A.results, a Page<?>

        WRITE  Page<…> results
               in A, with the class its items are""",
      "X = map",
      """
      M.X cannot fill gift: A has no gift

        FIELD  TYPE    COMES FROM
        gift   String  nothing: A has no gift

        WRITE  .set(B::gift).from(…)
               the property of A that holds it
        OR     .set(B::gift).to(null)
               left empty on purpose"""
    );
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  @Test
  @DisplayName("what lies below a pair whose types nothing converts is not called unfilled")
  void belowUnconverted() {
    final var said = said(
      "Mapper<A, B> X = map(A.class).to(B.class).set(B::x).from(A::s);",
      """
      record Inner(String a) {}
      record Outer(String a, String b) {}
      record A(String s, Inner in) {}
      record B(String x, java.util.Map<String, Outer> in, String gift) {}
      """
    );
    assertEquals(2, said.errors().size(), said.errors()::toString);
    assertTrue(said.errors().getFirst().message().startsWith("M.X cannot fill in:"), said.errors()::toString);
    assertTrue(said.errors().get(1).message().startsWith("M.X cannot fill gift:"), said.errors()::toString);
  }

  @Test
  @DisplayName("a property filled twice is one error, and the chain is checked whole beside it")
  void filledTwiceAndUnfilled() {
    final var said = said("Mapper<A, B> X = map(A.class).to(B.class).set(B::x).to(\"a\").set(B::x).to(\"b\");", AB);
    reports(
      said,
      "(B.class)",
      """
      M.X fills x twice

        FIELD  COMES FROM
        x      .set(B::x).to(…)
        x      .set(B::x).to(…)

        WRITE  one of the two""",
      "X = map",
      """
      M.X cannot fill y: A has no y

        FIELD  TYPE    COMES FROM
        y      String  nothing: A has no y

        WRITE  .set(B::y).from(…)
               the property of A that holds it
        OR     .set(B::y).to(null)
               left empty on purpose"""
    );
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  @Test
  @DisplayName("a refused word comes before a property filled twice, as the running program finds them")
  void wordBeforeFilledTwice() {
    final var said = said(
      "Mapper<A, B> X = map(A.class).to(B.class).set(B::y).to(\"a\").set(B::y).to(\"b\")\n" +
        "    .set(B::x).from(A::s).orElse((String) null);",
      AB
    );
    assertEquals(2, said.errors().size(), said.errors()::toString);
    assertEquals(X_OR_ELSE_NULL, said.errors().getFirst().message());
    assertTrue(said.errors().get(1).message().startsWith("M.X fills y twice"), said.errors()::toString);
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  @Test
  @DisplayName("an updater writing one property twice and leaving a sent property unread has an error for each")
  void updaterWrittenTwiceAndUnread() {
    final var said = said(
      "Updater<Change, Order> U = apply(Change.class).to(Order.class)\n" +
        "    .set(Order::getNote).from(Change::note).set(Order::getNote).from(Change::note).protect(Order::getId);",
      ORDER + "record Change(String note, String gift, String other) {}\n"
    );
    assertEquals(2, said.errors().size(), said.errors()::toString);
    assertTrue(
      said.errors().getFirst().message().startsWith("M.U writes Order::getNote twice"),
      said.errors()::toString
    );
    assertTrue(said.errors().get(1).message().startsWith("M.U cannot use Change.other"), said.errors()::toString);
    assertEquals(String.join("\n\n", said.errors().stream().map(Reported::message).toList()), thrown(said, "U"));
  }

  private static final String TWICE_MODEL = """
    class H {
      private String a;
      public String getA() { return a; }
      public void setA(String v) { a = v; }
    }
    record C(String a, String b) {}
    record R(String a) {}
    """;

  @Test
  @DisplayName("an updater's word writing a property again still reads what its steps name")
  void updaterTwiceReads() {
    final var said = said(
      "Updater<C, H> U = apply(C.class).to(H.class).set(H::getA).from(C::a).set(H::getA).from(C::b);",
      TWICE_MODEL
    );
    assertEquals(1, said.errors().size(), said.errors()::toString);
    assertTrue(said.errors().getFirst().message().startsWith("M.U writes H::getA twice"), said.errors()::toString);
    assertEquals(said.errors().getFirst().message(), thrown(said, "U"));
  }

  @Test
  @DisplayName("a mapStrict's word filling a property again still reads what its steps name")
  void strictTwiceReads() {
    final var said = said(
      "Mapper<C, R> X = mapStrict(C.class).to(R.class).set(R::a).from(C::a).set(R::a).from(C::b);",
      TWICE_MODEL
    );
    assertEquals(1, said.errors().size(), said.errors()::toString);
    assertTrue(said.errors().getFirst().message().startsWith("M.X fills a twice"), said.errors()::toString);
    assertEquals(said.errors().getFirst().message(), thrown(said, "X"));
  }

  @Test
  @DisplayName("an updater whose refused word keeps its meaning is checked whole as well")
  void updaterWordAndUnread() {
    final var said = said(
      "Updater<Change, Order> U = apply(Change.class).to(Order.class)\n" +
        "    .set(Order::getNote).from(Change::note).orElse(null).protect(Order::getId, Order::getGift);",
      ORDER + "record Change(String note, String other) {}\n"
    );
    assertEquals(2, said.errors().size(), said.errors()::toString);
    assertTrue(said.errors().getFirst().at().startsWith("null)"), said.errors()::toString);
    assertTrue(said.errors().get(1).message().startsWith("M.U cannot use Change.other"), said.errors()::toString);
  }

  /** Writes {@code later.Late}, with a static method a step can name, in the first round only. */
  private static final class WritesLate extends AbstractProcessor {

    private boolean written;

    @Override
    public Set<String> getSupportedAnnotationTypes() {
      return Set.of("*");
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
      return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment round) {
      if (written) return false;
      written = true;
      try (final var out = new PrintWriter(processingEnv.getFiler().createSourceFile("later.Late").openWriter())) {
        out.print("package later;\npublic final class Late {\n  public static String up(String s) { return s; }\n}\n");
      } catch (final IOException e) {
        throw new UncheckedIOException(e);
      }
      return false;
    }
  }

  @Test
  @DisplayName("a chain naming a class a later round writes is refused in that round, each mistake once")
  void laterRound() {
    final var said = said(
      "Mapper<A, B> X = map(A.class).to(B.class).set(B::x).from(A::s, later.Late::up)\n" +
        "    .set(B::y).from(A::t).orElse((String) null);\n" +
        "Mapper<A, B> Y = map(A.class).to(B.class).set(B::x).from(A::s).orElse((String) null)\n" +
        "    .set(B::y).from(A::t, later.Late::up).orElse((String) null);",
      AB,
      new WritesLate()
    );
    // The two fields are read in the round each can be typed in, so only each field's own errors
    // keep the order written.
    final var messages = said.errors().stream().map(Reported::message).sorted().toList();
    assertEquals(
      List.of(
        X_OR_ELSE_NULL.replace("for x", "for y"),
        X_OR_ELSE_NULL.replace("M.X", "M.Y"),
        X_OR_ELSE_NULL.replace("M.X", "M.Y").replace("for x", "for y")
      ),
      messages
    );
  }
}

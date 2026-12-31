package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Chains over shapes no cell of the corpus has: a nested pair two chains share where one names a
 * mapper for it and the other says nothing, a source class paired with two target classes in one
 * chain, two enums whose constants stand in different orders, and a null written over a property a
 * bean initialises. Each runs on the runtime path and as generated code and is held to one answer.
 */
class ChainColumnEdgesTest {

  /** The models every case of a shared nested pair declares. */
  private static final String[] SHARED_MODELS = {
    "$.Ad",
    "public record Ad(String c) {}",
    "$.AdD",
    "public record AdD(String c) {}",
    "$.O",
    "public record O(String n, Ad ad) {}",
    "$.OD",
    "public record OD(String n, AdD ad) {}",
    "$.B",
    "public record B(String t, Ad ad) {}",
    "$.BD",
    "public record BD(String t, AdD ad) {}",
    "$.F",
    "public class F { public static String up(String s) { return s == null ? null : s.toUpperCase(); } }",
  };

  private static final String UP =
    "  Mapper<Ad, AdD> UP = map(Ad.class).to(AdD.class).set(AdD::c).from(Ad::c, F::up);\n";
  private static final String LOUD = "  Mapper<O, OD> LOUD = map(O.class).to(OD.class).set(OD::ad).from(O::ad, UP);\n";
  private static final String QUIET = "  Mapper<B, BD> QUIET = map(B.class).to(BD.class);\n";

  /** An interface {@code name} holding {@code fields}, each a chain written in place. */
  static String[] holder(final String name, final String... fields) {
    return new String[] {
      "$." + name,
      "import static io.github.eschizoid.telescope.Telescope.map;\n" +
      "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
      "public interface " +
      name +
      " {\n" +
      String.join("", fields) +
      "}\n",
    };
  }

  static String[] join(final String[]... parts) {
    final var out = new ArrayList<String>();
    for (final var part : parts) out.addAll(List.of(part));
    return out.toArray(String[]::new);
  }

  /** {@code holder.field} applied to {@code input}, as a string, or what refused it. */
  @SuppressWarnings("unchecked")
  static String answer(
    final Map<String, Class<?>> classes,
    final String holder,
    final String field,
    final Object input
  ) {
    try {
      return String.valueOf(((Mapper<Object, Object>) classes.get(holder).getField(field).get(null)).map(input));
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return "refused: " + cause.getClass().getSimpleName();
    }
  }

  private static Object record(final Map<String, Class<?>> classes, final String name, final Object... arguments)
    throws ReflectiveOperationException {
    return classes.get(name).getConstructors()[0].newInstance(arguments);
  }

  /**
   * {@code files} compiled with the bridge processor and without it, and what {@code run} answers
   * over each compilation's classes: the generated column first, then the runtime one, which reads
   * no generated class. A compilation the processor refuses answers with its first error's first
   * line, the package written as {@code $}.
   */
  static List<String> bothColumns(final String q, final String[] files, final Column run)
    throws ReflectiveOperationException {
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    for (final var error : processed.errors()) {
      final var older = ChainRefusalWords.in(error.getMessage(Locale.ROOT));
      assertTrue(older.isEmpty(), () -> "a refusal of the chain names what a chain does not write: " + older);
    }
    final var generated = processed.success()
      ? run.answer(loadedApart(processed), q)
      : "refused: " + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
    return List.of(generated.replace(q + ".", "$."), run.answer(loadedApart(plain), q + "r").replace(q + "r.", "$."));
  }

  @FunctionalInterface
  interface Column {
    String answer(Map<String, Class<?>> classes, String q) throws ReflectiveOperationException;
  }

  /** What the chain that names a mapper and the one that says nothing make of one shared value. */
  private static String sharedAnswers(
    final Map<String, Class<?>> classes,
    final String q,
    final String loud,
    final String quiet
  ) throws ReflectiveOperationException {
    final var ad = record(classes, q + ".Ad", "rome");
    return (
      answer(classes, q + "." + loud, "LOUD", record(classes, q + ".O", "n", ad)) +
      " " +
      answer(classes, q + "." + quiet, "QUIET", record(classes, q + ".B", "t", ad))
    );
  }

  @Test
  @DisplayName(
    "a nested pair two chains of one class share, one naming a mapper and one saying nothing, in both orders"
  )
  void aSharedNestedPairInOneClass() throws ReflectiveOperationException {
    // Both paths refuse the chain that says nothing, since another chain of its class maps the
    // pair: the processor when it compiles the class, the runtime path when the chain is first
    // used. Inside a native image the runtime path reads no field, so there it maps by name.
    final var owed = List.of(
      "refused: M.QUIET cannot choose how to fill ad: M.UP also maps Ad to AdD, and QUIET does not name it",
      ChainColumn.IMAGE
        ? "OD[n=n, ad=AdD[c=ROME]] BD[t=t, ad=AdD[c=rome]]"
        : "OD[n=n, ad=AdD[c=ROME]] refused: IllegalStateException"
    );
    final var orders = Map.of("quiet first", holder("M", QUIET, UP, LOUD), "quiet last", holder("M", UP, LOUD, QUIET));
    var index = 0;
    for (final var order : orders.entrySet()) {
      final var q = PACKAGE + ".cesh" + index++;
      final var answers = bothColumns(q, join(SHARED_MODELS, order.getValue()), (classes, column) ->
        sharedAnswers(classes, column, "M", "M")
      );
      assertEquals(owed, answers, order.getKey());
    }
  }

  @Test
  @DisplayName("a nested pair a chain in a library names, shared by a chain of the application that says nothing")
  void aSharedNestedPairAcrossALibrary() throws ReflectiveOperationException, IOException {
    final var owed = "OD[n=n, ad=AdD[c=ROME]] BD[t=t, ad=AdD[c=rome]]";
    final var answers = new ArrayList<String>();
    for (final var processors : List.of(true, false)) {
      final var q = PACKAGE + ".celib" + (processors ? "" : "r");
      final var library = ProcessorHarness.compileFully(
        processors ? List.of(new MapperProcessor()) : List.of(),
        List.of(),
        sourcesOf(q, join(SHARED_MODELS, holder("Lib", UP, LOUD)))
      );
      assertTrue(library.success(), library::errorMessages);
      final var classPath = written(library);
      final var application = ProcessorHarness.compileFully(
        processors ? List.of(new MapperProcessor()) : List.of(),
        List.of("-classpath", classPath + File.pathSeparator + System.getProperty("java.class.path")),
        sourcesOf(q, holder("App", QUIET))
      );
      assertTrue(application.success(), application::errorMessages);
      final var both = new LinkedHashMap<String, byte[]>(library.classes());
      both.putAll(application.classes());
      final var resources = new LinkedHashMap<String, String>(library.resources());
      application.resources().forEach((name, text) -> resources.merge(name, text, (a, b) -> a + b));
      final var classes = loadedApart(new ProcessorHarness.Compilation(true, List.of(), Map.of(), resources, both));
      answers.add(sharedAnswers(classes, q, "Lib", "App"));
    }
    assertEquals(List.of(owed, owed), answers);
  }

  /** {@code compilation}'s classes written to a directory of their own, for a class path. */
  private static Path written(final ProcessorHarness.Compilation compilation) throws IOException {
    final var dir = Files.createTempDirectory("chain-library");
    for (final var e : compilation.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compilation.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      try {
        Files.writeString(file, e.getValue());
      } catch (final IOException failed) {
        throw new UncheckedIOException(failed);
      }
    }
    return dir;
  }

  @Test
  @DisplayName("one source class paired by name with two target classes in one chain converts each into its own")
  void oneSourceClassIntoTwoTargets() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Ad",
        "public record Ad(String c) {}",
        "$.AdD",
        "public record AdD(String c) {}",
        "$.AdE",
        "public record AdE(String c) {}",
        "$.O",
        "public record O(Ad a, Ad b) {}",
        "$.OD",
        "public record OD(AdD a, AdE b) {}",
      },
      holder("M", "  Mapper<O, OD> SPLIT = map(O.class).to(OD.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".ceos", files, (classes, q) ->
      answer(
        classes,
        q + ".M",
        "SPLIT",
        record(classes, q + ".O", record(classes, q + ".Ad", "x"), record(classes, q + ".Ad", "y"))
      )
    );
    final var owed = "OD[a=AdD[c=x], b=AdE[c=y]]";
    assertEquals(List.of(owed, owed), answers);
  }

  @Test
  @DisplayName("two enums whose constants stand in different orders map each constant to the one of its name")
  void enumsInDifferentOrders() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.E",
        "public enum E { LOW, MID, HIGH }",
        "$.G",
        "public enum G { HIGH, LOW, MID }",
        "$.S",
        "public record S(E e, java.util.List<E> all) {}",
        "$.T",
        "public record T(G e, java.util.List<G> all) {}",
      },
      holder("M", "  Mapper<S, T> VIEW = map(S.class).to(T.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".ceen", files, (classes, q) -> {
      final var low = classes.get(q + ".E").getEnumConstants()[0];
      final var mid = classes.get(q + ".E").getEnumConstants()[1];
      return answer(classes, q + ".M", "VIEW", record(classes, q + ".S", low, List.of(mid, low)));
    });
    final var owed = "T[e=LOW, all=[MID, LOW]]";
    assertEquals(List.of(owed, owed), answers);
  }

  @Test
  @DisplayName("a null source property is written over the value a bean's field starts with")
  void aNullOverAnInitialisedProperty() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.S",
        "public class S { private String note; private int n;" +
        " public String getNote() { return note; } public void setNote(String v) { note = v; }" +
        " public int getN() { return n; } public void setN(int v) { n = v; } }",
        "$.T",
        "public class T { private String note = \"draft\"; private int n = 9;" +
        " public String getNote() { return note; } public void setNote(String v) { note = v; }" +
        " public int getN() { return n; } public void setN(int v) { n = v; }" +
        " public String toString() { return \"T[note=\" + note + \", n=\" + n + \"]\"; } }",
      },
      holder("M", "  Mapper<S, T> COPY = map(S.class).to(T.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".ceni", files, (classes, q) ->
      answer(classes, q + ".M", "COPY", classes.get(q + ".S").getConstructor().newInstance())
    );
    final var owed = "T[note=null, n=0]";
    assertEquals(List.of(owed, owed), answers);
  }

  /**
   * A bean whose setter of {@code a} clears {@code b}, logging each setter it runs, so the order
   * the setters run in shows in its value.
   */
  private static final String[] CLEARING = {
    "$.Ad",
    "public record Ad(String city) {}",
    "$.S",
    "public record S(Ad who, String a, String b) {}",
    "$.T",
    "public class T { public static final StringBuilder LOG = new StringBuilder(); private String a, b;" +
    " public String getA() { return a; } public void setA(String v) { LOG.append(\"setA \"); a = v; b = null; }" +
    " public String getB() { return b; } public void setB(String v) { LOG.append(\"setB \"); b = v; }" +
    " public String toString() { return a + b + \" \" + LOG.toString().strip(); } }",
  };

  @Test
  @DisplayName(
    "a bean whose setter changes another property comes out the same on both paths, a word or a name filling each"
  )
  void aSetterChangingAnotherPropertyAgreesOnBothPaths() throws ReflectiveOperationException {
    final var chains = List.of(
      "  Mapper<S, T> R = map(S.class).to(T.class).set(T::getA).from(S::who, Ad::city);\n",
      "  Mapper<S, T> R = map(S.class).to(T.class).set(T::getB).from(S::a).set(T::getA).from(S::b);\n"
    );
    for (var i = 0; i < chains.size(); i++) {
      final var answers = bothColumns(PACKAGE + ".ceso" + i, join(CLEARING, holder("M", chains.get(i))), (classes, q) ->
        answer(classes, q + ".M", "R", record(classes, q + ".S", record(classes, q + ".Ad", "c"), "A", "B"))
      );
      assertEquals(answers.get(0), answers.get(1), chains.get(i));
    }
  }

  /** A pair on a cycle through the chain's own pair, with words of its own. */
  private static final String[] ON_A_CYCLE = {
    "$.Src",
    "public record Src(Holder h) {}",
    "$.Tgt",
    "public record Tgt(HolderDto h) {}",
    "$.Holder",
    "public record Holder(Src back) {}",
    "$.HolderDto",
    "public record HolderDto(String tag, Tgt back) {}",
  };

  /** What the refusal {@code message} says to write where the data never leads back. */
  private static String proposed(final String message) {
    final var write = NEVER_BACK.matcher(message);
    assertTrue(write.find(), message);
    return write.group(1);
  }

  private static final Pattern NEVER_BACK = Pattern.compile(
    "\\n\\s*OR +\\.([^\\n]+?)\\n\\s+where the data never leads back"
  );

  @Test
  @DisplayName("a refusal naming a mapper on a cycle proposes, where the data never leads back, a lambda that maps")
  void aRefusalOnACycleProposesALambda() throws ReflectiveOperationException {
    final var q = PACKAGE + ".cerc";
    final var refused = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sourcesOf(
        q,
        join(
          ON_A_CYCLE,
          holder(
            "M",
            "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n",
            "  Mapper<Holder, HolderDto> H = map(Holder.class).to(HolderDto.class).set(HolderDto::tag).to(\"k\");\n"
          )
        )
      )
    );
    assertTrue(!refused.success(), "the chain naming no mapper on its cycle is refused");
    final var lines = new ArrayList<String>();
    for (final var error : refused.errors()) lines.add(proposed(error.getMessage(Locale.ROOT)));
    assertEquals(
      List.of("set(Tgt::h).from(s -> M.H.map(s.h()))", "set(HolderDto::back).from(s -> M.R.map(s.back()))"),
      lines
    );
    final var answers = bothColumns(
      q + "f",
      join(
        ON_A_CYCLE,
        holder(
          "M",
          "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class)." + lines.get(0) + ";\n",
          "  Mapper<Holder, HolderDto> H = map(Holder.class).to(HolderDto.class).set(HolderDto::tag).to(\"k\")." +
            lines.get(1) +
            ";\n"
        )
      ),
      (classes, column) ->
        answer(
          classes,
          column + ".M",
          "R",
          record(
            classes,
            column + ".Src",
            record(classes, column + ".Holder", record(classes, column + ".Src", (Object) null))
          )
        )
    );
    final var owed = "Tgt[h=HolderDto[tag=k, back=Tgt[h=null]]]";
    assertEquals(List.of(owed, owed), answers);
  }

  /** A bean with an initialised field and a setter per property, shown as its properties. */
  private static final String NOTED =
    "public class T { private String note = \"draft\"; private String tag = \"t\";" +
    " public String getNote() { return note; } public void setNote(String v) { note = v; }" +
    " public String getTag() { return tag; } public void setTag(String v) { tag = v; }" +
    " public String toString() { return \"T[note=\" + note + \", tag=\" + tag + \"]\"; } }";

  @Test
  @DisplayName("a null a word gives is written over the value a bean's field starts with, through its setter")
  void aNullAWordGivesOverAnInitialisedProperty() throws ReflectiveOperationException {
    final var files = join(
      new String[] { "$.S", "public record S(String text, String tag) {}", "$.T", NOTED },
      holder("M", "  Mapper<S, T> COPY = map(S.class).to(T.class).set(T::getNote).from(S::text);\n")
    );
    final var answers = bothColumns(PACKAGE + ".cenw", files, (classes, q) ->
      answer(classes, q + ".M", "COPY", record(classes, q + ".S", null, "x"))
    );
    final var owed = "T[note=null, tag=x]";
    assertEquals(List.of(owed, owed), answers);
  }

  /** A bean built through its builder, with three properties, shown as its properties. */
  private static final String BUILT =
    "public class T { private final String a; private final String b; private final String c;" +
    " private T(String a, String b, String c) { this.a = a; this.b = b; this.c = c; }" +
    " public String getA() { return a; } public String getB() { return b; } public String getC() { return c; }" +
    " public static Builder builder() { return new Builder(); }" +
    " public static final class Builder { private String a; private String b; private String c;" +
    " public Builder a(String v) { a = v; return this; } public Builder b(String v) { b = v; return this; }" +
    " public Builder c(String v) { c = v; return this; } public T build() { return new T(a, b, c); } }" +
    " public String toString() { return \"T[a=\" + a + \", b=\" + b + \", c=\" + c + \"]\"; } }";

  @Test
  @DisplayName("a bean built through its builder takes every property, by name and by a word, as its last")
  void aBeanBuiltThroughItsBuilderTakesEveryProperty() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.S",
        "public record S(String a, String b, String z) {}",
        "$.T",
        BUILT,
        "$.U",
        "public record U(S s, java.util.List<S> all) {}",
        "$.V",
        "public record V(T s, java.util.List<T> all) {}",
      },
      holder(
        "M",
        "  Mapper<S, T> BUILT = map(S.class).to(T.class).set(T::getC).from(S::z);\n",
        "  Mapper<U, V> HELD = map(U.class).to(V.class).set(V::s).from(U::s, BUILT).each(V::all, BUILT);\n"
      )
    );
    final var answers = bothColumns(PACKAGE + ".cebb", files, (classes, q) -> {
      final var s = record(classes, q + ".S", "a", "b", "z");
      return (
        answer(classes, q + ".M", "BUILT", s) +
        " " +
        answer(
          classes,
          q + ".M",
          "HELD",
          record(classes, q + ".U", s, List.of(s, record(classes, q + ".S", "1", "2", "3")))
        )
      );
    });
    final var owed = "T[a=a, b=b, c=z] V[s=T[a=a, b=b, c=z], all=[T[a=a, b=b, c=z], T[a=1, b=2, c=3]]]";
    assertEquals(List.of(owed, owed), answers);
  }

  @Test
  @DisplayName("one object held twice on a type that can reach itself, not on one path, is converted each time")
  void oneObjectHeldTwiceOnACycleIsConvertedEachTime() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.N",
        "public record N(String name, N left, N right, java.util.List<N> kids) {}",
        "$.ND",
        "public record ND(String name, ND left, ND right, java.util.List<ND> kids) {}",
      },
      holder("M", "  Mapper<N, ND> TREE = map(N.class).to(ND.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".cecy", files, (classes, q) -> {
      final var leaf = record(classes, q + ".N", "leaf", null, null, List.of());
      return answer(classes, q + ".M", "TREE", record(classes, q + ".N", "root", leaf, leaf, List.of(leaf, leaf)));
    });
    final var leaf = "ND[name=leaf, left=null, right=null, kids=[]]";
    final var owed = "ND[name=root, left=" + leaf + ", right=" + leaf + ", kids=[" + leaf + ", " + leaf + "]]";
    assertEquals(List.of(owed, owed), answers);
  }

  @Test
  @DisplayName(
    "one object converted into two classes on one path is converted into each, and cut only where its own pair" +
      " leads back"
  )
  void oneObjectIntoTwoClassesOnOnePath() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Node",
        "public class Node {\n" +
        "  private final String n;\n" +
        "  private Node next;\n" +
        "  public Node(String n) { this.n = n; }\n" +
        "  public String getN() { return n; }\n" +
        "  public Node getNext() { return next; }\n" +
        "  public void setNext(Node next) { this.next = next; }\n" +
        "}",
        "$.V1",
        "public record V1(String n, V2 next) {}",
        "$.V2",
        "public record V2(String n, V1 next) {}",
      },
      holder("M", "  Mapper<Node, V1> V = map(Node.class).to(V1.class);\n")
    );
    final var answers = bothColumns(PACKAGE + ".ceap", files, (classes, q) -> {
      final var node = classes.get(q + ".Node");
      final var self = node.getConstructor(String.class).newInstance("x");
      node.getMethod("setNext", node).invoke(self, self);
      return answer(classes, q + ".M", "V", self);
    });
    final var owed = "V1[n=x, next=V2[n=x, next=null]]";
    assertEquals(List.of(owed, owed), answers);
  }
}

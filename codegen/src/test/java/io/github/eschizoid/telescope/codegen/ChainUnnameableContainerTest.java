package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A container class nested in a class that is not public can be named only beside it. Generated
 * code allocates a container by writing its name, so a chain whose generated mapper lands in
 * another package refuses it by name, the container named, before anything is generated that javac
 * would reject; the runtime path binds the same constructor through a private lookup, which asks
 * nothing of the caller's package, and converts. A chain declared beside the class converts on both
 * paths. Two container classes of one simple name in two packages are both named in full, and an
 * interface of the application's own is refused, since no class is known to implement it.
 */
class ChainUnnameableContainerTest {

  private static final String REFUSED = "refused: ";

  /**
   * Containers nested in a package-private class of {@code q}: {@code L} reached only through a
   * public builder type, {@code Bag} through its own constructor, {@code Raw} copied into raw.
   */
  private static final String[] HIDDEN = {
    "$.q.Hid",
    "class Hid {\n" +
    "  public abstract static class L<E> extends java.util.ArrayList<E> {\n" +
    "    private static final long serialVersionUID = 1L;\n" +
    "    protected L() {}\n" +
    "    public static LB builder() { return new LB(); }\n" +
    "  }\n" +
    "  public static final class Impl<E> extends L<E> { private static final long serialVersionUID = 1L; }\n" +
    "  public static class Bag<E> extends java.util.ArrayList<E> { private static final long serialVersionUID = 1L; }\n" +
    "  public static class Raw<E> extends java.util.ArrayList<E> { private static final long serialVersionUID = 1L; }\n" +
    "}",
    "$.q.LB",
    "public final class LB { public Hid.L<Object> build() { return new Hid.Impl<>(); } }",
  };

  /**
   * One pair: where the source and the chain are declared, the two property types, and the answer
   * owed on each path.
   */
  private record Case(
    String name,
    String srcPack,
    String chainPack,
    String src,
    String tgt,
    String generated,
    String runtime
  ) {}

  private static final List<Case> CASES = List.of(
    new Case(
      "a container class nested in a class that is not public, from another package",
      "p",
      "p",
      "java.util.List<String>",
      "Hid.Bag<String>",
      REFUSED + "cannot be named from package $.p",
      "[a] in $.q.Hid$Bag"
    ),
    new Case(
      "the same class reached through its builder",
      "p",
      "p",
      "java.util.List<String>",
      "Hid.L<String>",
      REFUSED + "cannot be named from package $.p",
      "[a] in $.q.Hid$Impl"
    ),
    new Case(
      "the class inside a list",
      "p",
      "p",
      "java.util.List<java.util.List<String>>",
      "java.util.List<Hid.Bag<String>>",
      REFUSED + "container type '$.q.Hid.Bag'",
      "[[a]] in java.util.ArrayList"
    ),
    new Case(
      "the class reached through its builder inside a list",
      "p",
      "p",
      "java.util.List<java.util.List<String>>",
      "java.util.List<Hid.L<String>>",
      REFUSED + "container type '$.q.Hid.L'",
      "[[a]] in java.util.ArrayList"
    ),
    new Case(
      "the class used raw inside a list",
      "p",
      "p",
      "java.util.List<java.util.ArrayList>",
      "java.util.List<Hid.Raw>",
      REFUSED + "container type '$.q.Hid.Raw'",
      "[[a]] in java.util.ArrayList"
    ),
    new Case(
      "the class on both sides, the chain declared in a third package",
      "q",
      "c",
      "Hid.Bag<String>",
      "Hid.Bag<String>",
      REFUSED + "cannot be named from package $.c",
      "[a] in $.q.Hid$Bag"
    ),
    new Case(
      "the class, the chain declared beside it",
      "q",
      "q",
      "java.util.List<String>",
      "Hid.Bag<String>",
      "[a] in $.q.Hid$Bag",
      "[a] in $.q.Hid$Bag"
    )
  );

  @Test
  @DisplayName("a container the generated mapper's package cannot name is refused by name, and the runtime converts it")
  void anUnnameableContainerIsRefusedByName() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var h = holder(
        "M",
        "  @SuppressWarnings(\"rawtypes\") Mapper<$." +
          c.srcPack() +
          ".Src, $.q.Dst> R = map($." +
          c.srcPack() +
          ".Src.class).to($.q.Dst.class);\n"
      );
      final var files = join(
        HIDDEN,
        new String[] {
          "$." + c.srcPack() + ".Src",
          (c.srcPack().equals("q") ? "" : "import $.q.*;\n") +
          "@SuppressWarnings({\"rawtypes\", \"exports\"}) public record Src(" +
          c.src() +
          " items) {}",
          "$.q.Dst",
          "@SuppressWarnings({\"rawtypes\", \"exports\"}) public record Dst(" + c.tgt() + " items) {}",
          h[0].replace("$.", "$." + c.chainPack() + "."),
          h[1],
        }
      );
      final var answers = columns(
        PACKAGE + ".cuc" + index++,
        files,
        c.chainPack(),
        c.srcPack(),
        c.src().contains("<java.util.")
      );
      final var held =
        (c.generated().startsWith(REFUSED)
          ? answers.get(0).startsWith(c.generated()) ||
            answers.get(0).contains(c.generated().substring(REFUSED.length()))
          : answers.get(0).equals(c.generated())) &&
        !answers.get(0).contains("inaccessible") &&
        answers.get(1).equals(c.runtime());
      if (!held) failures.add(c.name() + ": owed [" + c.generated() + ", " + c.runtime() + "], got " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  @Test
  @DisplayName("two container classes of one simple name in two packages convert side by side")
  void twoContainersOfOneSimpleName() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.one.Wrap",
        "public class Wrap<T> extends java.util.ArrayList<T> { private static final long serialVersionUID = 1L; }",
        "$.two.Wrap",
        "public class Wrap<T> extends java.util.ArrayList<T> { private static final long serialVersionUID = 1L; }",
        "$.EA",
        "public record EA(String v) {}",
        "$.EB",
        "public record EB(String v) {}",
        "$.Src",
        "public record Src($.one.Wrap<EA> left, $.two.Wrap<EA> right) {}",
        "$.Dst",
        "public record Dst($.one.Wrap<EB> left, $.two.Wrap<EB> right) {}",
      },
      holder("M", "  Mapper<Src, Dst> R = map(Src.class).to(Dst.class);\n")
    );
    final var q = PACKAGE + ".cucw";
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    assertTrue(processed.success(), processed::errorMessages);
    final var owed = "Dst[left=[EB[v=a]], right=[EB[v=b]]] in $.one.Wrap and $.two.Wrap";
    final var answers = List.of(wrapped(loadedApart(processed), q), wrapped(loadedApart(plain), q + "r"));
    assertTrue(answers.equals(List.of(owed, owed)), answers::toString);
  }

  @SuppressWarnings("unchecked")
  private static String wrapped(final Map<String, Class<?>> classes, final String q)
    throws ReflectiveOperationException {
    final var left = (List<Object>) classes.get(q + ".one.Wrap").getConstructor().newInstance();
    left.add(classes.get(q + ".EA").getConstructors()[0].newInstance("a"));
    final var right = (List<Object>) classes.get(q + ".two.Wrap").getConstructor().newInstance();
    right.add(classes.get(q + ".EA").getConstructors()[0].newInstance("b"));
    final var source = classes.get(q + ".Src").getConstructors()[0].newInstance(left, right);
    final var out = ((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(source);
    final var type = out.getClass();
    return (
      out +
      " in " +
      type.getMethod("left").invoke(out).getClass().getName() +
      " and " +
      type.getMethod("right").invoke(out).getClass().getName()
    ).replace(q + ".", "$.");
  }

  @Test
  @DisplayName("an interface of the application's own is refused as a target container, on both paths")
  void anApplicationInterfaceIsRefused() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Mine",
        "public interface Mine<T> extends java.util.List<T> {}",
        "$.Src",
        "public record Src(java.util.List<String> items) {}",
        "$.Dst",
        "public record Dst(Mine<String> items) {}",
      },
      holder("M", "  Mapper<Src, Dst> R = map(Src.class).to(Dst.class);\n")
    );
    final var answers = columns(PACKAGE + ".cuci", files, "", "", false);
    final var words = "has no instance of its own";
    assertTrue(
      answers.get(0).startsWith(REFUSED) &&
        answers.get(0).contains(words) &&
        answers.get(1).startsWith("IllegalStateException: ") &&
        answers.get(1).contains(words),
      answers::toString
    );
  }

  /**
   * A target whose first component is a container nested in a class that is not public, which a
   * step makes, and whose second a named mapper converts, each logging as it runs.
   */
  private static final String[] ORDERED = {
    "$.p.Log",
    "public final class Log { public static final StringBuilder LOG = new StringBuilder(); }",
    "$.q.Hid",
    "class Hid { public static class Bag<E> extends java.util.ArrayList<E> {" +
    " private static final long serialVersionUID = 1L; } }",
    "$.q.ToBag",
    "@SuppressWarnings(\"exports\") public final class ToBag { public static Hid.Bag<String> bag(final" +
    " java.util.List<String> in) { $.p.Log.LOG.append(\"v;\"); final var out = new Hid.Bag<String>();" +
    " out.addAll(in); return out; } }",
    "$.q.CDto",
    "public record CDto(String n) {}",
    "$.q.Dst",
    "@SuppressWarnings(\"exports\") public record Dst(Hid.Bag<String> items, CDto c) {}",
    "$.p.Logged",
    "public final class Logged { public static String n(final String a) { Log.LOG.append(\"c;\"); return a; } }",
    "$.p.C",
    "public record C(String n) {}",
    "$.p.Src",
    "public record Src(java.util.List<String> items, C c) {}",
    "$.p.M",
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "public interface M {\n" +
    "  Mapper<C, $.q.CDto> C_DTO = map(C.class).to($.q.CDto.class).set($.q.CDto::n).from(C::n, Logged::n);\n" +
    "  Mapper<Src, $.q.Dst> R = map(Src.class).to($.q.Dst.class)\n" +
    "    .set($.q.Dst::items).from(Src::items, $.q.ToBag::bag)\n" +
    "    .set($.q.Dst::c).from(Src::c, C_DTO);\n" +
    "}",
  };

  @Test
  @DisplayName("a step's result the generated mapper's package cannot name is converted in the order the laws give")
  void anUnnameableArgumentKeepsTheOrder() throws ReflectiveOperationException {
    // A word through a mapper is converted with the properties of one name, and every other word
    // after them, so the named mapper runs before the step whatever the target's order.
    final var answers = ChainColumnEdgesTest.bothColumns(PACKAGE + ".cuco", ORDERED, (classes, column) -> {
      final var c = classes.get(column + ".p.C").getConstructors()[0].newInstance("b");
      final var source = classes.get(column + ".p.Src").getConstructors()[0].newInstance(List.of("a"), c);
      final var log = (StringBuilder) classes.get(column + ".p.Log").getField("LOG").get(null);
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(column + ".p.M").getField("R").get(null);
      log.setLength(0);
      final var out = chain.map(source);
      return log + " " + out;
    });
    final var owed = "c;v; Dst[items=[a], c=CDto[n=b]]";
    assertTrue(answers.equals(List.of(owed, owed)), answers::toString);
  }

  /**
   * A target filled by two steps, the first of which gives a container nested in a class that is
   * not public, which the second reads.
   */
  private static final String[] THROUGH = {
    "$.q.Hid",
    "class Hid { public static class Bag<E> extends java.util.ArrayList<E> {" +
    " private static final long serialVersionUID = 1L; } }",
    "$.q.ToBag",
    "@SuppressWarnings(\"exports\") public final class ToBag { public static Hid.Bag<String> bag(final" +
    " java.util.List<String> in) { final var out = new Hid.Bag<String>(); out.addAll(in); return out; }" +
    " public static int size(final Hid.Bag<String> bag) { return bag.size(); } }",
    "$.p.Src",
    "public record Src(java.util.List<String> items) {}",
    "$.p.Dst",
    "public record Dst(int n) {}",
    "$.p.M",
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "public interface M {\n" +
    "  Mapper<Src, Dst> R = map(Src.class).to(Dst.class).set(Dst::n).from(Src::items, $.q.ToBag::bag," +
    " $.q.ToBag::size);\n" +
    "}",
  };

  @Test
  @DisplayName("a step's value the generated mapper's package cannot name is handed to the next step")
  void anUnnameableStepValueReachesTheNextStep() throws ReflectiveOperationException {
    final var answers = ChainColumnEdgesTest.bothColumns(PACKAGE + ".cucs", THROUGH, (classes, column) -> {
      final var source = classes.get(column + ".p.Src").getConstructors()[0].newInstance(List.of("a", "b"));
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(column + ".p.M").getField("R").get(null);
      return String.valueOf(chain.map(source));
    });
    assertTrue(answers.equals(List.of("Dst[n=2]", "Dst[n=2]")), answers::toString);
  }

  /**
   * A target filled by a step giving a container nested in a class that is not public, with an
   * {@code orElse} for where the step gives nothing.
   */
  private static final String[] DEFAULTED = {
    "$.q.Hid",
    "class Hid { public static class Bag<E> extends java.util.ArrayList<E> {" +
    " private static final long serialVersionUID = 1L; } }",
    "$.q.ToBag",
    "@SuppressWarnings(\"exports\") public final class ToBag { public static Hid.Bag<String> bag(final" +
    " java.util.List<String> in) { final var out = new Hid.Bag<String>(); out.addAll(in); return out; }" +
    " public static Hid.Bag<String> none() { final var out = new Hid.Bag<String>(); out.add(\"none\");" +
    " return out; } }",
    "$.q.Dst",
    "@SuppressWarnings(\"exports\") public record Dst(Hid.Bag<String> items) {}",
    "$.p.Src",
    "public record Src(java.util.List<String> items) {}",
    "$.p.M",
    "import static io.github.eschizoid.telescope.Telescope.map;\n" +
    "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
    "public interface M {\n" +
    "  Mapper<Src, $.q.Dst> R = map(Src.class).to($.q.Dst.class).set($.q.Dst::items).from(Src::items," +
    " $.q.ToBag::bag).orElse($.q.ToBag::none);\n" +
    "}",
  };

  @Test
  @DisplayName("an orElse after a step whose result the generated mapper's package cannot name gives its value")
  void anUnnameableStepTakesItsOrElse() throws ReflectiveOperationException {
    final var answers = ChainColumnEdgesTest.bothColumns(PACKAGE + ".cucd", DEFAULTED, (classes, column) -> {
      final var src = classes.get(column + ".p.Src").getConstructors()[0];
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(column + ".p.M").getField("R").get(null);
      return chain.map(src.newInstance((Object) null)) + " " + chain.map(src.newInstance(List.of("a")));
    });
    final var owed = "Dst[items=[none]] Dst[items=[a]]";
    assertTrue(answers.equals(List.of(owed, owed)), answers::toString);
  }

  /**
   * A held bean whose property is a container nested in a class that is not public, which a change
   * fills through a step and an {@code orElse}. A step's refusal is worded by the class it gives,
   * which generated code hands as the class sharing its words where its package cannot name it; for
   * an enum of that kind none does, so the generated path words it {@code not a valid value} where
   * the runtime path lists its constants.
   */
  private static final String[] APPLIED = {
    "$.q.Hid",
    "class Hid { public static class Bag<E> extends java.util.ArrayList<E> {" +
    " private static final long serialVersionUID = 1L; } }",
    "$.q.ToBag",
    "@SuppressWarnings(\"exports\") public final class ToBag { public static Hid.Bag<String> bag(final" +
    " java.util.List<String> in) { final var out = new Hid.Bag<String>(); out.addAll(in); return out; }" +
    " public static Hid.Bag<String> none() { final var out = new Hid.Bag<String>(); out.add(\"none\");" +
    " return out; } }",
    "$.q.Held",
    "@SuppressWarnings(\"exports\") public class Held { private Hid.Bag<String> items; public Held() {}" +
    " public Hid.Bag<String> getItems() { return items; } public void setItems(final Hid.Bag<String> items) {" +
    " this.items = items; } public String toString() { return \"Held\" + items; } }",
    "$.p.Sent",
    "public record Sent(java.util.List<String> items) {}",
    "$.p.M",
    "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
    "import io.github.eschizoid.telescope.conversion.Updater;\n" +
    "public interface M {\n" +
    "  Updater<Sent, $.q.Held> U = apply(Sent.class).to($.q.Held.class).set($.q.Held::getItems)" +
    ".from(Sent::items, $.q.ToBag::bag).orElse($.q.ToBag::none);\n" +
    "}",
  };

  @Test
  @DisplayName("a change through a step whose result the generated class's package cannot name takes its orElse")
  void anUnnameableStepOfAChangeTakesItsOrElse() throws ReflectiveOperationException {
    final var answers = ChainColumnEdgesTest.bothColumns(PACKAGE + ".cuca", APPLIED, (classes, column) -> {
      final var sent = classes.get(column + ".p.Sent").getConstructors()[0];
      final var held = classes.get(column + ".q.Held").getConstructors()[0];
      @SuppressWarnings("unchecked")
      final var change = (Updater<Object, Object>) classes.get(column + ".p.M").getField("U").get(null);
      return (
        change.replace(held.newInstance(), sent.newInstance((Object) null)) +
        " " +
        change.replace(held.newInstance(), sent.newInstance(List.of("a")))
      );
    });
    final var owed = "Held[none] Held[a]";
    assertTrue(answers.equals(List.of(owed, owed)), answers::toString);
  }

  /**
   * A change whose words read through a step giving a container nested in a class that is not
   * public, which a second step then reads: a {@code set} with an {@code orElse}, a {@code
   * setOnce}, and, in the elements an {@code each} changes, the key a {@code matching} names and a
   * {@code set}.
   */
  private static final String[] STEPPED = {
    "$.q.Hid",
    "class Hid { public static class Bag<E> extends java.util.ArrayList<E> {" +
    " private static final long serialVersionUID = 1L; } }",
    "$.q.ToBag",
    "@SuppressWarnings(\"exports\") public final class ToBag { public static Hid.Bag<String> bag(final" +
    " java.util.List<String> in) { final var out = new Hid.Bag<String>(); out.addAll(in); return out; }" +
    " public static int size(final Hid.Bag<String> bag) { return bag.size(); }" +
    " public static String first(final Hid.Bag<String> bag) { return bag.get(0); } }",
    "$.q.Part",
    "public class Part { private String id; private int n; public Part() {} public String getId() { return id; }" +
    " public void setId(final String id) { this.id = id; } public int getN() { return n; }" +
    " public void setN(final int n) { this.n = n; } public String toString() { return id + \"/\" + n; } }",
    "$.q.Held",
    "public class Held { private int n; private int m; private java.util.List<Part> parts = new" +
    " java.util.ArrayList<>(); public Held() {} public int getN() { return n; } public void setN(final int n)" +
    " { this.n = n; } public int getM() { return m; } public void setM(final int m) { this.m = m; } public" +
    " java.util.List<Part> getParts() { return parts; } public void setParts(final java.util.List<Part> parts)" +
    " { this.parts = parts; } public String toString() { return n + \" \" + m + \" \" + parts; } }",
    "$.p.PartSent",
    "public record PartSent(String id, java.util.List<String> items) {}",
    "$.p.Sent",
    "public record Sent(java.util.List<String> items, java.util.List<String> other, java.util.List<PartSent>" +
    " parts) {}",
    "$.p.M",
    "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
    "import io.github.eschizoid.telescope.conversion.Updater;\n" +
    "public interface M {\n" +
    "  Updater<PartSent, $.q.Part> P = apply(PartSent.class).to($.q.Part.class).matching($.q.Part::getId)" +
    ".set($.q.Part::getId).from(PartSent::items, $.q.ToBag::bag, $.q.ToBag::first)" +
    ".set($.q.Part::getN).from(PartSent::items, $.q.ToBag::bag, $.q.ToBag::size).orElse(0);\n" +
    "  Updater<Sent, $.q.Held> U = apply(Sent.class).to($.q.Held.class)" +
    ".set($.q.Held::getN).from(Sent::items, $.q.ToBag::bag, $.q.ToBag::size).orElse(0)" +
    ".setOnce($.q.Held::getM).from(Sent::other, $.q.ToBag::bag, $.q.ToBag::size)" +
    ".each($.q.Held::getParts, P);\n" +
    "}",
  };

  @Test
  @DisplayName("a change's second step reads what a first step gives that the generated class's package cannot name")
  void aSecondStepOfAChangeReadsAnUnnameableValue() throws ReflectiveOperationException {
    final var answers = ChainColumnEdgesTest.bothColumns(PACKAGE + ".cucw", STEPPED, (classes, column) -> {
      final var sent = classes.get(column + ".p.Sent").getConstructors()[0];
      final var part = classes.get(column + ".p.PartSent").getConstructors()[0];
      final var held = classes.get(column + ".q.Held").getConstructors()[0];
      @SuppressWarnings("unchecked")
      final var change = (Updater<Object, Object>) classes.get(column + ".p.M").getField("U").get(null);
      final var parts = List.of(part.newInstance("c", List.of("c", "d", "e")));
      final var filled = sent.newInstance(List.of("a", "b"), List.of("x"), parts);
      final var empty = sent.newInstance(null, null, List.of());
      final var updated = held.newInstance();
      final var replaced = held.newInstance();
      final var emptied = held.newInstance();
      return (
        outcome(() -> change.update(updated, filled)) +
        " | " +
        outcome(() -> change.replace(replaced, filled)) +
        " | " +
        outcome(() -> change.replace(emptied, empty))
      );
    });
    // Both paths give the same answer, the generated one from a class that compiles.
    assertTrue(answers.get(0).equals(answers.get(1)) && !answers.get(0).startsWith("refused: "), answers::toString);
  }

  /** What {@code change} gives, or the class and message of what it throws. */
  private static String outcome(final Supplier<Object> change) {
    try {
      return String.valueOf(change.get());
    } catch (final RuntimeException e) {
      return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  /**
   * {@code files} compiled with the processor and without it, and what the chain of the class
   * {@code M} in {@code chainPack} makes of a source of {@code srcPack} holding {@code ["a"]}, or
   * {@code [["a"]]} where {@code nested}, the generated column first.
   */
  private static List<String> columns(
    final String q,
    final String[] files,
    final String chainPack,
    final String srcPack,
    final boolean nested
  ) throws ReflectiveOperationException {
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final var generated = processed.success()
      ? run(loadedApart(processed), q, chainPack, srcPack, nested)
      : REFUSED + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
    return List.of(
      generated.replace(q + ".", "$.").replace(q, "$"),
      run(loadedApart(plain), q + "r", chainPack, srcPack, nested).replace(q + "r.", "$.")
    );
  }

  @SuppressWarnings("unchecked")
  private static String run(
    final Map<String, Class<?>> classes,
    final String q,
    final String chainPack,
    final String srcPack,
    final boolean nested
  ) throws ReflectiveOperationException {
    final var dot = chainPack.isEmpty() ? "." : "." + chainPack + ".";
    final var srcDot = srcPack.isEmpty() ? "." : "." + srcPack + ".";
    try {
      final var src = classes.get(q + srcDot + "Src");
      final var container = src.getRecordComponents()[0].getType();
      final var items = (List<Object>) (container.isInterface() ? new ArrayList<>() : instance(container));
      items.add(nested ? new ArrayList<>(List.of("a")) : "a");
      final var out = ((Mapper<Object, Object>) classes.get(q + dot + "M").getField("R").get(null)).map(
        src.getConstructors()[0].newInstance(items)
      );
      final var held = out.getClass().getMethod("items").invoke(out);
      return held + " in " + held.getClass().getName();
    } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
      Throwable cause = e;
      while (
        (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
        cause.getCause() != null
      ) {
        cause = cause.getCause();
      }
      return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }
  }

  private static Object instance(final Class<?> container) throws ReflectiveOperationException {
    final var constructor = container.getDeclaredConstructor();
    constructor.setAccessible(true);
    return constructor.newInstance();
  }
}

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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A bean property is read through its getter and written through its setter, and the two can take
 * different types. Where several methods carry the setter's name, the setter is the one Java binds
 * a value of the getter's type to (JLS 15.12.2): first among those taking it without boxing or
 * unboxing, then with either, then by a variable-arity component, the most specific of them. A
 * setter that can take no value of the getter's type, and several no one of which is the most
 * specific, are refused by name; one narrower than the getter takes the values it can, checked as a
 * cast checks them, and refuses the rest in one wording on both paths. What the chosen setter takes
 * decides a null: one taking a primitive refuses it, whatever the getter gives.
 *
 * <p>Each case is a bean {@code Bean} with a {@code count} property under test and a {@code name},
 * filled by the chain {@code map(Src.class).to(Bean.class)} from a record, compiled with the
 * processor and without it, and both paths owe the answer the rule gives. A setter Java does not
 * choose writes a negative count, so a call that reaches it shows.
 */
class ChainSetterChoiceTest {

  /** Words of the refusal for a setter that cannot take a value of the getter's type. */
  private static final String CANNOT_TAKE = "so a value of the property's type cannot be written through it";

  /** Words of the refusal of a pair of property types no rule converts. */
  private static final String NO_RULE = "no rule turns one into the other";

  /** Words of the refusal for setters no single one of which Java binds the value to. */
  private static final String SEVERAL = "has several setters";

  /** How an owed refusal made when the chain is built begins: by the processor, or on first use. */
  private static final String REFUSED = "refused: ";

  /** How an owed refusal begins that both paths make in the same words, on conversion. */
  private static final String SAME = "the same refusal: ";

  /** How an owed refusal of a value begins, on both paths. */
  private static final String NEEDED = "IllegalArgumentException: count: a value is needed here (Bean.count is ";

  private static final String[] CONVERTER = {
    "$.Conv",
    "public final class Conv { public static Integer parse(final String s) { return" +
    " Integer.valueOf(s); } public static Character first(final String s) { return s.charAt(0); }" +
    " public static java.util.List<String> listed(final String s) { return java.util.List.of(s); } }",
  };

  /**
   * One bean: its getter's type, its {@code count} setters, the source record's {@code count} type,
   * the step a word reads it through or null for the property of one name, the source value, and
   * what both paths owe for it and for a null, the latter null where the source cannot hold one.
   */
  private record Case(
    String name,
    String getter,
    String setters,
    String source,
    String step,
    Object value,
    String owed,
    String owedNull
  ) {}

  private static Case byName(final String name, final String type, final String setters, final String owed) {
    return new Case(name, type, setters, type, null, 5, owed, null);
  }

  /** A {@code List<String>} property read by name from a source holding {@code ["e"]}. */
  private static Case listed(final String name, final String setters, final String owed) {
    final var type = "java.util.List<String>";
    return new Case(name, type, setters, type, null, List.of("e"), owed, null);
  }

  private static Case stepped(final String name, final String type, final String setters, final String owedNull) {
    return new Case(name, type, setters, "String", "Conv::parse", "5", "Ada/5", owedNull);
  }

  private static final List<Case> CASES = List.of(
    byName(
      "a String setter behind an int getter",
      "int",
      "public void setCount(final String c) { this.count = -1; }",
      REFUSED + CANNOT_TAKE
    ),
    // A Number may hold what the setter takes, checked as a cast
    // checks it: both paths write it, and refuse another alike.
    byName(
      "an Integer setter behind a Number getter",
      "Number",
      "public void setCount(final Integer c) { count = c; }",
      "Ada/5"
    ),
    new Case(
      "an Integer setter behind a Number getter, given a Long",
      "Number",
      "public void setCount(final Integer c) { count = c; }",
      "Number",
      null,
      5L,
      SAME + "java.lang.Long",
      null
    ),
    byName(
      "a long setter behind an int getter",
      "int",
      "public void setCount(final long c) { count = (int) c; }",
      "Ada/5"
    ),
    byName(
      "a Number setter behind an Integer getter",
      "Integer",
      "public void setCount(final Number c) { count = c == null ? null : c.intValue(); }",
      "Ada/5"
    ),
    byName(
      "an int setter behind an Integer getter",
      "Integer",
      "public void setCount(final int c) { count = c; }",
      "Ada/5"
    ),
    byName(
      "an int overload declared after a String one",
      "int",
      "public void setCount(final String c) { count = -1; }\n" + "  public void setCount(final int c) { count = c; }",
      "Ada/5"
    ),
    byName(
      "a double overload declared before a long one behind an int getter",
      "int",
      "public void setCount(final double c) { count = -2; }\n" +
        "  public void setCount(final long c) { count = (int) c; }",
      "Ada/5"
    ),
    byName(
      "two overloads neither of which takes the getter's type",
      "int",
      "public void setCount(final String c) { count = -1; }\n" +
        "  public void setCount(final java.util.Date c) { count = -3; }",
      REFUSED + SEVERAL
    ),
    byName(
      "an Integer and a Long overload behind a Number getter",
      "Number",
      "public void setCount(final Integer c) { count = c; }\n" + "  public void setCount(final Long c) { count = c; }",
      REFUSED + SEVERAL
    ),
    byName(
      "an int and an Integer overload behind an int getter",
      "int",
      "public void setCount(final int c) { count = c; }\n" + "  public void setCount(final Integer c) { count = -1; }",
      "Ada/5"
    ),
    byName(
      "a long overload declared before an Integer one behind an int getter",
      "int",
      "public void setCount(final long c) { count = (int) c; }\n" +
        "  public void setCount(final Integer c) { count = -1; }",
      "Ada/5"
    ),
    byName(
      "an Integer overload declared before a long one behind an int getter",
      "int",
      "public void setCount(final Integer c) { count = -1; }\n" +
        "  public void setCount(final long c) { count = (int) c; }",
      "Ada/5"
    ),
    byName(
      "an Object and a long overload behind an int getter",
      "int",
      "public void setCount(final Object c) { count = -1; }\n" +
        "  public void setCount(final long c) { count = (int) c; }",
      "Ada/5"
    ),
    new Case(
      "an int overload declared before an Object one behind an Integer getter",
      "Integer",
      "public void setCount(final int c) { count = -1; }\n" +
        "  public void setCount(final Object c) { count = (Integer) c; }",
      "Integer",
      null,
      5,
      "Ada/5",
      "Ada/null"
    ),
    new Case(
      "an Object overload declared before an int one behind an Integer getter",
      "Integer",
      "public void setCount(final Object c) { count = (Integer) c; }\n" +
        "  public void setCount(final int c) { count = -1; }",
      "Integer",
      null,
      5,
      "Ada/5",
      "Ada/null"
    ),
    new Case(
      "an int and an Object overload behind an Integer getter, from an int",
      "Integer",
      "public void setCount(final int c) { count = -1; }\n" +
        "  public void setCount(final Object c) { count = (Integer) c; }",
      "int",
      null,
      5,
      "Ada/5",
      null
    ),
    byName(
      "a variable-arity int setter behind an int getter",
      "int",
      "public void setCount(final int... c) { count = c.length == 1 ? c[0] : -4; }",
      "Ada/5"
    ),
    byName(
      "a variable-arity int setter behind an Integer getter",
      "Integer",
      "public void setCount(final int... c) { count = c.length == 1 ? c[0] : -4; }",
      "Ada/5"
    ),
    byName(
      "a variable-arity int overload beside a String one behind an int getter",
      "int",
      "public void setCount(final String c) { count = -1; }\n" +
        "  public void setCount(final int... c) { count = c.length == 1 ? c[0] : -4; }",
      "Ada/5"
    ),
    byName(
      "a generic overload declared before an int one behind an Integer getter",
      "Integer",
      "public <T> void setCount(final T c) { count = (Integer) c; }\n" +
        "  public void setCount(final int c) { count = -1; }",
      "Ada/5"
    ),
    byName(
      "a generic overload declared after an int one behind an Integer getter",
      "Integer",
      "public void setCount(final int c) { count = -1; }\n" +
        "  public <T> void setCount(final T c) { count = (Integer) c; }",
      "Ada/5"
    ),
    // A variable-arity method is chosen only where no overload takes the value, boxed or not.
    byName(
      "a Long and a variable-arity long overload behind an int getter",
      "int",
      "public void setCount(final Long c) { count = -1; }\n" +
        "  public void setCount(final long... c) { count = c.length == 1 ? (int) c[0] : -4; }",
      "Ada/5"
    ),
    byName(
      "a Number and a variable-arity long overload behind an int getter",
      "int",
      "public void setCount(final Number c) { count = c.intValue(); }\n" +
        "  public void setCount(final long... c) { count = -4; }",
      "Ada/5"
    ),
    // Type arguments decide whether a setter takes the value, as they decide it for Java.
    listed(
      "a List<Integer> setter behind a List<String> getter",
      "public void setCount(final java.util.List<Integer> c) { count = null; }",
      REFUSED + CANNOT_TAKE
    ),
    listed(
      "a List<Integer> and a Collection<String> overload behind a List<String> getter",
      "public void setCount(final java.util.List<Integer> c) { count = null; }\n" +
        "  public void setCount(final java.util.Collection<String> c) { count = new java.util.ArrayList<>(c); }",
      "Ada/[e]"
    ),
    listed(
      "a Collection<String> and a List<? extends CharSequence> overload behind a List<String> getter",
      "public void setCount(final java.util.Collection<String> c) { count = null; }\n" +
        "  public void setCount(final java.util.List<? extends CharSequence> c) { count = null; }",
      REFUSED + SEVERAL
    ),
    // Arguments the getter leaves open are judged by the value the source hands the setter. A
    // source of another type than the getter's is a pair no rule converts, refused before
    // that.
    new Case(
      "a List<String> setter behind an Object getter, from a List<String>",
      "Object",
      "public void setCount(final java.util.List<String> c) { count = c; }",
      "java.util.List<String>",
      null,
      List.of("e"),
      REFUSED + NO_RULE,
      null
    ),
    new Case(
      "a List<String> setter behind an Object getter, from an Object",
      "Object",
      "public void setCount(final java.util.List<String> c) { count = c; }",
      "Object",
      null,
      List.of("e"),
      REFUSED + CANNOT_TAKE,
      null
    ),
    new Case(
      "a step giving a List<String> into a List<String> setter behind an Object getter",
      "Object",
      "public void setCount(final java.util.List<String> c) { count = c; }",
      "String",
      "Conv::listed",
      "5",
      "Ada/[5]",
      null
    ),
    new Case(
      "a List<Number> setter behind a List<? extends Number> getter, from a List<Number>",
      "java.util.List<? extends Number>",
      "public void setCount(final java.util.List<Number> c) { count = c; }",
      "java.util.List<Number>",
      null,
      List.of(1),
      REFUSED + NO_RULE,
      null
    ),
    new Case(
      "a List<Number> setter behind a List<? extends Number> getter, from a List<? extends Number>",
      "java.util.List<? extends Number>",
      "public void setCount(final java.util.List<Number> c) { count = c; }",
      "java.util.List<? extends Number>",
      null,
      List.of(1),
      REFUSED + CANNOT_TAKE,
      null
    ),
    new Case(
      "a Comparable<Integer> setter behind a String getter",
      "String",
      "public void setCount(final Comparable<Integer> c) { count = \"-1\"; }",
      "String",
      null,
      "s",
      REFUSED + CANNOT_TAKE,
      null
    ),
    new Case(
      "a Comparable<Integer> and an Object overload behind a String getter",
      "String",
      "public void setCount(final Comparable<Integer> c) { count = \"-1\"; }\n" +
        "  public void setCount(final Object c) { count = (String) c; }",
      "String",
      null,
      "s",
      "Ada/s",
      "Ada/null"
    ),
    // What the chosen setter takes decides a null, not what the getter gives.
    new Case(
      "an int setter behind an Integer getter, given a null",
      "Integer",
      "public void setCount(final int c) { count = c; }",
      "Integer",
      null,
      5,
      "Ada/5",
      NEEDED + "an int)"
    ),
    new Case(
      "a long setter behind an Integer getter, given a null",
      "Integer",
      "public void setCount(final long c) { count = (int) c; }",
      "Integer",
      null,
      5,
      "Ada/5",
      NEEDED + "a long)"
    ),
    new Case(
      "a variable-arity int setter behind an Integer getter, given a null",
      "Integer",
      "public void setCount(final int... c) { count = c.length == 1 ? c[0] : -4; }",
      "Integer",
      null,
      5,
      "Ada/5",
      NEEDED + "an int)"
    ),
    new Case(
      "a variable-arity int and a long overload behind an Integer getter, given a null",
      "Integer",
      "public void setCount(final int... c) { count = -4; }\n" +
        "  public void setCount(final long c) { count = (int) c; }",
      "Integer",
      null,
      5,
      "Ada/5",
      NEEDED + "a long)"
    ),
    new Case(
      "a long setter behind a Long getter, given a null",
      "Long",
      "public void setCount(final long c) { count = c; }",
      "Long",
      null,
      5L,
      "Ada/5",
      NEEDED + "a long)"
    ),
    // A step's result is written as a value of the getter's type,
    // through the setter Java binds that type to.
    stepped(
      "a step into an int getter with int and Integer setters",
      "int",
      "public void setCount(final int c) { count = c; }\n" + "  public void setCount(final Integer c) { count = -1; }",
      NEEDED + "an int)"
    ),
    stepped(
      "a step into an int getter with long and Integer setters",
      "int",
      "public void setCount(final long c) { count = (int) c; }\n" +
        "  public void setCount(final Integer c) { count = -1; }",
      NEEDED + "a long)"
    ),
    stepped(
      "a step into an int getter with Object and long setters",
      "int",
      "public void setCount(final Object c) { count = -1; }\n" +
        "  public void setCount(final long c) { count = (int) c; }",
      NEEDED + "a long)"
    ),
    stepped(
      "a step into an Integer getter with one variable-arity int setter",
      "Integer",
      "public void setCount(final int... c) { count = c.length == 1 ? c[0] : -4; }",
      NEEDED + "an int)"
    ),
    stepped(
      "a step into an int getter with variable-arity int and String setters",
      "int",
      "public void setCount(final int... c) { count = c.length == 1 ? c[0] : -4; }\n" +
        "  public void setCount(final String c) { count = -1; }",
      NEEDED + "an int)"
    ),
    stepped(
      "a step into an Integer getter with int and Object setters",
      "Integer",
      "public void setCount(final int c) { count = -1; }\n" +
        "  public void setCount(final Object c) { count = (Integer) c; }",
      "Ada/null"
    ),
    new Case(
      "a step into a char getter with int and long setters",
      "char",
      "public void setCount(final int c) { count = (char) c; }\n" +
        "  public void setCount(final long c) { count = 'x'; }",
      "String",
      "Conv::first",
      "c",
      "Ada/c",
      null
    ),
    new Case(
      "a step into an int getter with two setters neither of which takes it",
      "int",
      "public void setCount(final String c) { count = -1; }\n" +
        "  public void setCount(final java.util.Date c) { count = -3; }",
      "String",
      "Conv::parse",
      "5",
      REFUSED + SEVERAL,
      null
    ),
    new Case(
      "a step into an int getter with a String setter",
      "int",
      "public void setCount(final String c) { count = -1; }",
      "String",
      "Conv::parse",
      "5",
      REFUSED + CANNOT_TAKE,
      null
    ),
    stepped(
      "a step into an int getter with Long and variable-arity long setters",
      "int",
      "public void setCount(final Long c) { count = -1; }\n" +
        "  public void setCount(final long... c) { count = c.length == 1 ? (int) c[0] : -4; }",
      NEEDED + "a long)"
    )
  );

  @Test
  @DisplayName("a chain fills a bean property through the setter Java binds its getter's type to, or is refused")
  void aChainWritesThroughTheSetterJavaBinds() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var chain =
        "  Mapper<Src, Bean> R = map(Src.class).to(Bean.class)" +
        (c.step() == null ? "" : ".set(Bean::getCount).from(Src::count, " + c.step() + ")") +
        ";\n";
      final var files = join(
        CONVERTER,
        new String[] { "$.Src", "public record Src(" + c.source() + " count, String name) {}", "$.Bean", bean(c) },
        holder("M", chain)
      );
      final var q = PACKAGE + ".csc" + index++;
      final var answers = bothColumns(q, files, (classes, column) -> filled(classes, column, c.value()));
      final var nulls =
        c.owedNull() == null ? null : bothColumns(q + "n", files, (classes, column) -> filled(classes, column, null));
      if (!owes(c.owed(), answers)) failures.add(c.name() + ": owed " + c.owed() + ", got " + answers);
      if (nulls != null && !owes(c.owedNull(), nulls)) {
        failures.add(c.name() + ", a null: owed " + c.owedNull() + ", got " + nulls);
      }
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /** The cases whose bean a chain can read by name: every case but those through a step. */
  private static final List<Case> SOURCES = CASES.stream()
    .filter(c -> c.step() == null)
    .toList();

  @Test
  @DisplayName("a bean a chain only reads is never refused for its setters")
  void aBeanReadAsASourceIsNotRefusedForItsSetters() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : SOURCES) {
      final var files = join(
        new String[] { "$.Bean", bean(c), "$.Dst", "public record Dst(" + c.getter() + " count, String name) {}" },
        holder("M", "  Mapper<Bean, Dst> R = map(Bean.class).to(Dst.class);\n")
      );
      final var answers = bothColumns(PACKAGE + ".csr" + index++, files, (classes, column) -> {
        try {
          final var bean = classes.get(column + ".Bean").getConstructor().newInstance();
          bean.getClass().getMethod("setName", String.class).invoke(bean, "Ada");
          return String.valueOf(chain(classes, column).map(bean)).replace(column + ".", "$.");
        } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
          return refusal(e, column);
        }
      });
      final var owed = "Dst[count=" + (c.getter().equals("int") ? "0" : "null") + ", name=Ada]";
      if (!answers.equals(List.of(owed, owed))) failures.add(c.name() + ": owed " + owed + ", got " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /**
   * Whether both paths owe {@code owed}: a refusal made when the chain is built, by the processor
   * and on the runtime path's first use, holding its words; a refusal on conversion in the same
   * words on both paths; a refused value in the same words on both paths; or the bean.
   */
  private static boolean owes(final String owed, final List<String> answers) {
    if (owed.startsWith(SAME)) {
      return (
        answers.get(0).equals(answers.get(1)) &&
        !answers.get(0).startsWith("not a refusal") &&
        answers.get(0).contains("'count'") &&
        answers.get(0).contains(owed.substring(SAME.length()))
      );
    }
    if (owed.startsWith(REFUSED)) {
      final var words = owed.substring(REFUSED.length());
      final var runtime = answers.get(1);
      return (
        answers.get(0).startsWith(REFUSED) &&
        answers.get(0).contains(words) &&
        (runtime.startsWith("IllegalStateException: ") || runtime.startsWith("IllegalArgumentException: ")) &&
        runtime.contains(words)
      );
    }
    return answers.stream().allMatch(a -> a.startsWith(owed) && (owed.startsWith("Ada/") ? a.equals(owed) : true));
  }

  /** The bean the chain fills from a record holding {@code value} and {@code "Ada"}, or why not. */
  private static String filled(final Map<String, Class<?>> classes, final String column, final Object value) {
    try {
      final var source = classes.get(column + ".Src").getConstructors()[0].newInstance(value, "Ada");
      final var out = chain(classes, column).map(source);
      return out.getClass().getMethod("getName").invoke(out) + "/" + out.getClass().getMethod("getCount").invoke(out);
    } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
      return refusal(e, column);
    }
  }

  /**
   * A refusal in telescope's words, as the kind of exception it is and its message: a refused value
   * is an {@code IllegalArgumentException} of a class of telescope's own, and a class cast in
   * telescope's words its check of a value against the member that writes it. Anything else thrown
   * answers as itself, which no case owes.
   */
  private static String refusal(final Throwable thrown, final String column) {
    var cause = thrown;
    while (
      (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
      cause.getCause() != null
    ) {
      cause = cause.getCause();
    }
    final String name;
    if (cause instanceof IllegalArgumentException) name = "IllegalArgumentException";
    else if (cause instanceof IllegalStateException) name = "IllegalStateException";
    else if (cause instanceof ClassCastException && String.valueOf(cause.getMessage()).startsWith("Deep map:")) {
      name = "ClassCastException";
    } else name = "not a refusal " + cause.getClass().getName();
    return (name + ": " + cause.getMessage()).replace(column + ".", "$.");
  }

  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> chain(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    return (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
  }

  /** The case's bean: a {@code count} of its getter's type with its setters, and a {@code name}. */
  private static String bean(final Case c) {
    return (
      "public class Bean {\n  private " +
      c.getter() +
      " count;\n  private String name;\n  public Bean() {}\n  public " +
      c.getter() +
      " getCount() { return count; }\n  " +
      c.setters() +
      "\n  public String getName() { return name; }\n" +
      "  public void setName(final String name) { this.name = name; }\n}\n"
    );
  }
}

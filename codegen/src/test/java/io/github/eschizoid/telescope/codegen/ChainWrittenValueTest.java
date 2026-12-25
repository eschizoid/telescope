package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.loadedApart;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A value a chain fixes with {@code set(T::v).to(value)}: a literal is written into the generated
 * mapper as it is, so it has to stay one the property's own write takes, as a {@code long} keeps
 * its suffix and a {@code byte} or a {@code short} its cast, since a method's argument takes no
 * narrowing of an {@code int}. {@code to(null)} leaves a property empty on purpose, a primitive at
 * its default, whose literal reaches a constructor parameter or a setter the same way. Each case is
 * compiled with the processor and without it, and both paths owe the value the rule gives; the
 * generated mapper is also held to writing a literal rather than reading it from the chain, which
 * it does for any other expression.
 */
class ChainWrittenValueTest {

  /** One value: the property's type, the value as written in the chain, and the target owed. */
  private record Fixed(String type, String value, String owed) {
    /**
     * Whether the value is a literal, or a cast of one, which the generated mapper writes as it is;
     * any other expression it reads from the chain, where it was made once.
     */
    boolean literal() {
      return !value.contains("0x");
    }
  }

  private static final List<Fixed> CONSTANTS = List.of(
    new Fixed("boolean", "true", "true"),
    new Fixed("Boolean", "true", "true"),
    new Fixed("int", "42", "42"),
    new Fixed("Integer", "42", "42"),
    new Fixed("int", "-42", "-42"),
    new Fixed("long", "42L", "42"),
    new Fixed("Long", "42L", "42"),
    new Fixed("long", "4_000_000_000L", "4000000000"),
    new Fixed("short", "(short) 7", "7"),
    new Fixed("Short", "(short) 7", "7"),
    new Fixed("byte", "(byte) 7", "7"),
    new Fixed("Byte", "(byte) -7", "-7"),
    new Fixed("short", "(short) -0x7", "-7"),
    new Fixed("double", "1.5", "1.5"),
    new Fixed("Double", "1.5", "1.5"),
    new Fixed("float", "1.5f", "1.5"),
    new Fixed("Float", "1.5f", "1.5"),
    new Fixed("char", "'x'", "x"),
    new Fixed("Character", "'x'", "x"),
    new Fixed("String", "\"hi\"", "hi")
  );

  /** The default each primitive takes from {@code to(null)}, as the record prints it. */
  private static final Map<String, String> DEFAULTS = Map.of(
    "byte",
    "0",
    "short",
    "0",
    "char",
    "\0",
    "int",
    "0",
    "long",
    "0",
    "float",
    "0.0",
    "double",
    "0.0",
    "boolean",
    "false"
  );

  @Test
  @DisplayName("a value a chain fixes is the property's value on both paths, written as a literal its write" + " takes")
  void aFixedValueIsWrittenAsALiteral() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CONSTANTS) {
      final var files = join(
        new String[] {
          "$.S",
          "public record S(String name) {}",
          "$.T",
          "public record T(String name, " + c.type() + " v) {}",
        },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class).set(T::v).to(" + c.value() + ");\n")
      );
      final var owed = "T[name=n, v=" + c.owed() + "]";
      final var q = PACKAGE + ".cwv" + index++;
      final var answers = columns(q, files, c.literal());
      if (!answers.equals(List.of(owed, owed))) failures.add(
        c.type() + " " + c.value() + ": owed " + owed + ", got " + answers
      );
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  @Test
  @DisplayName("to(null) leaves a primitive at its default, through a constructor parameter and through a" + " setter")
  void toNullLeavesAPrimitiveAtItsDefault() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var e : DEFAULTS.entrySet()) {
      final var type = e.getKey();
      final var record = join(
        new String[] {
          "$.S",
          "public record S(String name) {}",
          "$.T",
          "public record T(String name, " + type + " v) {}",
        },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class).set(T::v).to(null);\n")
      );
      final var bean = join(
        new String[] {
          "$.S",
          "public record S(String name) {}",
          "$.T",
          "public class T { private String name; private " +
          type +
          " v; public String getName() { return name; } public void setName(final" +
          " String n) { name = n; } public " +
          type +
          " getV() { return v; } public void setV(final " +
          type +
          " v) { this.v = v; } public String toString() { return \"T[name=\" + name +" +
          " \", v=\" + v + \"]\"; } }",
        },
        holder("M", "  Mapper<S, T> R = map(S.class).to(T.class).set(T::getV).to(null);\n")
      );
      final var owed = "T[name=n, v=" + e.getValue() + "]";
      for (final var files : List.of(record, bean)) {
        final var answers = columns(PACKAGE + ".cwd" + index++, files, true);
        if (!answers.equals(List.of(owed, owed))) failures.add(type + ": owed " + owed + ", got " + answers);
      }
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  @Test
  @DisplayName("to(null) on a long property with an int and a long setter writes its default through the" + " long one")
  void aDefaultReachesTheSetterJavaBindsTheGettersTypeTo() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.S",
        "public record S(String name) {}",
        "$.T",
        "public class T { private String name; private long v = 9; public String getName() {" +
        " return name; } public void setName(final String n) { name = n; } public long" +
        " getV() { return v; } public void setV(final int v) { this.v = -1; } public" +
        " void setV(final long v) { this.v = v; } public String toString() { return" +
        " \"T[name=\" + name + \", v=\" + v + \"]\"; } }",
      },
      holder("M", "  Mapper<S, T> R = map(S.class).to(T.class).set(T::getV).to(null);\n")
    );
    final var owed = "T[name=n, v=0]";
    final var answers = columns(PACKAGE + ".cwl", files, true);
    assertTrue(answers.equals(List.of(owed, owed)), () -> "owed " + owed + ", got " + answers);
  }

  /**
   * {@code files} compiled with the processor and without it, and what the chain {@code M.R} makes
   * of {@code S("n")} on each, the generated column first. Where {@code literal}, the generated
   * column owes a mapper that writes the fixed value itself: one that reads it from the chain
   * answers as such.
   */
  private static List<String> columns(final String q, final String[] files, final boolean literal)
    throws ReflectiveOperationException {
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final String generated;
    if (!processed.success()) {
      generated = "refused: " + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
    } else if (
      literal &&
      processed
        .generated()
        .values()
        .stream()
        .anyMatch(text -> text.contains("MapChain.given("))
    ) {
      generated = "reads the value from the chain";
    } else {
      generated = run(loadedApart(processed), q);
    }
    return List.of(generated.replace(q + ".", "$."), run(loadedApart(plain), q + "r").replace(q + "r.", "$."));
  }

  @SuppressWarnings("unchecked")
  private static String run(final Map<String, Class<?>> classes, final String q) throws ReflectiveOperationException {
    try {
      final var source = classes.get(q + ".S").getConstructors()[0].newInstance("n");
      return String.valueOf(((Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null)).map(source));
    } catch (final InvocationTargetException | RuntimeException | ExceptionInInitializerError e) {
      var cause = (Throwable) e;
      while (cause.getCause() != null && !(cause instanceof IllegalStateException)) cause = cause.getCause();
      return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }
  }
}

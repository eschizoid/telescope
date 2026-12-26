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
 * Words that name a property through a getter a superclass declares: written {@code Sub::getName}
 * or {@code Base::getName}, on the target or the source, from an abstract, a concrete or a generic
 * base. A word binds to the class the chain names, never to the class declaring the getter, so the
 * target keeps its own class and every property the base lacks. Each case is a chain over these
 * classes, compiled with the processor and without it, and both paths owe the same target.
 */
class ChainInheritedPropertiesTest {

  private static final String REFUSED = "refused: ";

  /** An opened bean class {@code name}, with a getter and a setter for each {@code "type name"}. */
  private static String bean(final String name, final String parent, final String[] properties) {
    final var out = new StringBuilder("public class " + name + (parent == null ? "" : " extends " + parent) + " {");
    for (final var property : properties) {
      final var type = property.substring(0, property.indexOf(' '));
      final var p = property.substring(property.indexOf(' ') + 1);
      final var cap = Character.toUpperCase(p.charAt(0)) + p.substring(1);
      out
        .append(" private ")
        .append(type)
        .append(' ')
        .append(p)
        .append("; public ")
        .append(type)
        .append(" get")
        .append(cap)
        .append("() { return ")
        .append(p)
        .append("; } public void set")
        .append(cap)
        .append('(')
        .append(type)
        .append(" v) { ")
        .append(p)
        .append(" = v; }");
    }
    return out.toString();
  }

  /** {@code bean} closed with a {@code toString} showing {@code shown}, its own and inherited. */
  private static String shown(final String opened, final String name, final String... shown) {
    final var parts = new StringBuilder();
    for (final var p : shown) {
      final var cap = Character.toUpperCase(p.charAt(0)) + p.substring(1);
      parts
        .append(parts.isEmpty() ? "" : " + \", \" + ")
        .append('"')
        .append(p)
        .append("=\" + get")
        .append(cap)
        .append("()");
    }
    return opened + " public String toString() { return \"" + name + "[\" + " + parts + " + \"]\"; } }";
  }

  private static final String[] MODELS = {
    "$.AB",
    bean("AB", null, new String[] { "String name", "String code" }).replace(
      "public class AB",
      "public abstract class AB"
    ) +
    " }",
    "$.Sub",
    shown(bean("Sub", "AB", new String[] { "String tag" }), "Sub", "name", "code", "tag"),
    "$.CB",
    bean("CB", null, new String[] { "String name" }) + " }",
    "$.CSub",
    shown(bean("CSub", "CB", new String[] { "int n" }), "CSub", "name", "n"),
    "$.GB",
    "public class GB<T> { private T name; public T getName() { return name; } public void setName(T v) { name = v; } }",
    "$.GSub",
    shown(bean("GSub", "GB<String>", new String[] { "int n" }), "GSub", "name", "n"),
    "$.HB",
    bean("HB", null, new String[] { "Sub entry" }).replace("public class HB", "public abstract class HB") + " }",
    "$.HSub",
    bean("HSub", "HB", new String[] { "String note" }) + " }",
    "$.HShown",
    shown(bean("HShown", "HB", new String[] { "String note" }), "HShown", "entry", "note"),
    "$.Ren",
    "public record Ren(String label, String key, String tag) {}",
    "$.Flat",
    "public record Flat(String name, String code, String tag) {}",
    "$.Box",
    "public record Box(Flat item, String note) {}",
    "$.Seven",
    "public record Seven(int n) {}",
  };

  /**
   * One case: the chain's field, its declaration after {@code =}, the source it maps, and the owed
   * answer.
   */
  private record Case(String name, String field, String chain, Input input, String owed) {}

  @FunctionalInterface
  private interface Input {
    Object of(Map<String, Class<?>> classes, String q) throws ReflectiveOperationException;
  }

  private static Object record(final Map<String, Class<?>> classes, final String name, final Object... arguments)
    throws ReflectiveOperationException {
    return classes.get(name).getConstructors()[0].newInstance(arguments);
  }

  private static Object sub(final Map<String, Class<?>> classes, final String q) throws ReflectiveOperationException {
    final var sub = classes.get(q + ".Sub").getConstructor().newInstance();
    for (final var p : new String[][] { { "setName", "ann" }, { "setCode", "k1" }, { "setTag", "t" } }) {
      sub.getClass().getMethod(p[0], String.class).invoke(sub, p[1]);
    }
    return sub;
  }

  private static final Input REN = (classes, q) -> record(classes, q + ".Ren", "ann", "k1", "t");
  private static final Input SEVEN = (classes, q) -> record(classes, q + ".Seven", 7);

  private static final List<Case> CASES = List.of(
    new Case(
      "words through the subclass's inherited getters, on the target",
      "Mapper<Ren, Sub> R",
      "map(Ren.class).to(Sub.class).set(Sub::getName).from(Ren::label).set(Sub::getCode).from(Ren::key)",
      REN,
      "Sub[name=ann, code=k1, tag=t] in $.Sub"
    ),
    new Case(
      "words through the abstract base's getters, on the target",
      "Mapper<Ren, Sub> R",
      "map(Ren.class).to(Sub.class).set(AB::getName).from(Ren::label).set(AB::getCode).from(Ren::key)",
      REN,
      "Sub[name=ann, code=k1, tag=t] in $.Sub"
    ),
    new Case(
      "words reading through the subclass's and the base's inherited getters, on the source",
      "Mapper<Sub, Ren> R",
      "map(Sub.class).to(Ren.class).set(Ren::label).from(AB::getName).set(Ren::key).from(Sub::getCode)",
      ChainInheritedPropertiesTest::sub,
      "Ren[label=ann, key=k1, tag=t] in $.Ren"
    ),
    new Case(
      "a step after an inherited getter, on the source",
      "Mapper<Sub, Ren> R",
      "map(Sub.class).to(Ren.class).set(Ren::label).from(AB::getName).set(Ren::key).from(AB::getCode, String::toUpperCase)",
      ChainInheritedPropertiesTest::sub,
      "Ren[label=ann, key=K1, tag=t] in $.Ren"
    ),
    new Case(
      "a nested value read through an abstract base's getter and converted by a named mapper",
      "Mapper<HSub, Box> R",
      "map(HSub.class).to(Box.class).set(Box::item).from(HB::getEntry, FLAT)",
      (classes, q) -> {
        final var holder = classes.get(q + ".HSub").getConstructor().newInstance();
        holder.getClass().getMethod("setEntry", classes.get(q + ".Sub")).invoke(holder, sub(classes, q));
        holder.getClass().getMethod("setNote", String.class).invoke(holder, "x");
        return holder;
      },
      "Box[item=Flat[name=ann, code=k1, tag=t], note=x] in $.Box"
    ),
    new Case(
      "a value converted by a named mapper into an abstract base's property, on the target",
      "Mapper<Box, HShown> R",
      "map(Box.class).to(HShown.class).set(HB::getEntry).from(Box::item, SUB)",
      (classes, q) -> record(classes, q + ".Box", record(classes, q + ".Flat", "ann", "k1", "t"), "x"),
      "HShown[entry=Sub[name=ann, code=k1, tag=t], note=x] in $.HShown"
    ),
    new Case(
      "a fixed value through a concrete base's getter",
      "Mapper<Seven, CSub> R",
      "map(Seven.class).to(CSub.class).set(CB::getName).to(\"fixed\")",
      SEVEN,
      "CSub[name=fixed, n=7] in $.CSub"
    ),
    new Case(
      "a fixed value through a generic base's getter, its variable fixed by the subclass",
      "Mapper<Seven, GSub> R",
      "map(Seven.class).to(GSub.class).set(GB<String>::getName).to(\"fixed\")",
      SEVEN,
      "GSub[name=fixed, n=7] in $.GSub"
    ),
    new Case(
      "a value from a source method through a concrete base's getter",
      "Mapper<Seven, CSub> R",
      "map(Seven.class).to(CSub.class).set(CB::getName).from(Seven::toString)",
      SEVEN,
      "CSub[name=Seven[n=7], n=7] in $.CSub"
    ),
    new Case(
      "an abstract base as the target, which nothing can build",
      "Mapper<Ren, AB> R",
      "map(Ren.class).to(AB.class).set(AB::getName).from(Ren::label).set(AB::getCode).from(Ren::key)",
      REN,
      REFUSED + "M.R cannot make an AB: it is abstract"
    )
  );

  @Test
  @DisplayName("a word through a base's getter binds to the class the chain names, keeping its class and the rest")
  void aWordThroughABaseGetterBindsToTheChainsClass() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      final var files = join(
        MODELS,
        holder(
          "M",
          "  Mapper<Sub, Flat> FLAT = map(Sub.class).to(Flat.class);\n",
          "  Mapper<Flat, Sub> SUB = map(Flat.class).to(Sub.class);\n",
          "  " + c.field() + " = " + c.chain() + ";\n"
        )
      );
      final var field = c.field().substring(c.field().lastIndexOf(' ') + 1);
      final var answers = bothColumns(PACKAGE + ".cip" + index++, files, (classes, q) ->
        answer(classes, q, field, c.input().of(classes, q))
      );
      final var held = c.owed().startsWith(REFUSED)
        ? answers.stream().allMatch(a -> a.startsWith(REFUSED) && a.contains(c.owed().substring(REFUSED.length())))
        : answers.equals(List.of(c.owed(), c.owed()));
      if (!held) failures.add(c.name() + ": " + answers);
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /** {@code M.field} applied to {@code input}, with the class it built, or what refused it. */
  @SuppressWarnings("unchecked")
  private static String answer(
    final Map<String, Class<?>> classes,
    final String q,
    final String field,
    final Object input
  ) {
    try {
      final var out = ((Mapper<Object, Object>) classes.get(q + ".M").getField(field).get(null)).map(input);
      return (out + " in " + out.getClass().getName()).replace(q + ".", "$.");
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

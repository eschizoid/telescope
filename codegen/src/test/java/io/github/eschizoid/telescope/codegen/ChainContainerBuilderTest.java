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
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A container class a chain cannot construct is reached through its static {@code builder()}, and
 * only where that is a route: {@code builder()} public and static, its {@code build()} public,
 * taking nothing and giving the declared class, on a builder type the generated mapper's package
 * can name, and the container promising no order a builder cannot be handed. A class with a
 * constructor is built through it, whatever builder it also has; one with neither is refused by
 * name. Each case is the chain {@code map(Src.class).to(Tgt.class)} over records holding the
 * container as {@code items}, in a list, a set and a map of records that convert, compiled with
 * every lint, with the processor and without it; the generated mapper raises no warning.
 */
class ChainContainerBuilderTest {

  private static final String REFUSED = "refused: ";

  /** Words of the refusal for a container class nothing can build. */
  private static final String NO_INSTANCE = "has no instance of its own";

  /**
   * One family: the label, its type parameters, the JDK class each container extends, its raw
   * arguments.
   */
  private record Family(String label, String params, String base, String raw, String src, String tgt) {}

  private static final List<Family> FAMILIES = List.of(
    new Family("List", "E", "java.util.ArrayList", "Object", "SA", "SB"),
    new Family("Set", "E", "java.util.LinkedHashSet", "Object", "SA", "SB"),
    new Family("Map", "K, V", "java.util.HashMap", "Object, Object", "String, SA", "String, SB")
  );

  /**
   * One container: its class {@code C}, declared from a template over the family ({@code %1$s} the
   * label, {@code %2$s} the parameters, {@code %3$s} the base, {@code %4$s} the raw arguments), and
   * the class the target's container is owed as, or a refusal.
   */
  private record Case(String name, String declaration, String owed) {}

  private static final String IMPL =
    " public static final class Impl<%2$s> extends C<%2$s> { private static final long serialVersionUID = 1L; }";

  private static String abstractWith(final String builder) {
    return (
      "public abstract class C<%2$s> extends %3$s<%2$s> { private static final long serialVersionUID = 1L;" +
      " protected C() {}" +
      IMPL +
      " " +
      builder +
      " }"
    );
  }

  private static final List<Case> CASES = List.of(
    new Case(
      "a final class whose constructor is private, reached through its builder",
      "public final class C<%2$s> extends %3$s<%2$s> { private static final long serialVersionUID = 1L; private C() {}" +
        " public static Builder builder() { return new Builder(); }" +
        " public static final class Builder { public C<%4$s> build() { return new C<>(); } } }",
      "$.C"
    ),
    new Case(
      "a builder that inherits build() from a base",
      abstractWith(
        "public abstract static class BaseBuilder { public C<%4$s> build() { return new Impl<>(); } }" +
          " public static final class Builder extends BaseBuilder {}" +
          " public static Builder builder() { return new Builder(); }"
      ),
      "$.C$Impl"
    ),
    new Case(
      "a generic builder whose build() gives its type argument",
      abstractWith(
        "public static Builder<C<%4$s>> builder() { return new Builder<>(); }" +
          " public static final class Builder<T> { @SuppressWarnings(\"unchecked\") public T build() {" +
          " return (T) new Impl<>(); } }"
      ),
      "$.C$Impl"
    ),
    new Case(
      "a generic builder whose argument is a wildcard bounded by the container",
      abstractWith(
        "public static Builder<? extends C<%4$s>> builder() { return new Builder<>(); }" +
          " public static class Builder<T> { @SuppressWarnings(\"unchecked\") public T build() {" +
          " return (T) new Impl<>(); } }"
      ),
      "$.C$Impl"
    ),
    new Case(
      "a generic builder whose argument is a type variable bounded by the container",
      abstractWith(
        "public static <B extends C<%4$s>> Builder<B> builder() { return new Builder<>(); }" +
          " public static class Builder<T> { @SuppressWarnings(\"unchecked\") public T build() {" +
          " return (T) new Impl<>(); } }"
      ),
      "$.C$Impl"
    ),
    new Case(
      "a builder class fixing a generic builder's argument to the container",
      abstractWith(
        "public static BagBuilder builder() { return new BagBuilder(); }" +
          " public static class Builder<T> { @SuppressWarnings(\"unchecked\") public T build() {" +
          " return (T) new Impl<>(); } }" +
          " public static final class BagBuilder extends Builder<C<%4$s>> {}"
      ),
      "$.C$Impl"
    ),
    new Case(
      "a generic builder used raw, whose build() gives an Object",
      abstractWith(
        "@SuppressWarnings(\"rawtypes\") public static Builder builder() { return new Builder(); }" +
          " public static class Builder<T> { @SuppressWarnings(\"unchecked\") public T build() {" +
          " return (T) new Impl<>(); } }"
      ),
      "$.C$Impl"
    ),
    new Case(
      "a builder whose build() gives a type variable bounded by the container, as @SuperBuilder writes it",
      abstractWith(
        "public static CBuilder<?, ?> builder() { return new ImplBuilder(); }" +
          " public abstract static class CBuilder<X extends C<%4$s>, B extends CBuilder<X, B>> {" +
          " public abstract X build(); }" +
          " public static final class ImplBuilder extends CBuilder<C<%4$s>, ImplBuilder> {" +
          " @Override public C<%4$s> build() { return new Impl<>(); } }"
      ),
      "$.C$Impl"
    ),
    new Case(
      "a class with a constructor, built through it beside its builder",
      "public class C<%2$s> extends %3$s<%2$s> { private static final long serialVersionUID = 1L; public C() {}" +
        IMPL +
        " public static Builder builder() { return new Builder(); }" +
        " public static final class Builder { public C<%4$s> build() { return new Impl<>(); } } }",
      "$.C"
    ),
    new Case(
      "a build() taking an argument",
      abstractWith(
        "public static Builder builder() { return new Builder(); }" +
          " public static final class Builder { public C<%4$s> build(final int size) { return new Impl<>(); } }"
      ),
      REFUSED + NO_INSTANCE
    ),
    new Case(
      "a producer not named build",
      abstractWith(
        "public static Builder builder() { return new Builder(); }" +
          " public static final class Builder { public C<%4$s> create() { return new Impl<>(); } }"
      ),
      REFUSED + NO_INSTANCE
    ),
    new Case(
      "a build() that is not public",
      abstractWith(
        "public static Builder builder() { return new Builder(); }" +
          " public static final class Builder { C<%4$s> build() { return new Impl<>(); } }"
      ),
      REFUSED + NO_INSTANCE
    ),
    new Case(
      "a private builder type",
      abstractWith(
        "public static Builder builder() { return new Builder(); }" +
          " private static final class Builder { public C<%4$s> build() { return new Impl<>(); } }"
      ),
      REFUSED + NO_INSTANCE
    ),
    new Case(
      "a builder() that is not static",
      abstractWith(
        "public Builder builder() { return new Builder(); }" +
          " public static final class Builder { public C<%4$s> build() { return new Impl<>(); } }"
      ),
      REFUSED + NO_INSTANCE
    ),
    new Case(
      "a build() giving the JDK class the container extends",
      abstractWith(
        "public static Builder builder() { return new Builder(); }" +
          " public static final class Builder { public %3$s<%4$s> build() { return new %3$s<>(); } }"
      ),
      "refused when given"
    ),
    new Case("no builder at all", abstractWith(""), REFUSED + NO_INSTANCE),
    new Case(
      "a builder type nested without an access modifier, from its own package",
      abstractWith(
        "public static Builder builder() { return new Builder(); }" +
          " static final class Builder { public C<%4$s> build() { return new Impl<>(); } }"
      ),
      "$.C$Impl"
    )
  );

  /** Words of the runtime path's refusal of a value a builder gave that is not of its class. */
  private static final String GAVE_OTHER = "could not be built: its builder's build() gave a ";

  /**
   * Cases the generated path refuses and the runtime path builds, each with the reason. Generated
   * code judges a builder by the erasure of the type {@code build()} declares, so a {@code build()}
   * giving a type variable the builder's own type arguments fix reads as giving {@code Object}
   * there; the runtime path calls it and checks what it gives.
   */
  private static final Map<String, String> GENERATED_REFUSES = Map.of(
    "a generic builder whose build() gives its type argument",
    "generated code reads build()'s T as Object",
    "a generic builder whose argument is a wildcard bounded by the container",
    "generated code reads build()'s T as Object",
    "a generic builder whose argument is a type variable bounded by the container",
    "generated code reads build()'s T as Object",
    "a builder class fixing a generic builder's argument to the container",
    "generated code reads build()'s T as Object",
    "a generic builder used raw, whose build() gives an Object",
    "generated code reads build()'s T as Object"
  );

  /**
   * Cases the generated path refuses while it compiles and the runtime path refuses when it is
   * given the value, each with the reason: what a builder gives at run time is checked where it is
   * given, naming the property.
   */
  private static final Map<String, String> REFUSED_WHEN_GIVEN = Map.of(
    "a build() giving the JDK class the container extends",
    "generated code reads build()'s declared class, the runtime path the value's"
  );

  @Test
  @DisplayName("a container a chain cannot construct is built through its builder where that is a route, or refused")
  void aContainerIsBuiltThroughARouteOrRefused() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var c : CASES) {
      for (final var f : FAMILIES) {
        final var files = join(
          new String[] {
            "$.SA",
            "public record SA(String v) {}",
            "$.SB",
            "public record SB(String v) {}",
            "$.C",
            c.declaration().formatted(f.label(), f.params(), f.base(), f.raw()),
            "$.Src",
            "public record Src(C<" + f.src() + "> items) {}",
            "$.Tgt",
            "public record Tgt(C<" + f.tgt() + "> items) {}",
          },
          holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
        );
        final var answers = columns(PACKAGE + ".ccb" + index++, files, f.label().equals("Map"));
        final var owed = c.owed().startsWith(REFUSED)
          ? c.owed()
          : (f.label().equals("Map") ? "{k=SB[v=a]}" : "[SB[v=a]]") + " in " + c.owed();
        final var name = c.name() + ", " + f.label();
        final var refusedBuilt = answers.get(0).startsWith(REFUSED) && answers.get(0).contains(NO_INSTANCE);
        if (GENERATED_REFUSES.containsKey(c.name())) {
          if (!refusedBuilt || !answers.get(1).equals(owed)) failures.add(
            name + ": owed refused and " + owed + ", got " + answers
          );
        } else if (REFUSED_WHEN_GIVEN.containsKey(c.name())) {
          final var runtime = answers.get(1);
          if (!refusedBuilt || !runtime.startsWith("ContainerNotBuilt: items: ") || !runtime.contains(GAVE_OTHER)) {
            failures.add(name + ": owed refused and refused when given, got " + answers);
          }
        } else if (!owes(owed, answers)) failures.add(name + ": owed " + owed + ", got " + answers);
      }
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }

  /** A sorted container class with a builder, which takes no comparator. */
  private static final String SORTED =
    "public abstract class C<E> extends java.util.TreeSet<E> { private static final long serialVersionUID = 1L;" +
    " protected C() {} public static final class Impl<E> extends C<E> { private static final long serialVersionUID = 1L; }" +
    " public static Builder builder() { return new Builder(); }" +
    " public static final class Builder { public C<Object> build() { return new Impl<>(); } } }";

  @Test
  @DisplayName("a container promising an order is never built through a builder, which takes no comparator")
  void anOrderedContainerIsNotBuilt() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.C",
        SORTED,
        "$.Src",
        "public record Src(java.util.SortedSet<String> items) {}",
        "$.Tgt",
        "public record Tgt(C<String> items) {}",
      },
      holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
    );
    final var answers = columns(PACKAGE + ".ccbs", files, false);
    assertTrue(
      owes(REFUSED + NO_INSTANCE, answers) && answers.get(0).startsWith(REFUSED + "M.R: field 'items'"),
      answers::toString
    );
  }

  @Test
  @DisplayName("a container promising an order, filled from a set promising none, is built through its builder")
  void anOrderedContainerFromAPlainSetIsBuilt() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.C",
        SORTED,
        "$.Src",
        "public record Src(java.util.Set<String> items) {}",
        "$.Tgt",
        "public record Tgt(C<String> items) {}",
      },
      holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n")
    );
    final var answers = columns(PACKAGE + ".ccbp", files, false);
    // Registered: generated code passes a builder over for a container promising an order without
    // reading the source, and the runtime path, which reads it, builds one where the source holds
    // no order to keep.
    assertTrue(
      answers.get(0).startsWith(REFUSED) &&
        answers.get(0).contains(NO_INSTANCE) &&
        answers.get(1).equals("[a] in $.C$Impl"),
      answers::toString
    );
  }

  /** A container reached only through a builder type of its package that is not public. */
  private static final String[] VEILED = {
    "$.demo.C",
    "public abstract class C<E> extends java.util.ArrayList<E> { private static final long serialVersionUID = 1L;" +
    " protected C() {} public static final class Impl<E> extends C<E> { private static final long serialVersionUID = 1L; }" +
    " public static Hidden builder() { return new Hidden(); } }",
    "$.demo.Hidden",
    "class Hidden { public C<Object> build() { return new C.Impl<>(); } }",
    "$.demo.SA",
    "public record SA(String v) {}",
    "$.demo.SB",
    "public record SB(String v) {}",
  };

  private static String[] pairIn(final String pack) {
    final var h = holder("M", "  Mapper<Src, Tgt> R = map(Src.class).to(Tgt.class);\n");
    return join(
      VEILED,
      new String[] {
        "$." + pack + ".Src",
        "public record Src($.demo.C<$.demo.SA> items) {}",
        "$." + pack + ".Tgt",
        "public record Tgt($.demo.C<$.demo.SB> items) {}",
        h[0].replace("$.", "$." + pack + "."),
        h[1],
      }
    );
  }

  @Test
  @DisplayName("a builder type that is not public is a route from the package declaring it")
  void aBuilderTypeNotPublicIsARouteFromItsPackage() throws ReflectiveOperationException {
    final var answers = columns(PACKAGE + ".ccbv", pairIn("demo"), false);
    final var owed = "[SB[v=a]] in $.demo.C$Impl";
    assertTrue(answers.equals(List.of(owed, owed)), answers::toString);
  }

  @Test
  @DisplayName("a builder type that is not public is refused by generated code in another package")
  void aBuilderTypeNotPublicIsNoRouteFromElsewhere() throws ReflectiveOperationException {
    // Generated code calls build() from the chain's package, which cannot name the builder type;
    // the runtime path calls it through a private lookup, which asks nothing of the caller's
    // package.
    final var answers = columns(PACKAGE + ".ccbe", pairIn("elsewhere"), false);
    assertTrue(
      answers.get(0).startsWith(REFUSED) &&
        answers.get(0).contains(NO_INSTANCE) &&
        answers.get(1).equals("[SB[v=a]] in $.demo.C$Impl"),
      answers::toString
    );
  }

  /**
   * Whether both answers are {@code owed}: the target's container and its class, or a refusal
   * holding its words, by the processor on the generated path and in telescope's exception on the
   * runtime path.
   */
  private static boolean owes(final String owed, final List<String> answers) {
    if (!owed.startsWith(REFUSED)) return answers.equals(List.of(owed, owed));
    final var words = owed.substring(REFUSED.length());
    return (
      answers.get(0).startsWith(REFUSED) &&
      answers.get(0).contains(words) &&
      (answers.get(1).startsWith("IllegalStateException: ") ||
        answers.get(1).startsWith("IllegalArgumentException: ")) &&
      answers.get(1).contains(words)
    );
  }

  /**
   * {@code files} compiled with every lint, with the processor and without it, and what the chain
   * {@code M.R} makes of a source holding one {@code SA("a")}, the generated column first. A
   * generated mapper raising a warning answers with it.
   */
  private static List<String> columns(final String q, final String[] files, final boolean map)
    throws ReflectiveOperationException {
    final var options = List.of("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial");
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), options, sourcesOf(q, files));
    final var plain = ProcessorHarness.compileFully(List.of(), options, sourcesOf(q + "r", files));
    assertTrue(plain.success(), plain::errorMessages);
    final String generated;
    if (!processed.success()) {
      generated = REFUSED + processed.errors().getFirst().getMessage(Locale.ROOT).lines().findFirst().orElse("");
    } else if (!processed.warningsInGenerated().isEmpty()) {
      generated = "warns " + processed.warningsInGenerated();
    } else {
      generated = run(loadedApart(processed), map);
    }
    return List.of(generated.replace(q + ".", "$."), run(loadedApart(plain), map).replace(q + "r.", "$."));
  }

  @SuppressWarnings("unchecked")
  private static String run(final Map<String, Class<?>> classes, final boolean map)
    throws ReflectiveOperationException {
    try {
      final var mapper = classes
        .entrySet()
        .stream()
        .filter(e -> e.getKey().endsWith(".M"))
        .findFirst()
        .orElseThrow();
      final var src = classes
        .entrySet()
        .stream()
        .filter(e -> e.getKey().endsWith(".Src"))
        .findFirst()
        .orElseThrow();
      final var container = src.getValue().getRecordComponents()[0].getType();
      // A sorted source holds a text, every other source one SA.
      final var element = container.isInterface()
        ? "a"
        : classes
            .entrySet()
            .stream()
            .filter(e -> e.getKey().endsWith(".SA"))
            .findFirst()
            .orElseThrow()
            .getValue()
            .getConstructors()[0].newInstance("a");
      final Object items;
      if (map) {
        final var m = (Map<Object, Object>) instance(container);
        m.put("k", element);
        items = m;
      } else {
        final var c = (Collection<Object>) instance(container);
        c.add(element);
        items = c;
      }
      final var source = src.getValue().getConstructors()[0].newInstance(items);
      final var out = ((Mapper<Object, Object>) mapper.getValue().getField("R").get(null)).map(source);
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

  /**
   * A filled source container: the class itself where it can be built, else a subclass the test
   * declares.
   */
  private static Object instance(final Class<?> container) throws ReflectiveOperationException {
    if (container.isInterface()) return container.getName().contains("Map")
      ? new LinkedHashMap<>()
      : new java.util.TreeSet<>();
    for (final var nested : container.getClasses()) {
      if (nested.getSimpleName().equals("Impl")) return nested.getConstructor().newInstance();
    }
    final var constructor = container.getDeclaredConstructor();
    constructor.setAccessible(true);
    return constructor.newInstance();
  }
}

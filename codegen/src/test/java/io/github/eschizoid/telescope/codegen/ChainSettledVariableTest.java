package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code from(step, MAPPER)} over a property a superclass or an interface types by a type
 * variable that the class the chain names gives a class. The property is of the class it is given
 * there, read as a member of the chain's own class, so it converts as a property declared with that
 * class does; given a class narrower than what the mapper makes, the refusal names that class. Each
 * case gives one answer on both paths, for {@code map} and for {@code apply}.
 */
class ChainSettledVariableTest {

  private static final String[] SIDES = {
    "$.Inner",
    "public record Inner(String name) {}",
    "$.InnerView",
    "public class InnerView {\n" +
    "  private String name;\n" +
    "  public String getName() { return name; }\n" +
    "  public void setName(String name) { this.name = name; }\n" +
    "  public String toString() { return getClass().getSimpleName() + \"[\" + name + \"]\"; }\n" +
    "}",
    "$.SpecialView",
    "public class SpecialView extends InnerView {}",
    "$.AV",
    "public class AV<V extends InnerView> {\n" +
    "  private V value;\n" +
    "  public V getValue() { return value; }\n" +
    "  public void setValue(V value) { this.value = value; }\n" +
    "  public String toString() { return getClass().getSimpleName() + \"[\" + value + \"]\"; }\n" +
    "}",
    "$.S6",
    "public record S6(Inner value) {}",
    "$.T6",
    "public record T6(InnerView value) {}",
  };

  @FunctionalInterface
  private interface Run {
    Object of(Object chain, Map<String, Class<?>> classes, String q) throws ReflectiveOperationException;
  }

  /**
   * What {@code M.R}, declared as {@code chain} beside {@code classes}, makes in {@code run} on
   * both paths, or the first line of its refusal.
   */
  private static List<String> answers(final String q, final String[] classes, final String chain, final Run run)
    throws ReflectiveOperationException {
    final var files = join(
      SIDES,
      classes,
      new String[] {
        "$.M",
        "import static io.github.eschizoid.telescope.Telescope.apply;\n" +
        "import static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "import io.github.eschizoid.telescope.conversion.Updater;\n" +
        "public interface M {\n" +
        "  Mapper<Inner, InnerView> INNER = map(Inner.class).to(InnerView.class);\n" +
        "  " +
        chain +
        "\n}\n",
      }
    );
    return bothColumns(PACKAGE + "." + q, files, (loaded, column) -> {
      try {
        return "converted: " + run.of(loaded.get(column + ".M").getField("R").get(null), loaded, column);
      } catch (final ReflectiveOperationException | RuntimeException | ExceptionInInitializerError e) {
        Throwable cause = e;
        while (
          (cause instanceof InvocationTargetException || cause instanceof ExceptionInInitializerError) &&
          cause.getCause() != null
        ) {
          cause = cause.getCause();
        }
        return "refused: " + String.valueOf(cause.getMessage()).lines().findFirst().orElse("");
      }
    });
  }

  private static Object s6(final Map<String, Class<?>> classes, final String q) throws ReflectiveOperationException {
    final var inner = classes.get(q + ".Inner").getConstructors()[0].newInstance("in");
    return classes.get(q + ".S6").getConstructors()[0].newInstance(inner);
  }

  @SuppressWarnings("unchecked")
  private static Object mapped(final Object chain, final Object sent) {
    return ((Mapper<Object, Object>) chain).map(sent);
  }

  private static List<String> both(final String answer) {
    return List.of(answer, answer);
  }

  private static final String MAP_INTO_BV =
    "Mapper<S6, BV> R = map(S6.class).to(BV.class).set(BV::getValue).from(S6::value, INNER);";

  @Test
  @DisplayName(
    "a target property a superclass types by a variable the class gives InnerView takes what the mapper makes"
  )
  void settledAtTheTarget() throws ReflectiveOperationException {
    assertEquals(
      both("converted: BV[InnerView[in]]"),
      answers("csv0", new String[] { "$.BV", "public class BV extends AV<InnerView> {}" }, MAP_INTO_BV, (chain, c, q) ->
        mapped(chain, s6(c, q))
      )
    );
  }

  @Test
  @DisplayName("the updater over that target property writes what the mapper makes")
  void settledAtTheTargetOfAnUpdater() throws ReflectiveOperationException {
    assertEquals(
      both("converted: BV[InnerView[in]]"),
      answers(
        "csv1",
        new String[] { "$.BV", "public class BV extends AV<InnerView> {}" },
        "Updater<S6, BV> R = apply(S6.class).to(BV.class).set(BV::getValue).from(S6::value, INNER);",
        (chain, c, q) -> {
          @SuppressWarnings("unchecked")
          final var updater = (Updater<Object, Object>) chain;
          return updater.update(c.get(q + ".BV").getConstructor().newInstance(), s6(c, q));
        }
      )
    );
  }

  @Test
  @DisplayName("a variable passed down two superclasses before a class is given is that class")
  void settledOverTwoLevels() throws ReflectiveOperationException {
    assertEquals(
      both("converted: BV[InnerView[in]]"),
      answers(
        "csv2",
        new String[] {
          "$.MV",
          "public class MV<W extends InnerView> extends AV<W> {}",
          "$.BV",
          "public class BV extends MV<InnerView> {}",
        },
        MAP_INTO_BV,
        (chain, c, q) -> mapped(chain, s6(c, q))
      )
    );
  }

  @Test
  @DisplayName("a target property given a class narrower than the mapper makes is refused naming that class")
  void settledNarrower() throws ReflectiveOperationException {
    assertEquals(
      both(
        "refused: M.R cannot use the mapper in from(...) for value: it makes an InnerView, and BV.value is a SpecialView"
      ),
      answers(
        "csv3",
        new String[] { "$.BV", "public class BV extends AV<SpecialView> {}" },
        MAP_INTO_BV,
        (chain, c, q) -> mapped(chain, s6(c, q))
      )
    );
  }

  @Test
  @DisplayName("a source property a superclass types by a variable the class gives Inner is what the mapper takes")
  void settledAtTheSource() throws ReflectiveOperationException {
    assertEquals(
      both("converted: T6[value=InnerView[in]]"),
      answers(
        "csv4",
        new String[] {
          "$.SA",
          "public class SA<V extends Inner> {\n" +
          "  private V value;\n" +
          "  public V getValue() { return value; }\n" +
          "  public void setValue(V value) { this.value = value; }\n" +
          "}",
          "$.SB",
          "public class SB extends SA<Inner> {}",
        },
        "Mapper<SB, T6> R = map(SB.class).to(T6.class).set(T6::value).from(SB::getValue, INNER);",
        (chain, c, q) -> {
          final var sent = c.get(q + ".SB").getConstructor().newInstance();
          c
            .get(q + ".SA")
            .getMethod("setValue", c.get(q + ".Inner"))
            .invoke(sent, c.get(q + ".Inner").getConstructors()[0].newInstance("in"));
          return mapped(chain, sent);
        }
      )
    );
  }

  @Test
  @DisplayName("a getter a generic interface declares, given Inner by the class, is read as an Inner")
  void settledThroughAnInterface() throws ReflectiveOperationException {
    assertEquals(
      both("converted: T6[value=InnerView[in]]"),
      answers(
        "csv5",
        new String[] {
          "$.Gives",
          "public interface Gives<V extends Inner> {\n" +
          "  Inner item();\n" +
          "  @SuppressWarnings(\"unchecked\") default V getValue() { return (V) item(); }\n" +
          "}",
          "$.SI",
          "public class SI implements Gives<Inner> { public Inner item() { return new Inner(\"in\"); } }",
        },
        "Mapper<SI, T6> R = map(SI.class).to(T6.class).set(T6::value).from(SI::getValue, INNER);",
        (chain, c, q) -> mapped(chain, c.get(q + ".SI").getConstructor().newInstance())
      )
    );
  }

  @Test
  @DisplayName("a variable of the chain's class handed to its superclass is of the variable's bound, Inner")
  void aVariableHandedToTheSuperclass() throws ReflectiveOperationException {
    assertEquals(
      both("converted: T6[value=InnerView[in]]"),
      answers(
        "csv6",
        new String[] {
          "$.Box",
          "public class Box<T> {\n" +
          "  private T p;\n" +
          "  public T getP() { return p; }\n" +
          "  public void setP(T t) { p = t; }\n" +
          "}",
          "$.Qg",
          "public class Qg<T extends Inner> extends Box<T> {}",
        },
        "@SuppressWarnings({\"rawtypes\", \"unchecked\"})\n" +
          "  Mapper<Qg, T6> R = map(Qg.class).to(T6.class).set(T6::value).from(Qg::getP, INNER);",
        (chain, c, q) -> {
          final var sent = c.get(q + ".Qg").getConstructor().newInstance();
          c
            .get(q + ".Box")
            .getMethod("setP", Object.class)
            .invoke(sent, c.get(q + ".Inner").getConstructors()[0].newInstance("in"));
          return mapped(chain, sent);
        }
      )
    );
  }
}

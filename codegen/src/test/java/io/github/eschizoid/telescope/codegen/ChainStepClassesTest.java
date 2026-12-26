package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A mapper named by a {@code from} word is handed what the source property holds, which may be an
 * instance of the mapper's class without the property's declared type saying so: a property typed
 * by an interface any subclass of a class that is not final may implement, and a property typed by
 * a type variable bounded by the mapper's class. Each converts on both paths.
 */
class ChainStepClassesTest {

  /** What {@code M.R} makes of the source {@code input} builds, or what refused it. */
  private static String answer(final Map<String, Class<?>> classes, final String q, final Object input) {
    try {
      @SuppressWarnings("unchecked")
      final var chain = (Mapper<Object, Object>) classes.get(q + ".M").getField("R").get(null);
      return "converted: " + chain.map(input);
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
  }

  @Test
  @DisplayName("a mapper of a class that is not final is handed a property typed by an interface it does not implement")
  void aMapperOfAnExtendableClassTakesAnInterfaceProperty() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Shape",
        "public interface Shape {}",
        "$.Base",
        "public class Base { private String name; public String getName() { return name; }" +
        " public void setName(String v) { name = v; } }",
        "$.Square",
        "public class Square extends Base implements Shape {}",
        "$.BaseView",
        "public record BaseView(String name) {}",
        "$.S",
        "public record S(Shape item) {}",
        "$.T",
        "public record T(BaseView item) {}",
      },
      holder(
        "M",
        "  Mapper<Base, BaseView> VIEW = map(Base.class).to(BaseView.class);\n",
        "  @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n" +
          "  Mapper<S, T> R = map(S.class).to(T.class).set(T::item).from(S::item, (Mapper) VIEW);\n"
      )
    );
    final var answers = bothColumns(PACKAGE + ".csc0", files, (classes, q) -> {
      final var square = classes.get(q + ".Square").getConstructor().newInstance();
      classes.get(q + ".Square").getMethod("setName", String.class).invoke(square, "sq");
      return answer(classes, q, classes.get(q + ".S").getConstructors()[0].newInstance(square));
    });
    assertEquals(List.of("converted: T[item=BaseView[name=sq]]", "converted: T[item=BaseView[name=sq]]"), answers);
  }

  @Test
  @DisplayName("a mapper of a variable's bound is handed a property the variable types")
  void aMapperOfABoundTakesAPropertyTheVariableTypes() throws ReflectiveOperationException {
    final var files = join(
      new String[] {
        "$.Inner",
        "public record Inner(String name) {}",
        "$.InnerView",
        "public record InnerView(String name) {}",
        "$.S",
        "public record S<V extends Inner>(V item) {}",
        "$.T",
        "public record T(InnerView item) {}",
      },
      holder(
        "M",
        "  Mapper<Inner, InnerView> VIEW = map(Inner.class).to(InnerView.class);\n",
        "  @SuppressWarnings({\"rawtypes\", \"unchecked\"})\n" +
          "  Mapper<S, T> R = map(S.class).to(T.class).set(T::item).from(S::item, VIEW);\n"
      )
    );
    final var answers = bothColumns(PACKAGE + ".csc1", files, (classes, q) ->
      answer(
        classes,
        q,
        classes
          .get(q + ".S")
          .getConstructors()[0].newInstance(classes.get(q + ".Inner").getConstructors()[0].newInstance("in"))
      )
    );
    assertEquals(List.of("converted: T[item=InnerView[name=in]]", "converted: T[item=InnerView[name=in]]"), answers);
  }
}

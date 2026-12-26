package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code from(step, MAPPER)} from a list into a set, or a set into a list, of a class the mapper
 * makes a subclass of. Each element is converted through the mapper and the container rebuilt as
 * the target's kind, on both paths.
 */
class ChainListAndSetThroughMapperTest {

  private static final String[] SIDES = {
    "$.Base",
    "public class Base<T> {\n" +
    "  T q;\n" +
    "  public T getQ() { return q; }\n" +
    "  public void setQ(T t) { q = t; }\n" +
    "  public String toString() { return getClass().getSimpleName() + \"<\" + q + \">\"; }\n" +
    "}",
    "$.StrBase",
    "public class StrBase extends Base<String> {}",
    "$.X",
    "public record X(String v) {}",
    "$.S",
    "public class S {\n" +
    "  public java.util.List<X> getLx() { return java.util.List.of(new X(\"1\")); }\n" +
    "  public java.util.Set<X> getSx() { return java.util.Set.of(new X(\"2\")); }\n" +
    "}",
    "$.TS",
    "public record TS(java.util.Set<Base<String>> p) {}",
    "$.TL",
    "public record TL(java.util.List<Base<String>> p) {}",
  };

  /** What {@code M.R}, declared as {@code chain}, makes of an {@code S} on both paths. */
  private static List<String> answers(final String q, final String chain) throws ReflectiveOperationException {
    final var files = join(
      SIDES,
      new String[] {
        "$.M",
        "import static io.github.eschizoid.telescope.Telescope.map;\n" +
        "import io.github.eschizoid.telescope.conversion.Mapper;\n" +
        "public interface M {\n" +
        "  Mapper<X, StrBase> XSB = map(X.class).to(StrBase.class).set(StrBase::getQ).from(X::v);\n" +
        "  " +
        chain +
        "\n}\n",
      }
    );
    return bothColumns(PACKAGE + "." + q, files, (classes, column) -> {
      try {
        @SuppressWarnings("unchecked")
        final var mapper = (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
        return "converted: " + mapper.map(classes.get(column + ".S").getConstructor().newInstance());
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

  @Test
  @DisplayName("a list converted through the mapper fills a set of a class the mapper makes a subclass of")
  void aListIntoASet() throws ReflectiveOperationException {
    assertEquals(
      List.of("converted: TS[p=[StrBase<1>]]", "converted: TS[p=[StrBase<1>]]"),
      answers("cls0", "Mapper<S, TS> R = map(S.class).to(TS.class).set(TS::p).from(S::getLx, XSB);")
    );
  }

  @Test
  @DisplayName("a set converted through the mapper fills a list of a class the mapper makes a subclass of")
  void aSetIntoAList() throws ReflectiveOperationException {
    assertEquals(
      List.of("converted: TL[p=[StrBase<2>]]", "converted: TL[p=[StrBase<2>]]"),
      answers("cls1", "Mapper<S, TL> R = map(S.class).to(TL.class).set(TL::p).from(S::getSx, XSB);")
    );
  }
}

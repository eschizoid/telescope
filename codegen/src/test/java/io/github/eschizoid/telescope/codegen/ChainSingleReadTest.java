package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A chain reads each source property once per conversion, whatever it does with the value: a
 * built-in conversion, an enum by constant name, a nested object, an {@code Optional} of one, a
 * collection whose elements convert, and a word's steps. A getter read twice would run a defensive
 * copy twice, resolve a lazy proxy twice, and could see a value then a null. Each getter of the
 * source counts its calls, and both paths owe one call of each, for a source holding values and for
 * one holding nulls.
 */
class ChainSingleReadTest {

  private static final String[] MODELS = {
    "$.Ea",
    "public enum Ea { A, B }",
    "$.Eb",
    "public enum Eb { A, B }",
    "$.Ad",
    "public record Ad(String city) {}",
    "$.AdD",
    "public record AdD(String city) {}",
    "$.S",
    "public class S {\n" +
    "  public final java.util.Map<String, Integer> reads = new java.util.TreeMap<>();\n" +
    "  private final boolean full;\n" +
    "  public S(final boolean full) { this.full = full; }\n" +
    "  private <V> V read(final String property, final V value) {\n" +
    "    reads.merge(property, 1, Integer::sum);\n" +
    "    return full ? value : null;\n" +
    "  }\n" +
    "  public String getId() { return read(\"id\", \"7\"); }\n" +
    "  public String getTotal() { return read(\"total\", \"1.50\"); }\n" +
    "  public String getPaid() { return read(\"paid\", \"true\"); }\n" +
    "  public Ea getKind() { return read(\"kind\", Ea.B); }\n" +
    "  public java.util.List<String> getTags() { return read(\"tags\"," +
    " java.util.List.of(\"1\", \"2\")); }\n" +
    "  public Ad getHome() { return read(\"home\", new Ad(\"rome\")); }\n" +
    "  public java.util.Optional<Ad> getAway() { return read(\"away\"," +
    " java.util.Optional.of(new Ad(\"oslo\"))); }\n" +
    "  public Ad getWhere() { return read(\"where\", new Ad(\"bern\")); }\n" +
    "  public java.util.List<Ad> getStops() { return read(\"stops\", java.util.List.of(new" +
    " Ad(\"lima\"))); }\n" +
    "  public String getNote() { return read(\"note\", \" hi \"); }\n" +
    "}",
    "$.T",
    "public record T(Long id, java.math.BigDecimal total, Boolean paid, Eb kind," +
    " java.util.Set<Long> tags, AdD home, java.util.Optional<AdD> away," +
    " java.util.Optional<AdD> where, java.util.List<AdD> stops, String note) {}",
  };

  private static final String[] CHAIN = holder(
    "M",
    "  Mapper<S, T> R = map(S.class).to(T.class).set(T::note).from(S::getNote," + " String::trim);\n"
  );

  @Test
  @DisplayName("a chain calls each getter of its source once, holding values or nulls, on both paths")
  void eachGetterIsCalledOnce() throws ReflectiveOperationException {
    final var once = "{away=1, home=1, id=1, kind=1, note=1, paid=1, stops=1, tags=1, total=1, where=1}";
    final var full =
      "T[id=7, total=1.50, paid=true, kind=B, tags=[1, 2], home=AdD[city=rome]," +
      " away=Optional[AdD[city=oslo]], where=Optional[AdD[city=bern]]," +
      " stops=[AdD[city=lima]], note=hi] " +
      once;
    final var empty =
      "T[id=null, total=null, paid=null, kind=null, tags=null, home=null, away=null," +
      " where=Optional.empty, stops=null, note=null] " +
      once;
    final var answers = bothColumns(PACKAGE + ".csgr", join(MODELS, CHAIN), (classes, column) -> {
      final var chain = chain(classes, column);
      final var s = classes.get(column + ".S");
      final var out = new StringBuilder();
      for (final var holding : List.of(true, false)) {
        final var source = s.getConstructor(boolean.class).newInstance(holding);
        out.append(holding ? "" : " | ").append(chain.map(source)).append(' ').append(s.getField("reads").get(source));
      }
      return out.toString().replace(column + ".", "$.");
    });
    final var owed = full + " | " + empty;
    assertEquals(List.of(owed, owed), answers);
  }

  @SuppressWarnings("unchecked")
  private static Mapper<Object, Object> chain(final Map<String, Class<?>> classes, final String column)
    throws ReflectiveOperationException {
    return (Mapper<Object, Object>) classes.get(column + ".M").getField("R").get(null);
  }
}

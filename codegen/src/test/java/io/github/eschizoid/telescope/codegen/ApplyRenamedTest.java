package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A change whose properties are renamed by {@code set(H::x).from(S::y)}, held to its twin sending
 * the same properties by name, on both paths: a nested object, a list and a set of values, a map of
 * values and a map of objects, on {@code update} and on {@code replace}.
 */
class ApplyRenamedTest {

  private static ApplyColumns columns;

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(
      ProcessorHarness.source(
        "rn.N",
        """
        package rn;

        public class N {
          private String a;
          private String b;

          public N() {}
          public N(String a, String b) { this.a = a; this.b = b; }
          public String getA() { return a; }
          public void setA(String a) { this.a = a; }
          public String getB() { return b; }
          public void setB(String b) { this.b = b; }
          @Override public String toString() { return a + "/" + b; }
        }
        """
      ),
      ProcessorHarness.source(
        "rn.H",
        """
        package rn;

        import java.util.HashSet;
        import java.util.List;
        import java.util.Map;
        import java.util.Set;
        import java.util.TreeMap;
        import java.util.TreeSet;
        import java.util.ArrayList;

        public class H {
          private N y;
          private List<String> l;
          private Set<String> s;
          private Map<String, String> m;
          private Map<String, N> o;

          public N getY() { return y; }
          public void setY(N y) { this.y = y; }
          public List<String> getL() { return l; }
          public void setL(List<String> l) { this.l = l; }
          public Set<String> getS() { return s; }
          public void setS(Set<String> s) { this.s = s; }
          public Map<String, String> getM() { return m; }
          public void setM(Map<String, String> m) { this.m = m; }
          public Map<String, N> getO() { return o; }
          public void setO(Map<String, N> o) { this.o = o; }

          static H held() {
            final var h = new H();
            h.y = new N("1", "2");
            h.l = new ArrayList<>(List.of("p"));
            h.s = new TreeSet<>(Set.of("q"));
            h.m = new TreeMap<>(Map.of("k", "v"));
            h.o = new TreeMap<>(Map.of("k", new N("3", "4")));
            return h;
          }

          @Override public String toString() { return y + " " + l + " " + s + " " + m + " " + o; }
        }
        """
      ),
      ProcessorHarness.source(
        "rn.X",
        """
        package rn;

        import java.util.List;
        import java.util.Map;
        import java.util.Set;

        public record X(N y, List<String> l, Set<String> s, Map<String, String> m, Map<String, N> o) {}
        """
      ),
      ProcessorHarness.source(
        "rn.Z",
        """
        package rn;

        import java.util.List;
        import java.util.Map;
        import java.util.Set;

        public record Z(N y2, List<String> l2, Set<String> s2, Map<String, String> m2, Map<String, N> o2) {}
        """
      ),
      ProcessorHarness.source(
        "rn.Mappers",
        """
        package rn;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;

        public interface Mappers {
          Updater<X, H> BY_NAME = apply(X.class).to(H.class);
          Updater<Z, H> RENAMED = apply(Z.class)
            .to(H.class)
            .set(H::getY).from(Z::y2)
            .set(H::getL).from(Z::l2)
            .set(H::getS).from(Z::s2)
            .set(H::getM).from(Z::m2)
            .set(H::getO).from(Z::o2);
        }
        """
      ),
      ProcessorHarness.source(
        "rn.Scenarios",
        """
        package rn;

        import java.util.List;
        import java.util.Map;
        import java.util.Set;

        public final class Scenarios {

          /** Both changes on a held object each, as written, the nested object kept, and the sent list shared. */
          static String both(final boolean replace, final N y, final List<String> l, final Set<String> s,
              final Map<String, String> m, final Map<String, N> o) {
            final var byName = H.held();
            final var renamed = H.held();
            final var nested = byName.getY();
            final var nestedToo = renamed.getY();
            if (replace) {
              Mappers.BY_NAME.replace(byName, new X(y, l, s, m, o));
              Mappers.RENAMED.replace(renamed, new Z(y, l, s, m, o));
            } else {
              Mappers.BY_NAME.update(byName, new X(y, l, s, m, o));
              Mappers.RENAMED.update(renamed, new Z(y, l, s, m, o));
            }
            return byName + " kept " + (byName.getY() == nested) + " shares " + (byName.getL() == l) +
              " | " + renamed + " kept " + (renamed.getY() == nestedToo) + " shares " + (renamed.getL() == l);
          }

          public static String partial() {
            final var y = new N("9", null);
            final var l = List.of("z");
            final var s = Set.of("z");
            final var m = Map.of("j", "w");
            final var o = Map.of("k", new N(null, "8"));
            return both(false, y, l, s, m, o) + " || " + both(true, y, l, s, m, o);
          }

          public static String empty() {
            return both(false, new N(), List.of(), Set.of(), Map.of(), Map.of()) + " || " +
              both(true, new N(), List.of(), Set.of(), Map.of(), Map.of());
          }

          public static String nothing() {
            return both(false, null, null, null, null, null) + " || " + both(true, null, null, null, null, null);
          }
        }
        """
      )
    );
  }

  @Test
  @DisplayName("a renamed nested object, list, set and maps change as their namesakes do, sending some values")
  void partial() {
    assertTwins("partial");
  }

  @Test
  @DisplayName("a renamed nested object, list, set and maps change as their namesakes do, sending empty ones")
  void empty() {
    assertTwins("empty");
  }

  @Test
  @DisplayName("a renamed nested object, list, set and maps change as their namesakes do, sending nulls")
  void nothing() {
    assertTwins("nothing");
  }

  /** Holds, for {@code scenario}, the renamed change to its twin by name, both paths agreeing. */
  private static void assertTwins(final String scenario) {
    final var runtime = ApplyColumns.run(columns.runtime, "rn.Scenarios", scenario);
    final var generated = ApplyColumns.run(columns.generated, "rn.Scenarios", scenario);
    assertEquals(runtime, generated, scenario + ": the runtime path and the generated code agree");
    for (final var change : runtime.split(" \\|\\| ")) {
      final var twins = change.split(" \\| ");
      assertEquals(twins[0], twins[1], scenario + ": renamed as by name");
    }
  }
}

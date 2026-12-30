package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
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
      ProcessorHarness.source("rn.W", "package rn;\n\npublic record W(N y2) {}\n"),
      ProcessorHarness.source(
        "rn.Defaults",
        "package rn;\n\npublic final class Defaults {\n  public static N n() { return new N(\"d\", \"d\"); }\n}\n"
      ),
      ProcessorHarness.source(
        "rn.T",
        """
        package rn;

        import java.util.Set;
        import java.util.SortedSet;

        public class T {
          private String a;
          private SortedSet<String> t;

          public String getA() { return a; }
          public void setA(String a) { this.a = a; }
          public SortedSet<String> getT() { return t; }
          public void setT(SortedSet<String> t) { this.t = t; }
          @Override public String toString() { return a + " " + t; }
        }
        """
      ),
      ProcessorHarness.source(
        "rn.HT",
        """
        package rn;

        public class HT {
          private String name;
          private T t;

          public String getName() { return name; }
          public void setName(String name) { this.name = name; }
          public T getT() { return t; }
          public void setT(T t) { this.t = t; }
          @Override public String toString() { return name + " " + t; }
        }
        """
      ),
      ProcessorHarness.source("rn.TX", "package rn;\n\npublic record TX(String name, T t) {}\n"),
      ProcessorHarness.source("rn.TZ", "package rn;\n\npublic record TZ(String name, T t2) {}\n"),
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
          Updater<W, H> DEFAULTED = apply(W.class)
            .to(H.class)
            .set(H::getY).from(W::y2).orElse(Defaults::n)
            .protect(H::getL, H::getS, H::getM, H::getO);
          Updater<TX, HT> NESTED_BY_NAME = apply(TX.class).to(HT.class);
          Updater<TZ, HT> NESTED_RENAMED = apply(TZ.class).to(HT.class).set(HT::getT).from(TZ::t2);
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

          /** A renamed object with an orElse, sent with a value on update and replace, and sent null. */
          public static String defaulted() {
            final var out = new StringBuilder();
            for (final var replace : new boolean[] { false, true }) {
              for (final var y : new N[] { new N("9", null), null }) {
                final var h = H.held();
                final var nested = h.getY();
                if (replace) Mappers.DEFAULTED.replace(h, new W(y));
                else Mappers.DEFAULTED.update(h, new W(y));
                out.append(replace ? "replace " : "update ").append(y).append(": ").append(h.getY())
                  .append(" kept ").append(h.getY() == nested).append(" | ");
              }
            }
            return out.toString();
          }

          /** A renamed nested change refused below it, and its twin by name: what each leaves, and why. */
          public static String refusedBelow() {
            final var out = new StringBuilder();
            for (final var renamed : new boolean[] { false, true }) {
              final var held = new HT();
              held.setName("old");
              final var t = new T();
              t.setA("a");
              t.setT(new java.util.TreeSet<>(java.util.List.of("x")));
              held.setT(t);
              final var sent = new T();
              sent.setA("b");
              sent.setT(new java.util.TreeSet<>(java.util.Comparator.nullsFirst(java.util.Comparator.<String>naturalOrder())));
              sent.getT().add(null);
              String refused;
              try {
                if (renamed) Mappers.NESTED_RENAMED.update(held, new TZ("new", sent));
                else Mappers.NESTED_BY_NAME.update(held, new TX("new", sent));
                refused = "written";
              } catch (RuntimeException e) {
                refused = e.getMessage();
              }
              out.append(refused).append(" -> ").append(held).append(" | ");
            }
            return out.toString();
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

  @Test
  @DisplayName("an orElse gives the default only where nothing is sent; what is sent merges as without it")
  void defaulted() {
    final var runtime = ApplyColumns.run(columns.runtime, "rn.Scenarios", "defaulted");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "rn.Scenarios", "defaulted"), "both paths agree");
    assertEquals(
      "update 9/null: 9/2 kept true | update null: 1/2 kept true | replace 9/null: 9/null kept true | replace null: d/d kept false | ",
      runtime
    );
  }

  @Test
  @DisplayName("a renamed nested change refused below it is refused as its twin by name is, and writes nothing")
  void refusedBelow() {
    final var runtime = ApplyColumns.run(columns.runtime, "rn.Scenarios", "refusedBelow");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "rn.Scenarios", "refusedBelow"), "both paths agree");
    final var twins = runtime.split(" \\| ");
    assertEquals(
      twins[0].replace("NESTED_BY_NAME", "NESTED_RENAMED").replace(": t.t ", ": t2.t "),
      twins[1],
      "renamed as by name, under the sent name"
    );
    assertTrue(twins[1].endsWith("-> old a [x]"), runtime);
  }

  @Test
  @DisplayName("a renamed object whose twin by name is refused is refused in the same words, on both paths")
  void refusedAsItsTwin() {
    final var sources = List.of(
      ProcessorHarness.source(
        "rt.NI",
        "package rt;\n\npublic class NI {\n  private int c;\n  public int getC() { return c; }\n" +
          "  public void setC(int c) { this.c = c; }\n}\n"
      ),
      ProcessorHarness.source(
        "rt.H",
        "package rt;\n\npublic class H {\n  private NI y;\n  public NI getY() { return y; }\n" +
          "  public void setY(NI y) { this.y = y; }\n}\n"
      ),
      ProcessorHarness.source("rt.X", "package rt;\n\npublic record X(NI y) {}\n"),
      ProcessorHarness.source("rt.Z", "package rt;\n\npublic record Z(NI y2) {}\n"),
      ProcessorHarness.source(
        "rt.Mappers",
        """
        package rt;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;

        public interface Mappers {
          Updater<X, H> BY_NAME = apply(X.class).to(H.class);
          Updater<Z, H> RENAMED = apply(Z.class).to(H.class).set(H::getY).from(Z::y2);
        }
        """
      ),
      ProcessorHarness.source(
        "rt.Run",
        """
        package rt;

        public final class Run {
          static String refusal(final Runnable run) {
            try {
              run.run();
              return "built";
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }

          public static String run() {
            return refusal(Mappers.BY_NAME::explain) + " | " + refusal(Mappers.RENAMED::explain);
          }
        }
        """
      )
    );
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources.toArray(JavaFileObject[]::new));
    assertTrue(plain.success(), plain::errorMessages);
    final var runtime = ApplyColumns.run(ApplyColumns.loader(plain), "rt.Run", "run").split(" \\| ");
    assertEquals(runtime[0].replace("X.y", "Z.y2").replace("BY_NAME", "RENAMED"), runtime[1], "renamed as by name");
    final var processed = ProcessorHarness.compileFully(
      List.of(new MapperProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    final var errors = processed
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(null))
      .toList();
    assertTrue(errors.stream().anyMatch(e -> e.startsWith("Mappers.RENAMED cannot ")), errors::toString);
    assertTrue(errors.stream().anyMatch(e -> e.startsWith("Mappers.BY_NAME cannot ")), errors::toString);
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

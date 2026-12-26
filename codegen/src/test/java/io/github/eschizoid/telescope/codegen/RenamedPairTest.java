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
 * A source property read under another name, on both paths: a renaming word is one more reader of
 * the property and never its owner, so the property still fills its namesake and any number of
 * targets; an orElse is taken where an empty Optional converts into nothing; a null Optional into
 * an int is refused. A renamed object is refused with the word to write.
 */
class RenamedPairTest {

  private static ApplyColumns columns;

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(
      ProcessorHarness.source(
        "rp.S",
        "package rp;\n\nimport java.util.List;\n\npublic record S(List<String> tags, List<Integer> ns, String z) {}\n"
      ),
      ProcessorHarness.source(
        "rp.T",
        """
        package rp;

        import java.util.List;
        import java.util.Set;

        public record T(Set<String> unique, List<String> tags, Set<Integer> uniqueNs, List<Integer> ns, String y, String u, String z) {}
        """
      ),
      ProcessorHarness.source(
        "rp.O",
        "package rp;\n\nimport java.util.Optional;\n\npublic record O(Optional<String> o, Optional<String> s) {}\n"
      ),
      ProcessorHarness.source("rp.P", "package rp;\n\npublic record P(Integer u, int s) {}\n"),
      ProcessorHarness.source(
        "rp.SS",
        "package rp;\n\nimport java.util.Optional;\n\npublic record SS(Optional<String> o, Optional<String> ob) {}\n"
      ),
      ProcessorHarness.source(
        "rp.TT",
        "package rp;\n\npublic record TT(int i, Integer bi, long l, Long bl, double d, Double bd, short h, " +
          "String s, boolean b, Boolean bb) {}\n"
      ),
      ProcessorHarness.source(
        "rp.Mappers",
        """
        package rp;

        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.Mapper;

        public interface Mappers {
          Mapper<S, T> READERS = map(S.class)
            .to(T.class)
            .set(T::unique).from(S::tags)
            .set(T::uniqueNs).from(S::ns)
            .set(T::y).from(S::z)
            .set(T::u).from(S::z).orElse("none");
          Mapper<O, P> DEFAULTED = map(O.class).to(P.class).set(P::u).from(O::o).orElse(5);
          Mapper<SS, TT> SCALARS = map(SS.class)
            .to(TT.class)
            .set(TT::i).from(SS::o).orElse(7)
            .set(TT::bi).from(SS::o).orElse(7)
            .set(TT::l).from(SS::o).orElse(7L)
            .set(TT::bl).from(SS::o).orElse(7L)
            .set(TT::d).from(SS::o).orElse(7.0)
            .set(TT::bd).from(SS::o).orElse(7.0)
            .set(TT::h).from(SS::o).orElse((short) 7)
            .set(TT::s).from(SS::o).orElse("seven")
            .set(TT::b).from(SS::ob).orElse(true)
            .set(TT::bb).from(SS::ob).orElse(true);
        }
        """
      ),
      ProcessorHarness.source(
        "rp.Scenarios",
        """
        package rp;

        import java.util.List;
        import java.util.Optional;

        public final class Scenarios {

          public static String readers() {
            return Mappers.READERS.map(new S(List.of("a", "b", "a"), List.of(1, 1), "q")) + " | " +
              Mappers.READERS.map(new S(null, null, null));
          }

          public static String scalars() {
            return Mappers.SCALARS.map(new SS(Optional.empty(), Optional.empty())) + " | " +
              Mappers.SCALARS.map(new SS(null, null)) + " | " +
              Mappers.SCALARS.map(new SS(Optional.of("3"), Optional.of("false")));
          }

          public static String defaulted() {
            String refused;
            try {
              refused = String.valueOf(Mappers.DEFAULTED.map(new O(Optional.of("3"), null)));
            } catch (final IllegalArgumentException e) {
              refused = e.getMessage();
            }
            return Mappers.DEFAULTED.map(new O(Optional.empty(), Optional.of("7"))) + " | " + refused;
          }
        }
        """
      )
    );
  }

  @Test
  @DisplayName("a renamed word reads a property its namesake reads too, and one property fills several targets")
  void readers() {
    assertEquals(
      "T[unique=[a, b], tags=[a, b, a], uniqueNs=[1], ns=[1, 1], y=q, u=q, z=q] | " +
        "T[unique=null, tags=null, uniqueNs=null, ns=null, y=null, u=none, z=null]",
      both("readers")
    );
  }

  @Test
  @DisplayName("an empty Optional is nothing: the orElse answers it whatever the target, as it answers a null")
  void scalars() {
    final var defaults = "TT[i=7, bi=7, l=7, bl=7, d=7.0, bd=7.0, h=7, s=seven, b=true, bb=true]";
    assertEquals(
      defaults + " | " + defaults + " | TT[i=3, bi=3, l=3, bl=3, d=3.0, bd=3.0, h=3, s=3, b=false, bb=false]",
      both("scalars")
    );
  }

  @Test
  @DisplayName(
    "an orElse is taken where an empty Optional converts into nothing, and a null Optional into an int is refused"
  )
  void defaulted() {
    assertEquals(
      "P[u=5, s=7] | Mappers.DEFAULTED could not make a P: s (a value is needed here)\n" +
        "\n" +
        "    check(value), in place of map(value), gives every problem at once, each with its place",
      both("defaulted")
    );
  }

  @Test
  @DisplayName("a renamed object is refused on both paths, with the word naming a mapper to write")
  void renamedObjectRefused() {
    final var sources = List.of(
      ProcessorHarness.source("ro.A", "package ro;\n\npublic record A(String n, A z) {}\n"),
      ProcessorHarness.source("ro.B", "package ro;\n\npublic record B(String n, B y) {}\n"),
      ProcessorHarness.source(
        "ro.Mappers",
        """
        package ro;

        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.Mapper;

        public interface Mappers {
          Mapper<A, B> RENAMED = map(A.class).to(B.class).set(B::y).from(A::z);
        }
        """
      ),
      ProcessorHarness.source(
        "ro.Run",
        """
        package ro;

        public final class Run {
          public static String run() {
            try {
              return String.valueOf(Mappers.RENAMED.map(new A("1", null)));
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """
      )
    );
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources.toArray(JavaFileObject[]::new));
    assertTrue(plain.success(), plain::errorMessages);
    final var runtime = ApplyColumns.run(ApplyColumns.loader(plain), "ro.Run", "run");
    assertTrue(runtime.startsWith("Mappers.RENAMED cannot fill y: A::z gives an A"), runtime);
    final var processed = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sources.toArray(JavaFileObject[]::new)
    );
    final var errors = processed
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
      .map(d -> d.getMessage(null))
      .toList();
    assertTrue(
      errors.stream().anyMatch(e -> e.startsWith("Mappers.RENAMED cannot fill y: A::z gives an A")),
      errors::toString
    );
  }

  private static String both(final String scenario) {
    final var runtime = ApplyColumns.run(columns.runtime, "rp.Scenarios", scenario);
    final var generated = ApplyColumns.run(columns.generated, "rp.Scenarios", scenario);
    assertEquals(runtime, generated, scenario + ": the runtime path and the generated code agree");
    return runtime;
  }
}

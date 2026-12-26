package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.answer;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.bothColumns;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every refusal of a chain that proposes what to write is written as it says, by its text, and
 * compiled and run on both paths: a line it proposes that does not compile, or names a field before
 * it holds a mapper, fails here.
 */
class ChainProposalsCompileTest {

  /**
   * One case: its classes, the fields of interface {@code M} one per line, the chain {@code R} maps
   * from {@code A.sample()}, and what it owes once every proposal is written.
   */
  private record Case(String name, List<String> types, List<String> fields, String owed) {}

  private static final List<String> NESTED = List.of(
    "$.A",
    "public record A(B1 b) { public static A sample() { final var c = new C1(\"x\"); return new A(new B1(c," +
      " java.util.List.of(c), java.util.Optional.of(c), java.util.Map.of(\"k\", c), java.util.Set.of(c))); } }",
    "$.B1",
    "public record B1(C1 c, java.util.List<C1> cs, java.util.Optional<C1> oc, java.util.Map<String, C1> mc," +
      " java.util.Set<C1> sc) {}",
    "$.C1",
    "public record C1(String x) {}",
    "$.ADto",
    "public record ADto(BDto b) {}",
    "$.BDto",
    "public record BDto(CDto c, java.util.List<CDto> cs, java.util.Optional<CDto> oc, java.util.Map<String, CDto>" +
      " mc, java.util.Set<CDto> sc) {}",
    "$.CDto",
    "public record CDto(String x) {}"
  );

  private static final String UP_CC =
    "  Mapper<C1, CDto> CC = map(C1.class).to(CDto.class).set(CDto::x).from(C1::x, String::toUpperCase);";
  private static final String NESTED_OWED =
    "ADto[b=BDto[c=CDto[x=X], cs=[CDto[x=X]], oc=Optional[CDto[x=X]], mc={k=CDto[x=X]}, sc=[CDto[x=X]]]]";

  private static final List<Case> CASES = List.of(
    new Case(
      "a mapper of a pair two levels down, declared before the chain",
      NESTED,
      List.of(UP_CC, "  Mapper<A, ADto> R = map(A.class).to(ADto.class);"),
      NESTED_OWED
    ),
    new Case(
      "a mapper of a pair two levels down, declared after the chain",
      NESTED,
      List.of("  Mapper<A, ADto> R = map(A.class).to(ADto.class);", UP_CC),
      NESTED_OWED
    ),
    new Case(
      "a mapper of a pair two levels down, whose classes are named as a field would be",
      List.of(
        "$.A",
        "public record A(B1 b) { public static A sample() { return new A(new B1(new C1(\"x\"))); } }",
        "$.B1",
        "public record B1(C1 c) {}",
        "$.C1",
        "public record C1(String x) {}",
        "$.AD",
        "public record AD(BD b) {}",
        "$.BD",
        "public record BD(CD c) {}",
        "$.CD",
        "public record CD(String x) {}"
      ),
      List.of(
        "  Mapper<C1, CD> CC = map(C1.class).to(CD.class).set(CD::x).from(C1::x, String::toUpperCase);",
        "  Mapper<A, AD> R = map(A.class).to(AD.class);"
      ),
      "AD[b=BD[c=CD[x=X]]]"
    ),
    new Case(
      "a mapper of a pair two levels down, of classes nested in another",
      List.of(
        "$.A",
        "public record A(N.R0 r) { public static N.R0 sample() { return new N.R0(new N.B1(new N.C1(\"x\"))); } }",
        "$.N",
        "public class N { public record R0(B1 b) {} public record B1(C1 c) {} public record C1(String x) {}" +
          " public record RD(BD b) {} public record BD(CD c) {} public record CD(String x) {} }"
      ),
      List.of(
        "  Mapper<N.C1, N.CD> CC = map(N.C1.class).to(N.CD.class).set(N.CD::x).from(N.C1::x, String::toUpperCase);",
        "  Mapper<N.R0, N.RD> R = map(N.R0.class).to(N.RD.class);"
      ),
      "RD[b=BD[c=CD[x=X]]]"
    ),
    new Case(
      "a mapper of a pair three levels down",
      List.of(
        "$.A",
        "public record A(B1 b) { public static A sample() { return new A(new B1(new Z1(new C1(\"x\")))); } }",
        "$.B1",
        "public record B1(Z1 z) {}",
        "$.Z1",
        "public record Z1(C1 c) {}",
        "$.C1",
        "public record C1(String x) {}",
        "$.ADto",
        "public record ADto(BDto b) {}",
        "$.BDto",
        "public record BDto(ZDto z) {}",
        "$.ZDto",
        "public record ZDto(CDto c) {}",
        "$.CDto",
        "public record CDto(String x) {}"
      ),
      List.of("  Mapper<A, ADto> R = map(A.class).to(ADto.class);", UP_CC),
      "ADto[b=BDto[z=ZDto[c=CDto[x=X]]]]"
    ),
    new Case(
      "a mapper of two enums, held one level down as one value and as a list",
      List.of(
        "$.A",
        "public record A(B1 b) { public static A sample() { return new A(new B1(E1.X, java.util.List.of(E1.X))); } }",
        "$.B1",
        "public record B1(E1 e, java.util.List<E1> es) {}",
        "$.E1",
        "public enum E1 { X }",
        "$.ADto",
        "public record ADto(BDto b) {}",
        "$.BDto",
        "public record BDto(E2 e, java.util.List<E2> es) {}",
        "$.E2",
        "public enum E2 { X }"
      ),
      List.of(
        "  Mapper<E1, E2> EE = map(E1.class).to(E2.class);",
        "  Mapper<A, ADto> R = map(A.class).to(ADto.class);"
      ),
      "ADto[b=BDto[e=X, es=[X]]]"
    ),
    new Case(
      "an optional, a list, a set and a map's values of the chain's own pair",
      List.of(
        "$.A",
        "public record A(java.util.Optional<C1> oc, java.util.List<C1> cs, java.util.Set<C1> sc," +
          " java.util.Map<String, C1> mc) { public static A sample() { final var c = new C1(\"x\"); return new" +
          " A(java.util.Optional.of(c), java.util.List.of(c), java.util.Set.of(c), java.util.Map.of(\"k\", c)); } }",
        "$.C1",
        "public record C1(String x) {}",
        "$.ADto",
        "public record ADto(java.util.Optional<CDto> oc, java.util.List<CDto> cs, java.util.Set<CDto> sc," +
          " java.util.Map<String, CDto> mc) {}",
        "$.CDto",
        "public record CDto(String x) {}"
      ),
      List.of(UP_CC, "  Mapper<A, ADto> R = map(A.class).to(ADto.class);"),
      "ADto[oc=Optional[CDto[x=X]], cs=[CDto[x=X]], sc=[CDto[x=X]], mc={k=CDto[x=X]}]"
    ),
    new Case(
      "a pair on a cycle through the chain's own pair, on data that does not lead back",
      List.of(
        "$.A",
        "public record A(Holder h) { public static A sample() { return new A(new Holder(null)); } }",
        "$.ADto",
        "public record ADto(HolderDto h) {}",
        "$.Holder",
        "public record Holder(A back) {}",
        "$.HolderDto",
        "public record HolderDto(String tag, ADto back) {}"
      ),
      List.of(
        "  Mapper<A, ADto> R = map(A.class).to(ADto.class);",
        "  Mapper<Holder, HolderDto> H = map(Holder.class).to(HolderDto.class).set(HolderDto::tag).to(\"k\");"
      ),
      "ADto[h=HolderDto[tag=k, back=null]]"
    )
  );

  private static final Pattern REFUSED = Pattern.compile("^(\\w+)\\.(\\w+)(?:: | (?:cannot|fills|does not) )");
  private static final Pattern MOVE = Pattern.compile("\\n\\s*Move (\\w+) above (\\w+)");
  private static final Pattern DECLARE = Pattern.compile("\\n\\s*Write +(Mapper<[^\\n]+?) {2,}above (\\w+)");
  private static final Pattern THEN = Pattern.compile("\\n\\s*and +\\.([^\\n]+?) {2,}in (\\w+)");
  private static final Pattern WRITE = Pattern.compile("\\n\\s*Write +\\.([^\\n]+?)(?: {2,}[^\\n]*)?(?=\\n|$)");
  private static final Pattern WAY_BACK = Pattern.compile(
    "\\n\\s*Write +\\.([^\\n]+?)(?: {2,}[^\\n]*)?\\n\\s*with +\\.([^\\n]+?) {2,}in (?:\\w+\\.)?(\\w+), so it leads back"
  );
  private static final Pattern MOVE_BEFORE = Pattern.compile("\\n\\s*(\\w+) {2,}declared after (\\w+)");

  /** The index of the line declaring field {@code name}. */
  private static int lineOf(final List<String> fields, final String name) {
    for (var i = 0; i < fields.size(); i++) if (fields.get(i).matches(".*> " + name + " = .*")) return i;
    throw new IllegalArgumentException("no field " + name + " in " + fields);
  }

  /** {@code fields} with {@code words} added to the chain of field {@code name}. */
  private static void append(final List<String> fields, final String name, final String words) {
    final var at = lineOf(fields, name);
    final var line = fields.get(at);
    fields.set(at, line.substring(0, line.lastIndexOf(';')) + "." + words + ";");
  }

  /**
   * {@code fields} as every refusal of compiling them says to write them, round after round, by the
   * text of each message: a field moved above another, a mapper declared above a chain, and words
   * added to a chain.
   */
  private static List<String> written(final String q, final List<String> types, final List<String> start) {
    final var fields = new ArrayList<>(start);
    for (var round = 0; round < 8; round++) {
      final var files = new ArrayList<>(types);
      files.add("$.M");
      files.add(
        "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n" +
          String.join("\n", fields) +
          "\n}\n"
      );
      final var compiled = ProcessorHarness.compileFully(
        List.of(new BridgeProcessor()),
        List.of(),
        sourcesOf(q + round, files.toArray(String[]::new))
      );
      if (compiled.success()) return fields;
      final var message = compiled.errors().getFirst().getMessage(Locale.ROOT).replace(q + round + ".", "");
      final var refused = REFUSED.matcher(message);
      assertTrue(refused.find(), () -> "a refusal of no chain: " + message);
      final var move = MOVE.matcher(message);
      final var declare = DECLARE.matcher(message);
      final var write = WRITE.matcher(message);
      final var wayBack = WAY_BACK.matcher(message + "\n");
      final var moveBefore = MOVE_BEFORE.matcher(message);
      if (moveBefore.find()) {
        final var moved = fields.remove(lineOf(fields, moveBefore.group(1)));
        fields.add(lineOf(fields, moveBefore.group(2)), moved);
      }
      if (move.find()) {
        final var moved = fields.remove(lineOf(fields, move.group(1)));
        fields.add(lineOf(fields, move.group(2)), moved);
      }
      if (declare.find()) {
        fields.add(lineOf(fields, declare.group(2)), "  " + declare.group(1) + ";");
        final var then = THEN.matcher(message);
        if (then.find()) append(fields, then.group(2), then.group(1));
      } else if (wayBack.find()) {
        append(fields, wayBack.group(3), wayBack.group(2));
        append(fields, refused.group(2), wayBack.group(1));
      } else if (write.find()) {
        append(fields, refused.group(2), write.group(1));
      } else {
        throw new AssertionError("a refusal proposing nothing this test writes:\n" + message + "\nin\n" + fields);
      }
    }
    throw new AssertionError("still refused after eight rounds of what its refusals proposed: " + fields);
  }

  @Test
  @DisplayName("what a refusal of a chain proposes, written as its text says, compiles and maps on both paths")
  void everyProposalCompilesAndMaps() throws ReflectiveOperationException {
    final var failures = new ArrayList<String>();
    var index = 0;
    for (final var cell : CASES) {
      final var q = PACKAGE + ".cpc" + index++;
      final List<String> fields;
      try {
        fields = written(q + "w", cell.types(), cell.fields());
      } catch (final AssertionError proposedWrong) {
        failures.add(cell.name() + ": " + proposedWrong.getMessage());
        continue;
      }
      final var files = new ArrayList<>(cell.types());
      files.add("$.M");
      files.add(
        "import static io.github.eschizoid.telescope.Telescope.map;\nimport io.github.eschizoid.telescope.conversion.Mapper;\n" +
          "public interface M {\n" +
          String.join("\n", fields) +
          "\n}\n"
      );
      final var answers = bothColumns(q, files.toArray(String[]::new), (classes, column) ->
        answer(classes, column + ".M", "R", classes.get(column + ".A").getMethod("sample").invoke(null))
      );
      if (!answers.equals(List.of(cell.owed(), cell.owed()))) {
        failures.add(
          cell.name() + ": owed " + cell.owed() + ", both paths gave " + answers + ", written as\n" + fields
        );
      }
    }
    assertTrue(failures.isEmpty(), () -> failures.size() + " case(s) failed:\n  " + String.join("\n  ", failures));
  }
}

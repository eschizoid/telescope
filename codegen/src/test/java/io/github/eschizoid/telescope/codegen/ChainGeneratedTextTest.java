package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.holder;
import static io.github.eschizoid.telescope.codegen.ChainColumnEdgesTest.join;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.PACKAGE;
import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.sourcesOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.lang.model.SourceVersion;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the processor says around a chain besides the mapper it generates. It claims the newest
 * source level the compiler supports, so javac does not warn, with no source file to suppress it
 * in, that the processor is older than the compilation, which fails a {@code -Werror} build
 * whatever is generated. And the prose of a generated class describes what its members are, never
 * what they cost: generated prose ships in every application that compiled it and cannot be
 * corrected there, so a figure belongs in the published comparison, where it has one home.
 */
class ChainGeneratedTextTest {

  /** Words that appear in generated prose only when it claims something about speed. */
  private static final List<String> COST_CLAIMS = List.of(
    "MapStruct",
    "hot loop",
    "ns/op",
    "faster",
    "slower",
    "floor",
    "zero-cost",
    "overhead"
  );

  /** A chain over two records, and one over two sealed interfaces converting case by case. */
  private static final String[] CHAINS = join(
    new String[] {
      "$.Src",
      "public record Src(String id) {}",
      "$.Dst",
      "public record Dst(String id) {}",
      "$.Root",
      "public sealed interface Root permits SA {}",
      "$.SA",
      "public record SA(String v) implements Root {}",
      "$.TRoot",
      "public sealed interface TRoot permits TA {}",
      "$.TA",
      "public record TA(String v) implements TRoot {}",
    },
    holder(
      "M",
      "  Mapper<Src, Dst> PLAIN = map(Src.class).to(Dst.class);\n",
      "  Mapper<Root, TRoot> SEALED = map(Root.class).to(TRoot.class);\n"
    )
  );

  @Test
  @DisplayName("the processor claims the newest source level, so a chain draws no warning without a source file")
  void noSourceVersionWarningAtTheNewestLevel() {
    final var options = List.of(
      "--release",
      Integer.toString(SourceVersion.latestSupported().runtimeVersion().feature()),
      "-Xlint:all"
    );
    final var compilation = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      options,
      sourcesOf(PACKAGE + ".cgtv", CHAINS)
    );
    assertTrue(compilation.success(), compilation::errorMessages);
    assertTrue(
      compilation
        .generated()
        .keySet()
        .stream()
        .anyMatch(name -> name.endsWith("M_PLAIN")),
      () -> "the processor generated no mapper for the chain: " + compilation.generated().keySet()
    );
    final var sourceless = compilation
      .diagnostics()
      .stream()
      .filter(d -> d.getKind() == Diagnostic.Kind.WARNING || d.getKind() == Diagnostic.Kind.MANDATORY_WARNING)
      .filter(d -> d.getSource() == null)
      .map(d -> d.getMessage(Locale.ROOT))
      .toList();
    assertTrue(sourceless.isEmpty(), () -> "warnings with no source file: " + sourceless);
  }

  @Test
  @DisplayName("a chain's generated classes describe what their members are, never what they cost")
  void generatedProseMakesNoCostClaim() {
    final var compilation = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      sourcesOf(PACKAGE + ".cgtc", CHAINS)
    );
    assertTrue(compilation.success(), compilation::errorMessages);
    final var generated = compilation.generated();
    final var failures = new ArrayList<String>();
    for (final var field : List.of("M_PLAIN", "M_SEALED")) {
      final var mapper = generated
        .entrySet()
        .stream()
        .filter(e -> e.getKey().endsWith(field))
        .map(Map.Entry::getValue)
        .findFirst();
      if (mapper.isEmpty()) {
        failures.add("no class generated for " + field + " among " + generated.keySet());
        continue;
      }
      // The control: the constant other code calls is still described, so deleting the prose
      // outright is no way to pass.
      if (!mapper.get().contains("BRIDGE_FN") || !mapper.get().contains("Directly-callable")) {
        failures.add(field + " no longer describes the constant it is called through:\n" + mapper.get());
      }
    }
    for (final var e : generated.entrySet()) {
      for (final var claim : COST_CLAIMS) {
        if (e.getValue().contains(claim)) failures.add(e.getKey() + " claims '" + claim + "'");
      }
    }
    assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
  }
}

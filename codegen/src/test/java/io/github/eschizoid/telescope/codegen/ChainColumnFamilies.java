package io.github.eschizoid.telescope.codegen;

import static io.github.eschizoid.telescope.codegen.CrossPathCorpusTest.*;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * The families of the chain column, each cell a {@code map(...).to(...)} chain written in {@link
 * ChainColumnCorpus} and held to what it owes.
 *
 * <p>Each cell is held to the value its description in {@link CrossPathCorpusTest} owes, on the
 * runtime path and as generated code, which {@link ChainColumn} runs. A cell the chain answers
 * otherwise, or cannot say, is in {@link ChainColumnRegisters} with its reason, and an entry no
 * cell reaches fails its family, as does a chain written for a cell the family does not run. The
 * families are run by four test classes, by area, so they take the parallel test JVMs apart from
 * the corpus.
 */
final class ChainColumnFamilies {

  /** What a cell whose family judges its own answer renders when the family finds it as owed. */
  private static final String AS_OWED = "as owed";

  /** A family of the corpus: its name, the head its classes are led by, and its cells. */
  record Column(String name, String head, List<ChainColumn.Cell> cells) {}

  private ChainColumnFamilies() {}

  static Column variableTransforms() {
    return transforms("VARIABLE_TRANSFORMS", "Vt", VARIABLE_TRANSFORMS);
  }

  static Column setterTransforms() {
    return transforms("SETTER_TRANSFORMS", "Ts", SETTER_TRANSFORMS);
  }

  static Column renamedConversions() {
    return transforms("RENAMED_CONVERSIONS", "Rc", RENAMED_CONVERSIONS);
  }

  static Column computedFromSource() {
    return transforms("COMPUTED_FROM_SOURCE", "Cs", COMPUTED_FROM_SOURCE);
  }

  static Column[] paths() {
    return new Column[] {
      paths("NESTED_SOURCE_PATHS", "Ns", NESTED_SOURCE_PATHS),
      paths("NESTED_TARGET_PATHS", "Nt", NESTED_TARGET_PATHS),
      paths("SHORTHAND_PATHS", "Nh", SHORTHAND_PATHS),
      paths("BOTH_SIDES_PATHS", "Nb", BOTH_SIDES_PATHS),
      paths("NAVIGATOR_PATHS", "Nv", NAVIGATOR_PATHS),
    };
  }

  static Column[] rowsAndStrategies() {
    return new Column[] {
      paths("WHEN_ROWS", "Wh", WHEN_ROWS),
      paths("SETTERS_KEPT", "Hk", SETTERS_KEPT),
      paths("STRATEGIES_KEPT", "Sk", STRATEGIES_KEPT),
      paths("ROW_FILLED_NAMESAKES", "Rn", ROW_FILLED_NAMESAKES),
      paths("PATH_OBJECT_UNWRITTEN", "Pu", PATH_OBJECT_UNWRITTEN),
      paths("DERIVED_UNPAIRED", "Dv", DERIVED_UNPAIRED),
    };
  }

  static Column[] sealedAndGeneric() {
    return new Column[] {
      family("SEALED_CELLS", "Sd", SEALED_CELLS, c -> plain(c.name(), c.forward())),
      family("GENERIC_RECORD_CELLS", "Gr", GENERIC_RECORD_CELLS, c -> plain(c.name(), c.forward())),
    };
  }

  static Column[] enumsAndBuiltIns() {
    return new Column[] {
      family("ENUM_CELLS", "En", ENUM_CELLS, c -> plain(c.name(), c.forward())),
      family("BUILT_IN_CELLS", "Bi", BUILT_IN_CELLS, c -> plain(c.name(), c.forward())),
    };
  }

  static Column cycles() {
    return family("CYCLES", "Cy", CYCLES, c -> plain(c.name(), c.forward()));
  }

  static Column[] viaRows() {
    return new Column[] {
      family("VIA_VARIABLES", "Vm", VIA_VARIABLES, ChainColumnFamilies::viaCell),
      family("VIA_CASTS", "Vk", VIA_CASTS, ChainColumnFamilies::viaCell),
    };
  }

  static Column[] results() {
    return new Column[] {
      family("RESULT_ROWS", "Tr", RESULT_ROWS, row ->
        described(
          row.name(),
          prefix ->
            row.forward().replace("%2$s", PACKAGE + "." + prefix + "Tgt").replace("%3$s", PACKAGE + "." + prefix),
          (value, prefix) -> outcomeOf(() -> value)
        )
      ),
      family("RAW_WRITES", "Pw", RAW_WRITES, row -> plain(row.name(), row.forward())),
      family("GENERIC_RESULTS", "Xg", GENERIC_RESULTS, row ->
        plain(row.forward() + " from " + row.source() + " into " + row.target(), row.owed())
      ),
    };
  }

  static Column containerGrid() {
    final var cells = new ArrayList<ChainColumn.Cell>();
    for (final var family : FAMILIES) {
      for (final var element : ELEMENTS) {
        final var name = family.name() + "/" + element.name();
        cells.add(
          custom(
            name,
            (classes, prefix) ->
              classes
                .get(PACKAGE + "." + prefix + "Src")
                .getConstructors()[0].newInstance(items(classes, prefix, family, element)),
            (value, prefix) -> {
              final var outcome = Outcome.of(value, value.getClass().getMethod("items").invoke(value));
              return owed(prefix, family, element, outcome)
                .map(problem -> outcome + " (" + problem + ")")
                .orElse(AS_OWED);
            },
            prefix -> AS_OWED,
            KNOWN_REFUSALS.containsKey(name)
          )
        );
      }
    }
    return new Column("CONTAINER_GRID", "C", cells);
  }

  static Column fixedPairings() {
    return family("FIXED_PAIRINGS", "Fx", FIXED_PAIRINGS, pairing ->
      custom(
        pairing.name(),
        (classes, prefix) ->
          classes
            .get(PACKAGE + "." + prefix + "Src")
            .getConstructors()[0].newInstance(
              fixedInput(classes, prefix, pairing.src().formatted(prefix), pairing.input())
            ),
        (value, prefix) -> Outcome.of(value, value.getClass().getMethod("items").invoke(value)).toString(),
        prefix ->
          pairing.owed().startsWith(REFUSED)
            ? pairing.owed()
            : prefix +
              "Tgt[items=" +
              pairing.owed().formatted(prefix, PACKAGE + "." + prefix).replaceFirst(" in ", "] in "),
        pairing.owed().startsWith(REFUSED)
      )
    );
  }

  static Column sameTypedContainers() {
    final var input = new AtomicReference<Object>();
    return family("SAME_TYPED_INPUTS", "St", SAME_TYPED_INPUTS, row ->
      custom(
        row.name(),
        (classes, prefix) -> {
          input.set(row.input().get());
          return newRecord(classes.get(PACKAGE + "." + prefix + "Src"), input.get());
        },
        (value, prefix) -> attempt(input.get(), () -> value.getClass().getMethod("items").invoke(value)),
        prefix -> row.owed(),
        false
      )
    );
  }

  static Column[] viaContainersAndFormats() {
    return new Column[] {
      family("VIA_CONTAINERS", "Vc", viaContainers(), row ->
        described(row.name(), prefix -> row.forward(), (value, prefix) -> childrenHeld(prefix, () -> value))
      ),
      family("FORMAT_CELLS", "Fm", FORMAT_CELLS, c -> plain(c.name(), c.forward())),
    };
  }

  static Column[] refusals() {
    return new Column[] {
      family("SOURCES_CLAIMED_TWICE", "Sct", SOURCES_CLAIMED_TWICE, r -> refused(r.name())),
      family("SETTERS_DROPS", "Hd", SETTERS_DROPS, r -> refused(r.name())),
      family("DEFAULT_UNBUILT", "Du", DEFAULT_UNBUILT, r -> refused(r.name())),
      family("AUTO_DROPS", "Ad", AUTO_DROPS, r -> refused(r.name())),
      family("WRITABLE_UNPAIRED", "Wg", WRITABLE_UNPAIRED, r -> refused(r.name())),
      family("UNPAIRED_BESIDE", "Ub", UNPAIRED_BESIDE, r -> refused(r.name())),
      family("VIA_NEVER_FITS", "Vn", VIA_NEVER_FITS, r -> refused(r.name())),
      family("GENERIC_SEALED_REFUSALS", "Gs", GENERIC_SEALED_REFUSALS, r -> refused(r.name())),
    };
  }

  /**
   * A cell the older form refuses: held when the chain refuses on both paths, in its own words. Its
   * input is {@code Src.sample()}, or the source built from nulls and zeros where it gives none.
   */
  private static ChainColumn.Cell refused(final String name) {
    final var cell = described(
      name,
      prefix -> REFUSED + "the older form refuses",
      (value, prefix) -> shapeOf(() -> value)
    );
    return new ChainColumn.Cell(
      cell.family(),
      cell.name(),
      (classes, prefix) -> anyInstance(classes.get(PACKAGE + "." + prefix + "Src")),
      cell.render(),
      cell.owed(),
      true,
      cell.generators(),
      cell.options()
    );
  }

  /**
   * {@code type}'s {@code sample()}, or an instance made by its first public constructor from
   * defaults.
   */
  private static Object anyInstance(final Class<?> type) throws ReflectiveOperationException {
    try {
      return type.getMethod("sample").invoke(null);
    } catch (final NoSuchMethodException e) {
      final var constructor = type.getConstructors()[0];
      final var arguments = new Object[constructor.getParameterCount()];
      for (var i = 0; i < arguments.length; i++) {
        final var parameter = constructor.getParameterTypes()[i];
        if (parameter == boolean.class) arguments[i] = false;
        else if (parameter == char.class) arguments[i] = '\0';
        else if (parameter.isPrimitive()) arguments[i] = Array.get(Array.newInstance(parameter, 1), 0);
      }
      return constructor.newInstance(arguments);
    }
  }

  private static ChainColumn.Cell custom(
    final String name,
    final ChainColumn.Input input,
    final ChainColumn.Render render,
    final Function<String, String> owed,
    final boolean owesRefusal
  ) {
    return new ChainColumn.Cell("", name, input, render, owed, owesRefusal, List::of, List.of("-parameters"));
  }

  private static ChainColumn.Cell viaCell(final ViaVariable row) {
    return described(row.name(), prefix -> row.forward(), (value, prefix) -> childHeld(prefix, () -> value));
  }

  private static Column transforms(final String family, final String head, final List<VariableTransform> rows) {
    return family(family, head, rows, row -> plain(row.name(), row.forward()));
  }

  private static Column paths(final String family, final String head, final List<NestedPath> rows) {
    return family(family, head, rows, row -> plain(row.name(), row.forward()));
  }

  private static <R> Column family(
    final String name,
    final String head,
    final List<R> rows,
    final Function<R, ChainColumn.Cell> cell
  ) {
    return new Column(name, head, rows.stream().map(cell).toList());
  }

  /** A cell whose answer is its shape and whose owed value names no class. */
  private static ChainColumn.Cell plain(final String name, final String forward) {
    return described(name, forward::formatted, (value, prefix) -> shapeOf(() -> value));
  }

  /** A cell whose input is {@code Src.sample()}. */
  private static ChainColumn.Cell described(
    final String name,
    final Function<String, String> forward,
    final ChainColumn.Render render
  ) {
    return new ChainColumn.Cell(
      "",
      name,
      (classes, prefix) -> classes.get(PACKAGE + "." + prefix + "Src").getMethod("sample").invoke(null),
      render,
      forward,
      forward.apply("").startsWith(REFUSED),
      List::of,
      List.of("-parameters")
    );
  }

  /**
   * Fails the calling test with every cell of {@code families} that is neither as owed nor
   * registered.
   */
  static void holds(final Column... families) {
    final var failures = new ArrayList<String>();
    for (final var family : families) failures.addAll(heldOrNot(family));
    assertTrue(
      failures.isEmpty(),
      () -> failures.size() + " chain cell(s) failed:\n  " + String.join("\n  ", failures)
    );
  }

  /**
   * The cells of {@code family}, each run as a chain with classes led by its head, held to what it
   * owes or to its entry in {@link ChainColumnRegisters}: the failures, one line each.
   */
  private static List<String> heldOrNot(final Column family) {
    final var failures = new ArrayList<String>();
    final var seen = new LinkedHashSet<String>();
    var index = 0;
    for (final var described : family.cells()) {
      // A name is a key of the registers, so it is kept on one line.
      final var oneLine = described.name().replace('\n', ' ');
      final var name = seen.contains(family.name() + ": " + oneLine) ? oneLine + " #" + index : oneLine;
      final var cell = new ChainColumn.Cell(
        family.name(),
        name,
        described.input(),
        described.render(),
        described.owed(),
        described.owesRefusal(),
        described.generators(),
        described.options()
      );
      seen.add(cell.key());
      final var outcome = ChainColumn.run(
        cell,
        family.head() + (50000 + index),
        family.head() + (70000 + index),
        MethodHandles.lookup()
      );
      index++;
      ChainColumnRegisters.report(outcome);
      final var problem = ChainColumnRegisters.problem(outcome);
      if (problem != null) failures.add(problem);
      for (final var older : ChainRefusalWords.in(outcome.spoken())) {
        failures.add(cell.key() + ": a refusal of the chain names what a chain does not write: " + older);
      }
    }
    for (final var written : ChainColumnCorpus.names(family.name())) {
      if (!seen.contains(family.name() + ": " + written)) failures.add(
        family.name() + ": " + written + ": a chain is written for the cell, and no cell runs it"
      );
    }
    failures.addAll(ChainColumnRegisters.unreached(family.name(), seen));
    failures.addAll(ChainColumnRefusals.unreached(family.name()));
    ChainColumnRefusals.written(family.name());
    return failures;
  }
}

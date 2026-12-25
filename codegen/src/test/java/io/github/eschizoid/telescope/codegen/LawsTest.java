package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The laws of {@code docs/laws.md}, held by a machine that tries to break them: for each seed it
 * invents models of {@code map} and {@code apply}, values and faults, runs them on both paths and
 * holds every run to the interpreter of the rules and to the other path. The build runs {@link
 * LawsRun#BUILD_SEEDS}; {@code TELESCOPE_LAWS_SEED}, {@code TELESCOPE_LAWS_SEEDS} and {@code
 * TELESCOPE_LAWS_VALUES} in the environment run any other seeds. A law the build does not hold is
 * in {@link LawsRun#KNOWN} with the find that breaks it.
 */
class LawsTest {

  @Test
  @DisplayName("no invented model, value or fault breaks a law of map or apply the build holds")
  void theLawsHold() {
    final var first = System.getenv("TELESCOPE_LAWS_SEED");
    final var seeds = new ArrayList<Long>();
    if (first == null) seeds.addAll(LawsRun.BUILD_SEEDS);
    else {
      final var count = Integer.parseInt(System.getenv().getOrDefault("TELESCOPE_LAWS_SEEDS", "20"));
      for (var i = 0; i < count; i++) seeds.add(Long.parseLong(first) + i);
    }
    final var values = Integer.parseInt(System.getenv().getOrDefault("TELESCOPE_LAWS_VALUES", "" + LawsRun.VALUES));
    System.out.println(
      "law machine: seeds " + seeds.getFirst() + " to " + seeds.getLast() + ", " + values + " values a model"
    );
    final var machine = LawsRun.run(seeds, values);
    final var known = machine
      .finds()
      .stream()
      .filter(f -> LawsRun.KNOWN.containsKey(f.law()))
      .map(Object::toString)
      .toList();
    if (!known.isEmpty()) System.out.println(
      known.size() + " finds of laws the build does not hold:\n\n" + String.join("\n\n", known)
    );
    final List<LawsMachine.Find> broken = machine.broken();
    assertTrue(
      broken.isEmpty(),
      () -> broken.size() + " laws broken:\n\n" + String.join("\n\n", broken.stream().map(Object::toString).toList())
    );
  }
}

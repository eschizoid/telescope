package io.github.eschizoid.telescope.codegen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The seeds the law machine runs and the laws it holds, for the build's test and for a run of any
 * size started by hand: {@code java ... LawsRun [first seed] [seeds] [values]}, which prints every
 * find and the seed to run it again with.
 */
final class LawsRun {

  private LawsRun() {}

  /**
   * The seeds the build runs, each making three models of map and three of apply. Among the rest,
   * they make an update whose map must keep the entries not sent, a refusal after a write is worked
   * out, and a nullable object mapped into an {@code Optional} of another class.
   */
  static final List<Long> BUILD_SEEDS = List.of(1L, 4L, 6L, 7L, 9L, 11L);

  /** How many models of each kind one seed invents. */
  static final int MODELS = 3;

  /** How many values each model is run with in the build. */
  static final int VALUES = 5;

  /**
   * Laws the build does not hold, each with the find that breaks it on {@code main}. A law leaves
   * this map when its find is fixed.
   */
  static final Map<String, String> KNOWN = Map.of(
    "map.paths.first",
    "the paths convert a pair's properties in different orders, so of two refusals they name different ones",
    "map.processor.service",
    "a chain with a using and a list filling a set generates a call handing the bean to a conversion that takes none"
  );

  /**
   * The find "chains of one name in two packages": two chains held by fields of one class and field
   * name, in two packages of one compilation, share the generated code's lambdas, and the build
   * fails. While true, each model names its mappers' interface after itself.
   */
  static final boolean ONE_NAME_IN_TWO_PACKAGES_FAILS = true;

  /**
   * The find "a matched collection's getter is read after the writes start": on both paths, the
   * getter of the collection an {@code each} writes is called while the writes are made, also where
   * nothing was sent for it, so one that throws leaves the writes made before it. While true, the
   * machine does not hold the fault law at that one getter.
   */
  static final boolean GETTER_AFTER_WRITES = true;

  /** Runs {@code seeds} and gives the machine, its finds in it. */
  static LawsMachine run(final List<Long> seeds, final int values) {
    final var machine = new LawsMachine(values, KNOWN);
    for (final var seed : seeds) machine.run(seed, MODELS, MODELS);
    return machine;
  }

  public static void main(final String[] args) {
    final var first = args.length > 0 ? Long.parseLong(args[0]) : System.nanoTime();
    final var count = args.length > 1 ? Integer.parseInt(args[1]) : BUILD_SEEDS.size();
    final var values = args.length > 2 ? Integer.parseInt(args[2]) : VALUES;
    final var seeds = new ArrayList<Long>();
    if (args.length == 0) seeds.addAll(BUILD_SEEDS);
    else for (var i = 0; i < count; i++) seeds.add(first + i);
    System.out.println(
      "law machine: seeds " + seeds.getFirst() + " to " + seeds.getLast() + ", " + values + " values a model"
    );
    final var started = System.nanoTime();
    final var machine = run(seeds, values);
    for (final var find : machine.finds()) System.out.println(find + "\n");
    final var runtime = Runtime.getRuntime();
    System.out.printf(
      "%d finds in %.1f s, %d MB of heap in use%n",
      machine.finds().size(),
      (System.nanoTime() - started) / 1e9,
      (runtime.totalMemory() - runtime.freeMemory()) >> 20
    );
  }
}

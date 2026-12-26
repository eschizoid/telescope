package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/**
 * The updaters {@link UpdateBenchmark} and {@link UpdateCollectionBenchmark} measure, each writing
 * what was sent into an object held, whose code telescope-codegen writes.
 */
interface UpMappers {
  Updater<UpNarrowSent, UpNarrow> NARROW = apply(UpNarrowSent.class).to(UpNarrow.class);

  Updater<UpWideSent, UpWide> WIDE = apply(UpWideSent.class).to(UpWide.class);

  Updater<UpLineEdit, UpLine> LINE = apply(UpLineEdit.class).to(UpLine.class).matching(UpLine::getId);

  Updater<UpLinesEdit, UpOrder> LINES = apply(UpLinesEdit.class).to(UpOrder.class).each(UpOrder::getLines, LINE);

  Updater<UpTagsEdit, UpOrder> TAGS = apply(UpTagsEdit.class).to(UpOrder.class);

  /**
   * The same updaters in a nested class, for which no code is written, so they run on the runtime
   * path; the lines name the line updater of this class, so no generated code runs below them.
   */
  final class Runtime {

    private Runtime() {}

    static final Updater<UpNarrowSent, UpNarrow> NARROW = apply(UpNarrowSent.class).to(UpNarrow.class);

    static final Updater<UpWideSent, UpWide> WIDE = apply(UpWideSent.class).to(UpWide.class);

    static final Updater<UpLineEdit, UpLine> LINE = apply(UpLineEdit.class).to(UpLine.class).matching(UpLine::getId);

    static final Updater<UpLinesEdit, UpOrder> LINES = apply(UpLinesEdit.class)
      .to(UpOrder.class)
      .each(UpOrder::getLines, LINE);

    static final Updater<UpTagsEdit, UpOrder> TAGS = apply(UpTagsEdit.class).to(UpOrder.class);
  }
}

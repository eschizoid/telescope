package io.github.eschizoid.telescope.quarkus.tests.runtimeinit;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.tests.services.Catalog;
import io.github.eschizoid.telescope.quarkus.tests.services.Line;
import io.github.eschizoid.telescope.quarkus.tests.services.LineChanges;

/** An updater whose word asks the {@code Catalog} bean for the price. */
public interface PricedLines {
  Updater<LineChanges, Line> PRICED = apply(LineChanges.class)
    .to(Line.class)
    .set(Line::getPrice)
    .fromService(Catalog::price);

  /** The provider the processor generates for the updater, which an application registers. */
  String[] PROVIDERS = { "io.github.eschizoid.telescope.quarkus.tests.runtimeinit.PricedLines_PRICEDProvider" };
}

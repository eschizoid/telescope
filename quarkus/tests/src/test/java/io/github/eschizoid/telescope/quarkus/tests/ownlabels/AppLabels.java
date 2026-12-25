package io.github.eschizoid.telescope.quarkus.tests.ownlabels;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Sku;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.SkuLabel;

/** The application's own mapper, of the type two modules of their own declare a mapper of. */
public interface AppLabels {
  Mapper<Sku, SkuLabel> LABEL = map(Sku.class).to(SkuLabel.class);

  /** The provider the processor generates for the mapper, which an application registers. */
  String[] PROVIDERS = { "io.github.eschizoid.telescope.quarkus.tests.ownlabels.AppLabels_LABELProvider" };
}

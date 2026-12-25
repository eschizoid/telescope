package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Sku;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.SkuLabel;
import jakarta.inject.Singleton;

/** A bean asking, with no name, for a mapper of a type several fields declare. */
@Singleton
public class NeedsLabels {

  final Mapper<Sku, SkuLabel> labels;

  NeedsLabels(final Mapper<Sku, SkuLabel> labels) {
    this.labels = labels;
  }
}

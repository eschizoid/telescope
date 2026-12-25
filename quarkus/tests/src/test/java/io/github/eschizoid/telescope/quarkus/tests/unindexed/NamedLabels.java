package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Sku;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.SkuLabel;
import jakarta.inject.Named;
import jakarta.inject.Singleton;

/** A bean picking the application's own mapper by its name among fields of one type. */
@Singleton
public class NamedLabels {

  public final Mapper<Sku, SkuLabel> labels;

  NamedLabels(@Named("AppLabels.LABEL") final Mapper<Sku, SkuLabel> labels) {
    this.labels = labels;
  }
}

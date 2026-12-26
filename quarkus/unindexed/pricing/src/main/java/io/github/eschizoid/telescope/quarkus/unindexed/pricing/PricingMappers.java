package io.github.eschizoid.telescope.quarkus.unindexed.pricing;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Mappers of a module no Quarkus build indexes: one asking a bean of the application, which a
 * mapper of another module converts through, and one of the same type as a mapper of that other
 * module.
 */
public interface PricingMappers {
  Mapper<Price, PriceTag> TAG = map(Price.class).to(PriceTag.class).set(PriceTag::text).fromService(Currency::format);

  Mapper<Sku, SkuLabel> LABEL = map(Sku.class).to(SkuLabel.class);
}

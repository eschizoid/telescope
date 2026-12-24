package io.github.eschizoid.telescope.quarkus.tests.receipts.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Sale;

/** The shop's receipt for a sale. */
public interface ShopMappers {
  ForwardMapper<Sale, Receipt> RECEIPT = map(Sale.class).to(Receipt.class).set(Receipt::note).from(Sale::shopNote);

  /** The provider the processor generates for the chain, which an application registers. */
  String[] PROVIDERS = { "io.github.eschizoid.telescope.quarkus.tests.receipts.shop.ShopMappers_RECEIPTProvider" };
}

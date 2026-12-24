package io.github.eschizoid.telescope.quarkus.tests.receipts.warehouse;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Sale;

/** The warehouse's receipt for a sale, of the same pair as the shop's. */
public interface WarehouseMappers {
  ForwardMapper<Sale, Receipt> RECEIPT = map(Sale.class).to(Receipt.class).set(Receipt::note).from(Sale::binNote);

  /** The provider the processor generates for the chain, which an application registers. */
  String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.receipts.warehouse.WarehouseMappers_RECEIPTProvider",
  };
}

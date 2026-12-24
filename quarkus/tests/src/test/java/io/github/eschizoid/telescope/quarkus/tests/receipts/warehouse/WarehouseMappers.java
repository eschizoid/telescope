package io.github.eschizoid.telescope.quarkus.tests.receipts.warehouse;

import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Sale;

/**
 * The warehouse's receipt for a sale, of the same pair as the shop's. One compilation refuses a
 * second mapper of a pair, so a warehouse module of its own would declare it; here its provider,
 * which that module's processor would write, is {@link WarehouseReceiptProvider}.
 */
public final class WarehouseMappers {

  public static final ForwardMapper<Sale, Receipt> RECEIPT = Telescope.mapperForward(
    Sale.class,
    Receipt.class,
    to(Sale::binNote, Receipt::note)
  );

  /** The provider standing for the warehouse module's, which an application registers. */
  public static final String[] PROVIDERS = { WarehouseReceiptProvider.class.getName() };

  private WarehouseMappers() {}
}

package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Receipt;
import io.github.eschizoid.telescope.quarkus.tests.receipts.Sale;
import io.github.eschizoid.telescope.quarkus.tests.receipts.shop.ShopMappers;
import io.github.eschizoid.telescope.quarkus.tests.receipts.warehouse.WarehouseMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * Two mapper fields of one pair, a receipt for the shop and one for the warehouse, are two beans,
 * each named after its field and injected by that name.
 */
class TwoMappersOfOnePairTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClasses(Sale.class, Receipt.class, ShopMappers.class, WarehouseMappers.class)
      .addPackage(ShopMappers.class.getPackage())
      .addPackage(WarehouseMappers.class.getPackage())
      .addAsServiceProvider(
        BridgeProvider.class.getName(),
        Stream.concat(Stream.of(ShopMappers.PROVIDERS), Stream.of(WarehouseMappers.PROVIDERS)).toArray(String[]::new)
      )
  );

  @Inject
  @Named("ShopMappers.RECEIPT")
  ForwardMapper<Sale, Receipt> shop;

  @Inject
  @Named("WarehouseMappers.RECEIPT")
  ForwardMapper<Sale, Receipt> warehouse;

  @Test
  @DisplayName("each of two fields of one pair is injected by its name, as the field's own mapper")
  void eachIsInjectedByItsName() {
    final var sale = new Sale("S-1", "gift wrap", "bin 7");
    assertThat(shop.forward(sale)).isEqualTo(new Receipt("S-1", "gift wrap"));
    assertThat(warehouse.forward(sale)).isEqualTo(new Receipt("S-1", "bin 7"));
  }
}

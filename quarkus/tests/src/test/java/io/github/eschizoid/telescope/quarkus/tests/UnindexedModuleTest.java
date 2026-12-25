package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.quarkus.tests.unindexed.Stockroom;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Price;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.PriceTag;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.Sku;
import io.github.eschizoid.telescope.quarkus.unindexed.pricing.SkuLabel;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Bin;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.BinView;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Crate;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.CrateMappers;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.CrateView;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.Rack;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.RackChanges;
import io.github.eschizoid.telescope.quarkus.unindexed.stock.StockMappers;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The mappers and updaters of modules of their own that carry no index, listed only in their {@code
 * META-INF/services}, are injected into a bean of the application: a field of an interface, an
 * updater of a class of the package alone bound to the bean its words ask, and a mapper converting
 * through a mapper of a third module, bound to the bean that one asks. A field nothing asks for has
 * no bean.
 */
class UnindexedModuleTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addClasses(Stockroom.class)
  );

  @Inject
  Stockroom stockroom;

  @Inject
  BeanManager beans;

  @Test
  @DisplayName("a mapper of an interface in a module no build indexes is injected as the field's own value")
  void aMapperOfAnInterfaceIsInjected() {
    assertThat(stockroom.bins).isSameAs(StockMappers.BIN);
    assertThat(stockroom.bins.map(new Bin("B-1", 4))).isEqualTo(new BinView("B-1", 4));
  }

  @Test
  @DisplayName("an updater of a class of the package alone is injected, bound to the bean it asks")
  void anUpdaterIsBoundToItsService() {
    final var rack = new Rack();
    stockroom.racks.replace(rack, new RackChanges(null, "mug", 2));
    assertThat(rack.getPrice()).isEqualTo(6);
  }

  @Test
  @DisplayName("a mapper converting through a mapper of a third module is bound to the bean that one asks")
  void aMapperNamingAThirdModuleIsBound() {
    assertThat(stockroom.crates).isNotSameAs(CrateMappers.CRATE);
    assertThat(stockroom.crates.map(new Crate("C-1", new Price(1250)))).isEqualTo(
      new CrateView("C-1", new PriceTag("$12.50"))
    );
  }

  @Test
  @DisplayName("the name at an injection point picks one module's mapper among two of one type")
  void aNamePicksOneModulesMapper() {
    assertThat(stockroom.labels).isSameAs(StockMappers.LABEL);
    assertThat(stockroom.labels.map(new Sku("S-1"))).isEqualTo(new SkuLabel("S-1"));
  }

  @Test
  @DisplayName(
    "a field of such a module nothing asks for has no bean: the mapper converted through, the one the name" +
      " passed over, and one whose service has no bean"
  )
  void aFieldNothingAsksForHasNoBean() {
    assertThat(beans.getBeans("PricingMappers.TAG")).isEmpty();
    assertThat(beans.getBeans("PricingMappers.LABEL")).isEmpty();
    assertThat(beans.getBeans("IdleMappers.IDLE")).isEmpty();
  }
}

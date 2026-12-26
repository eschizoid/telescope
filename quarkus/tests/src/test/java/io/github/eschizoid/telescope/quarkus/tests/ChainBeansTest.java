package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.quarkus.tests.chains.Box;
import io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers;
import io.github.eschizoid.telescope.quarkus.tests.chains.Crate;
import io.github.eschizoid.telescope.quarkus.tests.chains.Label;
import io.github.eschizoid.telescope.quarkus.tests.chains.Letter;
import io.github.eschizoid.telescope.quarkus.tests.chains.LetterView;
import io.github.eschizoid.telescope.quarkus.tests.chains.Parcel;
import io.github.eschizoid.telescope.quarkus.tests.chains.ParcelView;
import io.github.eschizoid.telescope.quarkus.tests.chains.Pricer;
import io.github.eschizoid.telescope.quarkus.tests.chains.Shipment;
import io.github.eschizoid.telescope.quarkus.tests.chains.ShipmentView;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * A field holding a {@code map(...).to(...)} chain, with no annotation, is a bean of the field's
 * generic type like a {@code @Bridge} field: two chains of one raw type and one source are told
 * apart by their target, one whose chain asks a bean for a property is bound to it, and one between
 * two sealed interfaces runs the class generated for it.
 */
class ChainBeansTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar
      .addClass(Pricers.class)
      .addPackage(ChainMappers.class.getPackage())
      .addAsServiceProvider(BridgeProvider.class.getName(), ChainMappers.PROVIDERS)
  );

  @ApplicationScoped
  public static class Pricers {

    @Produces
    @Singleton
    Pricer pricer() {
      return new Pricer(3);
    }
  }

  @Inject
  Mapper<Box, Crate> crates;

  @Inject
  Mapper<Box, Label> labels;

  @Inject
  Mapper<Shipment, ShipmentView> shipments;

  @Inject
  @Named("ChainMappers.CRATE")
  Mapper<Box, Crate> namedCrates;

  @Test
  @DisplayName("a chain asking a bean is injected by its type or its name, bound to the bean")
  void boundChainIsInjected() {
    assertThat(crates.map(new Box("gift", 2)).getPrice()).isEqualTo(6);
    assertThat(namedCrates.map(new Box("gift", 4)).getPrice()).isEqualTo(12);
  }

  @Test
  @DisplayName("a chain asking nothing is injected by its type as the field's own value")
  void plainChainIsItsOwnValue() {
    assertThat(labels).isSameAs(ChainMappers.LABEL);
    assertThat(labels.map(new Box("gift", 1))).isEqualTo(new Label("gift"));
  }

  @Test
  @DisplayName("a chain between two sealed interfaces is injected by its type and runs its generated class")
  void sealedChainRunsGeneratedCode() {
    assertThat(shipments).isSameAs(ChainMappers.SHIPMENT);
    assertThat(shipments.map(new Parcel(300))).isEqualTo(new ParcelView(300));
    assertThat(shipments.map(new Letter("ann"))).isEqualTo(new LetterView("ann"));
    assertThat(shipments.explain().toString()).contains(
      "generated code, io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers_SHIPMENT"
    );
  }
}

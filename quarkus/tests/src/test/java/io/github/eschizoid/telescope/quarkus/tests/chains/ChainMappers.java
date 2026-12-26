package io.github.eschizoid.telescope.quarkus.tests.chains;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Two chains from one source, with no annotation: one asks a bean for a property, the other names
 * nothing; and a chain between two sealed interfaces.
 */
public interface ChainMappers {
  Mapper<Box, Crate> CRATE = map(Box.class).to(Crate.class).set(Crate::getPrice).fromService(Pricer::price);

  Mapper<Box, Label> LABEL = map(Box.class).to(Label.class);

  Mapper<Shipment, ShipmentView> SHIPMENT = map(Shipment.class).to(ShipmentView.class);

  /** The providers the processor generates for these chains, which an application registers. */
  String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers_CRATEProvider",
    "io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers_LABELProvider",
    "io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers_SHIPMENTProvider",
  };
}

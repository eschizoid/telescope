package io.github.eschizoid.telescope.quarkus.tests.chains;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.ForwardMapper;

/**
 * Two chains from one source, with no annotation: one asks a bean for a property, the other names
 * nothing.
 */
public interface ChainMappers {
  ForwardMapper<Box, Crate> CRATE = map(Box.class).to(Crate.class).set(Crate::getPrice).using(Pricer::price);

  ForwardMapper<Box, Label> LABEL = map(Box.class).to(Label.class);

  /** The providers the processor generates for these chains, which an application registers. */
  String[] PROVIDERS = {
    "io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers_CRATEProvider",
    "io.github.eschizoid.telescope.quarkus.tests.chains.ChainMappers_LABELProvider",
  };
}

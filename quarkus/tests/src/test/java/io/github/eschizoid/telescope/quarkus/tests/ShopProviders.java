package io.github.eschizoid.telescope.quarkus.tests;

import io.github.eschizoid.telescope.consumer.OrderMappers;
import java.util.stream.Stream;

/**
 * The providers telescope-codegen writes for the shop's mapper and updater fields, one for each
 * field, named after its class and the field. A test archive registers them in place of the service
 * file the processor writes for the whole test source set.
 */
final class ShopProviders {

  static final String[] ALL = Stream.of("NEW_LINE", "PLACE", "LINE", "CHANGES", "DTO")
    .map(field -> OrderMappers.class.getName() + "_" + field + "Provider")
    .toArray(String[]::new);

  private ShopProviders() {}
}

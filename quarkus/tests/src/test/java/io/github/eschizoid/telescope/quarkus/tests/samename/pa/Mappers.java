package io.github.eschizoid.telescope.quarkus.tests.samename.pa;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * A class whose simple name another package's class shares, so its field's bean is named in full.
 */
public final class Mappers {

  private Mappers() {}

  public static final Mapper<Item, ItemDto> DTO = map(Item.class).to(ItemDto.class);
}

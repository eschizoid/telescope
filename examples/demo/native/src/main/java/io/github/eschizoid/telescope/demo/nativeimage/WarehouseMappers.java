package io.github.eschizoid.telescope.demo.nativeimage;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.ForwardMapper;

/**
 * The warehouse's chains, which the processor finds with no annotation and generates a mapper for.
 */
public interface WarehouseMappers {
  ForwardMapper<Shelf, ShelfTag> TAG = map(Shelf.class).to(ShelfTag.class).set(ShelfTag::label).from(Shelf::getBin);
}

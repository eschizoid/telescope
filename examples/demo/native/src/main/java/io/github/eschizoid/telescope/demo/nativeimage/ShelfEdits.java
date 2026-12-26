package io.github.eschizoid.telescope.demo.nativeimage;

import static io.github.eschizoid.telescope.Telescope.apply;
import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;

/**
 * A mapper and an updater whose word calls a service, in a class only the processor's metadata
 * names: binding them and every operation they run go through their generated code, which reads no
 * method reference.
 */
public interface ShelfEdits {
  Mapper<Restock, Shelf> STOCK = map(Restock.class).to(Shelf.class).set(Shelf::getBin).fromService(Bins::binFor);

  Updater<Restock, Shelf> RESTOCK = apply(Restock.class).to(Shelf.class).set(Shelf::getBin).fromService(Bins::binFor);
}

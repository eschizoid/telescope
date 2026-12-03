package io.github.eschizoid.telescope.demo.nativeimage;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.service;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/**
 * An edit mapper whose row calls a service, in a class neither registration file names: binding it
 * and every operation it runs go through its generated bridge, which reads no method reference.
 */
public final class ShelfEdits {

  private ShelfEdits() {}

  @Bridge
  public static final EditMapper<Restock, Shelf> RESTOCK = edits(
    Restock.class,
    Shelf.class,
    compute(Shelf::getBin, service(Bins::binFor))
  );
}

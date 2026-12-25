package io.github.eschizoid.telescope.jpa.fixtures.order;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** The rack's mappers, which the processor finds and generates code for. */
public final class RackMappers {

  private RackMappers() {}

  public static final Updater<Edit, Peg> PEG = apply(Edit.class)
    .to(Peg.class)
    .matching(Peg::getId)
    .protect(Peg::getRack);

  public static final Updater<Edit, Hook> HOOK = apply(Edit.class).to(Hook.class).matching(Hook::getId);

  public static final Updater<Edit, Slab> SLAB = apply(Edit.class).to(Slab.class).matching(Slab::getId);

  public static final Updater<Edit, Rod> ROD = apply(Edit.class).to(Rod.class).matching(Rod::getId);

  public static final Updater<Edit, Bin> BIN = apply(Edit.class)
    .to(Bin.class)
    .matching(Bin::getId)
    .protect(Bin::getRack);

  public static final Updater<RackChanges, Rack> RACK = apply(RackChanges.class)
    .to(Rack.class)
    .each(Rack::getPegs, PEG)
    .each(Rack::getHooks, HOOK)
    .each(Rack::getSlabs, SLAB)
    .each(Rack::getRods, ROD)
    .each(Rack::getBins, BIN)
    .protect(Rack::getNotes);
}

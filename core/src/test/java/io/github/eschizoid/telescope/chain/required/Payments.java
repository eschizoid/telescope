package io.github.eschizoid.telescope.chain.required;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** A chain whose own pair is two sealed interfaces, which gets no generated class. */
final class Payments {

  private Payments() {}

  static final Mapper<Pay, PayView> VIEW = map(Pay.class).to(PayView.class);
}

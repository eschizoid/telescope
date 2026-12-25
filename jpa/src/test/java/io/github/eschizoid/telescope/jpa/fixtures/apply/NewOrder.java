package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A new order, as a request sends it: the customer by identifier, and its lines. */
public record NewOrder(String number, String address, Long customer, List<NewLine> lines) {}

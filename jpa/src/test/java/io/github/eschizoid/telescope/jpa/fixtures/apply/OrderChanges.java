package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** What a change of an order sends: the customer by identifier, the address and the lines. */
public record OrderChanges(Long customer, String address, List<LineEdit> lines) {}

package io.github.eschizoid.telescope.spring.web.it.transactions;

import java.util.List;

/** A PATCH of an order; a field the client leaves out is null. */
public record OrderChanges(Long version, String delivery, List<LineDto> lines) {}

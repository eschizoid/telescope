package io.github.eschizoid.telescope.consumer;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * A PATCH of an order: the version its client read, which the service compares, and a field the
 * client leaves out is null.
 */
public record OrderChanges(@NotNull Long version, Delivery delivery, List<LineChanges> lines) {}

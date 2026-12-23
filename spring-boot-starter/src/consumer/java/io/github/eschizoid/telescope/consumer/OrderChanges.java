package io.github.eschizoid.telescope.consumer;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/** A PATCH of an order: the version its client read, and a field the client leaves out is null. */
public record OrderChanges(@NotNull Long version, Delivery delivery, List<LineRequest> lines) {}

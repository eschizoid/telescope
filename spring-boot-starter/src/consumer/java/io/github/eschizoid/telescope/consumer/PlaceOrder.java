package io.github.eschizoid.telescope.consumer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/** A new order, as a POST sends it: the customer by its identifier, and at least one line. */
public record PlaceOrder(
  @NotBlank String number,
  @NotNull Long customer,
  Delivery delivery,
  @NotEmpty List<LineRequest> lines
) {}

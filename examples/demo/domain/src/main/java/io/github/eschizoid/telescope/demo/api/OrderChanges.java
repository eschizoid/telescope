package io.github.eschizoid.telescope.demo.api;

import io.github.eschizoid.telescope.demo.order.Delivery;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * The body of a PATCH: the version of the order the client read, which the service compares, and
 * the fields it changes. Every other field is optional: a field the client leaves out is null, and
 * the order keeps what it had. A line sent with its id changes that line, one sent without is
 * added, and a line not sent stays; the tags sent replace the order's.
 */
public record OrderChanges(
  @NotNull Long version,
  String discountCode,
  Delivery delivery,
  Boolean giftWrap,
  List<String> tags,
  List<LineChanges> lines
) {}

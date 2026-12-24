package io.github.eschizoid.telescope.consumer;

import java.math.BigDecimal;
import java.util.List;

/**
 * What a client sees of an order: the response type every handler of the entity guide's resource
 * names, carrying the version a PATCH sends back.
 */
public record OrderDto(
  String number,
  Long version,
  String customerName,
  Delivery delivery,
  List<LineDto> lines,
  BigDecimal total
) {}

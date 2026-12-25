package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;
import java.time.LocalDate;

/** What the warehouse records when an order leaves. */
record Shipment(
  Order order,
  LocalDate shippedOn,
  String carrier,
  String tracking,
  int parcels,
  BigDecimal postage,
  String note
) {}

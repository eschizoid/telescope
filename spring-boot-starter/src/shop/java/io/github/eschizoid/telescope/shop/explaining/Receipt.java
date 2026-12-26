package io.github.eschizoid.telescope.shop.explaining;

import java.time.LocalDate;
import java.util.List;

/** What the customer gets. */
public record Receipt(
  String number,
  String customerName,
  LocalDate day,
  String shop,
  String label,
  List<LineView> lines
) {}

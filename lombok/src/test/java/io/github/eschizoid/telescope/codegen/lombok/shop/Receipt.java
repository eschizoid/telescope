package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.math.BigDecimal;
import java.util.List;

/** What the customer takes home. */
record Receipt(
  String number,
  String customerName,
  StatusView status,
  String note,
  BigDecimal tax,
  String shop,
  String placedAt,
  List<LineView> items,
  PaymentShown payment
) {}

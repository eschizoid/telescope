package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;
import java.util.List;

/** What the customer sees of an order. */
record Receipt(
  String number,
  String customerName,
  AddressView shipTo,
  List<ItemView> items,
  PaymentView payment, // CardView or PayPalView
  BigDecimal total
) {}

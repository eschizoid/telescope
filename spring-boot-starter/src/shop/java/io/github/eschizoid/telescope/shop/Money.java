package io.github.eschizoid.telescope.shop;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

/** How the shop writes an amount of money. */
final class Money {

  private Money() {}

  static String show(final BigDecimal amount) {
    return NumberFormat.getCurrencyInstance(Locale.UK).format(amount);
  }
}

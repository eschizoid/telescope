package io.github.eschizoid.telescope.shop;

/** What a receipt shows of a payment. */
sealed interface PaymentView permits CardView, PayPalView {}

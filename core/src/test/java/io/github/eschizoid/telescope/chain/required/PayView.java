package io.github.eschizoid.telescope.chain.required;

/** A payment as a client sees it, sealed, with its cases beside it. */
sealed interface PayView permits CardView, CashView {}

/** A card payment as a client sees it. */
record CardView(String number) implements PayView {}

/** A cash payment as a client sees it. */
record CashView(String currency) implements PayView {}

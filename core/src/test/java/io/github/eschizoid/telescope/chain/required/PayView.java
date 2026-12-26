package io.github.eschizoid.telescope.chain.required;

/** A payment as a client sees it, sealed. */
public sealed interface PayView permits CardView, CashView {}

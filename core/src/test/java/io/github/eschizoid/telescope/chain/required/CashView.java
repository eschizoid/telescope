package io.github.eschizoid.telescope.chain.required;

/** A cash payment as a client sees it. */
public record CashView(String currency) implements PayView {}

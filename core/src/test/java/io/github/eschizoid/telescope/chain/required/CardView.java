package io.github.eschizoid.telescope.chain.required;

/** A card payment as a client sees it. */
public record CardView(String number) implements PayView {}

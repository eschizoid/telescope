package io.github.eschizoid.telescope.chain.required;

/** A cash payment. */
public record Cash(String currency) implements Pay {}

package io.github.eschizoid.telescope.chain.required;

/** A card payment. */
public record Card(String number) implements Pay {}

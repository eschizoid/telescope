package io.github.eschizoid.telescope.chain.required;

/** How a coin was paid for, sealed, with its cases beside it. */
sealed interface Pay permits Card, Cash {}

/** A card payment. */
record Card(String number) implements Pay {}

/** A cash payment. */
record Cash(String currency) implements Pay {}

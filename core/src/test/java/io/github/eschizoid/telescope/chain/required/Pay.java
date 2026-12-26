package io.github.eschizoid.telescope.chain.required;

/** How a coin was paid for, sealed. */
public sealed interface Pay permits Card, Cash {}

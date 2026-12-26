package io.github.eschizoid.telescope.mapping;

/**
 * What a {@code map(A.class).to(B.class)} chain hands the engine: a {@link Mapping}, a word that
 * fills one target property, or a {@link Cases}, which case of a sealed target a case of a sealed
 * source converts to. Sealed to the two kinds so the engine can partition them without runtime
 * cost. Users never name this type.
 */
public sealed interface MapStep permits Mapping, Cases {}

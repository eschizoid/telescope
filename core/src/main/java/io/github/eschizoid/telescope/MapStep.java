package io.github.eschizoid.telescope;

/**
 * What a {@code map(A.class).to(B.class)} chain hands the engine: a {@link Mapping}, a word that
 * fills one target property; a {@link Cases}, which case of a sealed target a case of a sealed
 * source converts to; or a {@link LeftAlone}, a source property its {@code ignoring} names. Sealed
 * to these kinds so the engine can partition them without runtime cost. Users never name this type.
 */
sealed interface MapStep permits Mapping, Cases, LeftAlone {}

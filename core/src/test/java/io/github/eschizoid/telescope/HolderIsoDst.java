package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.annotations.Focus;

/**
 * Top-level {@code @Focus} fixture paired with {@link HolderIsoSrc} for {@link
 * DeepMapHolderIsoReadTest}. Same-named scalar components, so a mapper between the two needs no
 * words and both sides' {@link io.github.eschizoid.telescope.internal.MetadataHolderProbe
 * MetadataHolderProbe} hits.
 */
@Focus
public record HolderIsoDst(String name, int age) {}

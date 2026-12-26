/**
 * The words a {@code map(A.class).to(B.class)} chain hands the engine, and the rows of {@link
 * io.github.eschizoid.telescope.Telescope#fromMap} for untyped sources.
 *
 * <ul>
 *   <li>{@link io.github.eschizoid.telescope.mapping.Mapping} — a word filling one target property:
 *       a constant, a supplied value, or a value computed from the source. It declares the
 *       functional interfaces the chain's words take, such as {@link
 *       io.github.eschizoid.telescope.mapping.Mapping.WithService} and {@link
 *       io.github.eschizoid.telescope.mapping.Mapping.FromService}.
 *   <li>{@link io.github.eschizoid.telescope.mapping.Cases} — which case of a sealed target a case
 *       of a sealed source converts to.
 *   <li>{@link io.github.eschizoid.telescope.mapping.MapExtractStep} — {@code extract(key,
 *       accessor, converter)} and {@code required(...)} rows converting a {@code Map<String,
 *       Object>} into a typed target.
 * </ul>
 *
 * <p>The engine ({@code DeepMap}) composes them via the internal optic lattice while reading only
 * the public components of each, so no internal type appears on any public signature.
 */
package io.github.eschizoid.telescope.mapping;

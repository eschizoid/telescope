/**
 * Bidirectional graph mapping — the {@code TwoWayMapper<A, B>} type and what it is built and
 * dispatched through.
 *
 * <ul>
 *   <li>{@link io.github.eschizoid.telescope.conversion.TwoWayMapper} — bidirectional record/bean
 *       mapper produced by the deep recursive factory {@link
 *       io.github.eschizoid.telescope.Telescope#mapper(Class, Class,
 *       io.github.eschizoid.telescope.mapping.MapStep...) Telescope.mapper}. Exposes {@code
 *       forward} / {@code backward}, sparse {@code patch}, {@code asTelescope} for composition into
 *       longer chains, and {@code liftList} / {@code liftSet} / {@code liftOptional} / {@code
 *       liftMapValues} to promote an element-level mapper to a container-shaped one.
 * </ul>
 *
 * <p>Cross-package callers construct mappers via {@link
 * io.github.eschizoid.telescope.conversion.TwoWayMapper#create TwoWayMapper.create(forward,
 * backward, ...)} — the public factory that takes {@code Function} pairs and never exposes the
 * internal {@code Iso} type, as a path's {@link
 * io.github.eschizoid.telescope.Telescope#as(java.util.function.Function,
 * java.util.function.Function) as(there, back)} step takes two functions.
 */
package io.github.eschizoid.telescope.conversion;

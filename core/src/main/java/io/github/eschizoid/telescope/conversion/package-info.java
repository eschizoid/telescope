/**
 * What a mapper is, and what it is built and dispatched through.
 *
 * <ul>
 *   <li>{@link io.github.eschizoid.telescope.conversion.Mapper} — makes a {@code B} from an {@code
 *       A}, built by {@link io.github.eschizoid.telescope.Telescope#map(Class)
 *       Telescope.map(A.class).to(B.class)} or {@code mapStrict}.
 *   <li>{@link io.github.eschizoid.telescope.conversion.Updater} — changes an object already held
 *       from what a change sends, built by {@link
 *       io.github.eschizoid.telescope.Telescope#apply(Class)
 *       Telescope.apply(Sent.class).to(Held.class)}.
 *   <li>{@link io.github.eschizoid.telescope.conversion.Checked}, {@link
 *       io.github.eschizoid.telescope.conversion.Problem} and {@link
 *       io.github.eschizoid.telescope.conversion.Traced} — what {@code check} and {@code trace}
 *       answer.
 *   <li>The codegen-support seams the generated code calls: {@code MapperCode}, {@code
 *       MapperProvider}, {@code MapperRegistry}, {@code ContainerCopy} and its {@code Policy} SPI,
 *       {@code ProxyResolver}, {@code FromMapProvider}.
 * </ul>
 */
package io.github.eschizoid.telescope.conversion;

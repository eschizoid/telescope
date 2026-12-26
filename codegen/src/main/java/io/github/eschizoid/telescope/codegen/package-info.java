/**
 * Annotation processors that emit per-record / per-bean {@code <Type>Path<R>} navigators at compile
 * time, eliminating the per-field reflection cost of {@link
 * io.github.eschizoid.telescope.Telescope}'s {@code .field(...)} on hot paths.
 *
 * <ul>
 *   <li>{@link io.github.eschizoid.telescope.codegen.AbstractTelescopeProcessor} — shared skeleton:
 *       round handling, source-file emission, diagnostics, and the templated layout used by every
 *       emitted {@code <X>Path<R>} / {@code <X>Telescope} class.
 *   <li>{@link io.github.eschizoid.telescope.codegen.FocusProcessor} — handles {@link
 *       io.github.eschizoid.telescope.annotations.Focus} on records; emits {@code <Record>Path<R>}
 *       navigators plus a sibling {@code <Record>Telescope} metadata holder.
 *   <li>{@link io.github.eschizoid.telescope.codegen.BeanFocusProcessor} — handles {@link
 *       io.github.eschizoid.telescope.annotations.BeanFocus} on JavaBean-style POJOs; emits the
 *       same {@code <Bean>Path<R>} navigator shape with getter/setter-backed accessors.
 *   <li>{@link io.github.eschizoid.telescope.codegen.BridgeProcessor} — compiles every {@code
 *       static final} field holding a {@code map(A.class).to(B.class)} or {@code mapStrict} chain,
 *       or an {@code apply(Sent.class).to(Held.class)} updater, into a class beside the field's
 *       own, named after the field, with the provider that registers it.
 * </ul>
 *
 * <p>Processors are registered via {@code META-INF/services/javax.annotation.processing.Processor}
 * and discovered by {@code javac} on the annotation-processor path; no module declaration is
 * required.
 */
package io.github.eschizoid.telescope.codegen;

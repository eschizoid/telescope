/**
 * Compile-time markers consumed by the telescope annotation processors. Exported as part of the
 * library's public API. The entry points ({@code @Focus}, {@code @BeanFocus}, {@code @FromMap}) go
 * on a declaration. A {@code map(A.class).to(B.class)} chain held by a {@code static final} field
 * needs no annotation: the processor compiles every such field it finds.
 *
 * <ul>
 *   <li>{@link io.github.eschizoid.telescope.annotations.Focus} — applied to a record. The {@code
 *       :codegen} processor emits a sibling {@code <Record>Telescope<R>} navigator plus a {@code
 *       <Record>FieldOptics} metadata holder, eliminating the per-field reflection cost of {@code
 *       .field(...)}.
 *   <li>{@link io.github.eschizoid.telescope.annotations.BeanFocus} — the POJO counterpart of
 *       {@code @Focus}. Drives generation of {@code <Bean>Telescope<R>} navigators for
 *       getter/setter beans (including Lombok {@code @Data} / {@code @Value} / {@code @Builder}
 *       classes via the {@code :lombok} processor).
 *   <li>{@link io.github.eschizoid.telescope.annotations.FromMap} — applied to a record, to
 *       generate the reflection-free binder {@code Telescope.fromMap} uses for it.
 * </ul>
 *
 * <p>The annotations themselves carry no runtime behavior — they are read by the {@code
 * AbstractProcessor}s shipped in the {@code telescope-codegen} and {@code telescope-lombok}
 * modules.
 */
package io.github.eschizoid.telescope.annotations;

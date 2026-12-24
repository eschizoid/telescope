/**
 * The DSL surface of telescope — an optics-based library for navigating, updating, mapping, and
 * lifting through effects over Java records and POJOs. One {@link
 * io.github.eschizoid.telescope.Telescope Telescope&lt;S, A&gt;} type carries the navigation path
 * and every terminal operation (read / write / single-shot effects / multi-edit / deep mapping);
 * complements {@link io.github.eschizoid.telescope.conversion.TwoWayMapper TwoWayMapper&lt;A,
 * B&gt;} (in the {@link io.github.eschizoid.telescope.conversion} sub-package) for the cases that
 * benefit from sparse-overlay patching or explicit container lifting.
 *
 * <h2>Entry points</h2>
 *
 * <ul>
 *   <li>{@link io.github.eschizoid.telescope.Telescope} — the DSL. Build a path by chaining {@code
 *       .field(...)} / {@code .each(...)} / {@code .as(...)} / {@code .filter(...)} / {@code
 *       .list(...)} / {@code .setField(...)} / {@code .mapField(...)} / {@code .optional(...)} /
 *       {@code .withIndex()}, then read it ({@code read}, {@code find}, {@code toList}, {@code
 *       toListIndexed}, {@code count}, {@code exists}) or write it ({@code set}, {@code update},
 *       {@code updateIndexed}, {@code updateAsync}, {@code updateOptional}, {@code updateEither},
 *       {@code updateValidated}). Multi-edit shapes: {@code Telescope.all(over(...))} declarative;
 *       {@code .with(fn)} / {@code .apply(S)} inline. Mapping shapes: {@code Telescope.map(A)
 *       .to(B)} chain returning {@code ForwardMapper}; {@code Telescope.mapper(...)} returning
 *       {@code TwoWayMapper}, bidirectional, a {@code Telescope} through {@code asTelescope()};
 *       {@code Telescope.mapperForward(...)} returning {@code ForwardMapper} (lenient by default);
 *       {@code Telescope.merge(...)} N-source assembly; {@code Telescope.fromMap(...)}
 *       untyped-source factory. Single type, no category-theory jargon.
 *   <li>{@link io.github.eschizoid.telescope.effects.Either} — sealed sum type ({@code Left} /
 *       {@code Right}) shipped in-house so the effectful-update API has no Vavr or Arrow
 *       dependency. Used by {@link io.github.eschizoid.telescope.Telescope#updateEither}.
 *       Short-circuits on the first {@code Left}.
 *   <li>{@link io.github.eschizoid.telescope.effects.Validated} — sealed sum type ({@code Valid} /
 *       {@code Invalid}) that accumulates errors across every focused element. Used by {@link
 *       io.github.eschizoid.telescope.Telescope#updateValidated}. The counterpoint to {@code
 *       Either}: it gathers all errors rather than stopping at the first.
 *   <li>{@link io.github.eschizoid.telescope.Indexed} — a {@code (index, value)} pair, the 0-based
 *       flat position of a focused element. Produced by {@link
 *       io.github.eschizoid.telescope.Telescope#toListIndexed} and consumed by {@link
 *       io.github.eschizoid.telescope.Telescope#updateIndexed}.
 * </ul>
 *
 * <h2>Public sub-packages</h2>
 *
 * <ul>
 *   <li>{@link io.github.eschizoid.telescope.conversion} — {@code TwoWayMapper}, {@code
 *       ForwardMapper}, {@code EditMapper} (graph mapping) and the bridge SPI.
 *   <li>{@link io.github.eschizoid.telescope.mapping} — the row-builder DSL ({@code Mapping},
 *       {@code MapStep}, {@code MapExtractStep}, {@code MergeStep}, {@code WriteHint}, {@code
 *       NullHint}, {@code Via}, {@code Drop}, and friends) consumed by {@link
 *       io.github.eschizoid.telescope.Telescope#mapper(Class, Class,
 *       io.github.eschizoid.telescope.mapping.MapStep...)}, {@link
 *       io.github.eschizoid.telescope.Telescope#merge}, and {@link
 *       io.github.eschizoid.telescope.Telescope#fromMap}.
 *   <li>{@link io.github.eschizoid.telescope.effects} — the {@code Either} / {@code Validated}
 *       sealed effect types described above.
 *   <li>{@link io.github.eschizoid.telescope.annotations} — {@code @Focus} / {@code @BeanFocus} /
 *       {@code @Bridge} compile-time markers for the codegen processors.
 * </ul>
 *
 * <h2>What's not here</h2>
 *
 * <p>The optic lattice ({@code Lens}, {@code Prism}, {@code Iso}, {@code Traversal}, ...) lives in
 * {@code io.github.eschizoid.telescope.internal.optics} and is deliberately not exported. {@code
 * Telescope}'s navigation methods build the right optic internally and compose it via the lattice's
 * {@code .then(...)} rules. Users never type these names.
 *
 * <p>The HKT-emulation machinery ({@code Kind}, {@code Applicative}, the four witness/applicative
 * pairs) is internal for the same reason — the four {@code update*} methods on {@code Telescope}
 * box and unbox at the boundary so user code only sees JDK types and the library's own {@code
 * Either} / {@code Validated}.
 *
 * <h2>Records and beans, uniformly</h2>
 *
 * <p>{@code .field(...)} navigation rebuilds via a record's canonical constructor or a bean's
 * auto-detected write strategy. The deep recursive mapping factory {@link
 * io.github.eschizoid.telescope.Telescope#mapper(Class, Class,
 * io.github.eschizoid.telescope.mapping.MapStep...)} handles record↔record, POJO↔POJO, and any
 * cross-paradigm mix at any depth — the per-side {@code Reflective} is picked independently from
 * each class. The annotation {@link io.github.eschizoid.telescope.annotations.Bridge} is the
 * reflection-free, compile-checked counterpart (annotate a record or class, or a third carrier
 * class with {@code source = X, target = Y}, to have the bridge generated and validated at compile
 * time). A path step, {@link
 * io.github.eschizoid.telescope.Telescope#as(java.util.function.Function,
 * java.util.function.Function) as(there, back)}, covers the simpler case of two hand-written
 * functions that convert a value and convert it back.
 *
 * <h2>Codegen</h2>
 *
 * <p>The {@link io.github.eschizoid.telescope.annotations.Focus} annotation drives an annotation
 * processor that emits per-record {@code <Record>Path<R>} navigators at compile time, eliminating
 * the per-field reflection cost of {@code .field(...)} on hot paths. The generated values plug into
 * the same composition as the reflective path, so a {@code Telescope} built either way behaves
 * identically.
 */
package io.github.eschizoid.telescope;

package io.github.eschizoid.telescope.introspection;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;

/**
 * One entry in an optic's introspection trail — the world-agnostic description of a single thing a
 * {@code Telescope}, {@code Mapper}, or {@code ForwardMapper} does, surfaced by {@code explain()}
 * (structure only) and {@code trace(input)} (structure plus the value that flowed through it).
 *
 * <p>The family splits at the top into the two shapes an optic can take, so the navigation/mapping
 * distinction is a type invariant rather than a comment:
 *
 * <ul>
 *   <li>{@link Hop} — a step of a path built by {@code of(…).field(…).each(…)…}: {@link Focus},
 *       {@link Traverse}, {@link Filter}, {@link Narrow}, {@link Bridge}.
 *   <li>{@link Row} — a field correspondence of a conversion built by {@code map} / {@code mapper}
 *       / {@code mapperForward} / {@code fromMap}: {@link Mapped}, {@link Transformed}, {@link
 *       Extracted}, {@link Skipped}, {@link UnusedSource}, {@link Dispatched}, {@link
 *       CollectionWrite}, which says how a collection's elements are tied to their owner, and
 *       {@link Declared}, which says which path runs a mapper a {@code @Bridge} field declares.
 * </ul>
 *
 * <p>Every variant is a public record so a caller can assert on it directly ({@code
 * assertThat(report.mapped()).contains(new Mapped("firstName", "givenName"))}); the nodes are
 * derived from the same decisions the optic uses to build itself, so the trail cannot drift from
 * what the optic actually does.
 */
public sealed interface OpticNode {
  /** Why a field was left out of a clean mapping. See {@link Skipped} for which side each names. */
  enum Reason {
    /**
     * An explicit {@code Mapping.drop(src)} row removed a source field from the mapping, or, on a
     * JSON binder, Jackson's {@code @JsonIgnore} leaves a property unbound.
     */
    DROPPED,
    /**
     * A target field that nothing fills: on the lenient paths one with no same-name source and no
     * row, and on {@code fromMap} a bean property no row names, the bean's writer cannot set, and
     * no {@code @FromMap(required = ...)} requires.
     */
    MISSING_SOURCE,
    /**
     * A target property of an edit mapper that a {@code Mapping.keep(tgt)} row says no edit writes.
     */
    KEPT,
    /**
     * A target property of an edit mapper whose persistence mapping generates its value, an
     * identifier with a generator or a version, which no edit writes into a held target.
     */
    GENERATED,
    /**
     * A target property of an edit mapper that is the version its persistence provider increments,
     * and that the source sends under its name: compared with the version a held target holds
     * before anything is written, and never written itself.
     */
    VERSION_CHECKED,
    /**
     * A target property of an edit mapper that points back at the owner of the collection the
     * target is an element of, which the collection's write sets.
     */
    BACK_REFERENCE,
  }

  /** What a {@code fromMap} slot does when its key carries no value. See {@link Extracted}. */
  enum WhenAbsent {
    /**
     * The field takes the default for its declared type: any slot not described under {@link
     * #REFUSES}.
     */
    DEFAULTS,
    /**
     * The conversion is refused, naming the key: a {@code required(...)} row, or a field the
     * target's {@code @FromMap(required = ...)} lists whose slot reads the field's own key.
     */
    REFUSES,
  }

  /**
   * The path a mapper a {@code @Bridge} field declares runs on, see {@link Declared}, and the path
   * the mapper of a mapped REST body runs on, see {@link EndpointMapper}.
   */
  enum Runs {
    /** The bridge the processor generated from the field's rows. */
    GENERATED,
    /** The runtime mapper, built from the same rows. */
    RUNTIME,
  }

  /** A navigation step of a path. */
  sealed interface Hop extends OpticNode {}

  /** A field correspondence of a conversion. */
  sealed interface Row extends OpticNode {}

  // ---- Navigation hops -----------------------------------------------------------------------

  /**
   * A single-focus step onto a named field — {@code .field(User::email)} → {@code Focus("email")}.
   */
  record Focus(String path) implements Hop {}

  /**
   * A many-focus step over a container — {@code .each(Team::users)} → {@code Traverse("users",
   * "collection")}. {@code container} is a family label ({@code "collection"} / {@code "map
   * values"} / {@code "optional"}), not the element type. In a {@code trace}, this is where the
   * walk fans out into per-element subtrees.
   */
  record Traverse(String path, String container) implements Hop {}

  /**
   * A predicate restriction — {@code .filter(pred)} → {@code Filter("predicate")}. The description
   * is a fixed placeholder: a lambda predicate cannot be recovered, so trace annotates the step
   * without applying it.
   */
  record Filter(String description) implements Hop {}

  /** A sealed-type narrowing — {@code .as(Dog.class)} → {@code Narrow("Dog")}. */
  record Narrow(String targetType) implements Hop {}

  /** A cross-paradigm bridge hop — {@code .asUserDto()} → {@code Bridge("UserDto")}. */
  record Bridge(String targetType) implements Hop {}

  // ---- Mapping rows --------------------------------------------------------------------------

  /**
   * A same-typed correspondence: a source field lands on a target field unchanged. {@code from ==
   * to} is a same-name auto pair; distinct names are an explicit rename row. For nested pairs both
   * carry the dotted path (e.g. {@code new Mapped("address.city", "address.city")}).
   */
  record Mapped(String from, String to) implements Row {}

  /**
   * A type-changing correspondence: a typed-transform row or a cross-type pairing decision
   * (primitive↔wrapper, Optional bridge, container lift). {@code from} / {@code to} are the source
   * and target field names (equal for a same-name transform, distinct for a renamed one); {@code
   * fromType} / {@code toType} are their type names.
   */
  record Transformed(String from, String to, String fromType, String toType) implements Row {}

  /**
   * A {@code fromMap} slot: the value under map key {@code key} is converted into {@code field},
   * whose declared type is {@code fieldType}. The key is the one a row names, or the field's own
   * name where no row names the field. The conversion happens only where the key carries a value,
   * and {@code whenAbsent} says what happens where it does not, which is the difference between a
   * binder that returns a target and one that refuses the source.
   */
  record Extracted(String key, String field, String fieldType, WhenAbsent whenAbsent) implements Row {}

  /**
   * A field the mapping leaves out of a clean correspondence, with the reason. The side {@code
   * field} names depends on the reason: {@link Reason#DROPPED} names the explicitly-dropped
   * <em>source</em> field ({@code Mapping.drop(src)}), while {@link Reason#MISSING_SOURCE} names
   * the unpopulated <em>target</em> field. A source field with no consumer (the lenient residue) is
   * an {@link UnusedSource} instead.
   */
  record Skipped(String field, Reason reason) implements Row {}

  /** A source field with no target consumer — the unmatched-sources residue of a lenient mapper. */
  record UnusedSource(String field) implements Row {}

  /**
   * One case of a sealed source and the case of the sealed target it converts to, where a
   * conversion dispatches on the case. {@code path} is the field the sealed value sits in, dotted
   * for a nested one, and empty for the value the conversion is given. A value of {@code
   * sourceCase} converts to {@code targetCase}; a report names each by its simple name.
   */
  record Dispatched(String path, Class<?> sourceCase, Class<?> targetCase) implements Row {}

  /**
   * Which path runs a mapper that a {@code @Bridge} field of {@code declaredBy} declares, and why.
   * {@link Runs#GENERATED} names the generated bridge; {@link Runs#RUNTIME} says why the bridge is
   * not used: the class was compiled by a compiler without the javac tree API, or the bridge on the
   * class path was generated from other rows than the ones the mapper is built from. A mapper whose
   * class the processor never saw carries no such node, since nothing at run time tells it from a
   * mapper no field declares.
   */
  record Declared(String declaredBy, Runs runs, String why) implements Row {}

  /**
   * A row of the mapper that calls {@code service}: {@code line} says what it does, as {@code
   * OrderLine.unitPrice: computed by Catalog.price(LineDto)}, and {@code bound} whether the mapper
   * is bound to a service. {@link #toString()} is the line {@code explain()} prints for it, as in
   * {@code OrderLine.unitPrice: computed by Catalog.price(LineDto), Catalog bound}. It says bound,
   * not injected, since a mapper cannot tell a container's value from a test's.
   */
  record ServiceCall(String line, Class<?> service, boolean bound) implements Row {
    @Override
    public String toString() {
      final var name = service.getSimpleName();
      return line + ", " + (bound ? name + " bound" : "no " + name + " bound");
    }
  }

  /**
   * An edit mapper's {@code property} of {@code owner}, written by name, whose values convert
   * through {@code mapper}, the edit mapper its class declares for their pair, as {@code
   * OrderMappers.LINE}. {@link #toString()} is the line {@code explain()} prints for it, as in
   * {@code Order.lines: elements through OrderMappers.LINE}.
   */
  record ElementsThrough(Class<?> owner, String property, String mapper) implements Row {
    @Override
    public String toString() {
      return owner.getSimpleName() + "." + property + ": elements through " + mapper;
    }
  }

  /**
   * How a mapper writes collection {@code property} of {@code owner}, a collection of {@code
   * element}: through the owner's adder where {@code adder} names it by its signature, and
   * otherwise refilled in the collection {@code into} and {@code patchInto} find there, or written
   * through the setter on an owner the mapper builds. {@code remover} names the owner's remover,
   * which each element a write takes out goes through. {@code backReference} names the element's
   * property that points back at the owner, set where no adder sets it and cleared on an element
   * taken out where there is no remover, and {@code source} says what declared it: {@code ROW} for
   * a {@code backReference} row, {@code MAPPED_BY} for {@code @OneToMany(mappedBy)}. Both are null
   * where nothing declares one. {@code unused} names the methods that could each be the adder or
   * the remover, none named for the property, which the write therefore leaves unused; null where
   * there are none. The generated and the runtime mapper of the same rows report the same nodes.
   *
   * <p>{@link #toString()} is the line {@code explain()} prints for it, as in {@code Order.lines:
   * through Order.addLine(OrderLine)}.
   */
  record CollectionWrite(
    Class<?> owner,
    String property,
    Class<?> element,
    String adder,
    String remover,
    String backReference,
    String source,
    String unused
  ) implements Row {
    @Override
    public String toString() {
      return PairingMessages.collectionWritten(
        owner.getSimpleName(),
        property,
        element.getSimpleName(),
        adder,
        remover,
        backReference,
        source,
        unused
      );
    }
  }
}

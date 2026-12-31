package io.github.eschizoid.telescope.internal;

import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.SetterFit;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.io.Serial;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * MethodHandle-combinator assembly of a structural conversion {@link Iso} where each side is a
 * record (canonical-constructor rebuild) or a JavaBean built the way its path's writer builds it:
 * through its setters, a constructor, or its builder.
 *
 * <p>The array-based assembly in {@code DeepMap.assembleIso} allocates an {@code Object[]} per call
 * and boxes every primitive component (its readers are typed {@code Function<Object, Object>} and
 * its builder spreads an {@code Object[]}). This assembler instead composes the whole conversion
 * into a single {@code (S) -> T} handle. Both directions have two independent halves:
 *
 * <ul>
 *   <li><b>Read side (source).</b> A raw, primitive-typed accessor handle per property in {@code
 *       names(...)} order — {@code Records.RecordInfo.accessorHandles} for a record, {@code
 *       Beans.beanAccessorHandles} for a bean. Same-name/same-type ("identity") slots read
 *       primitive-to-primitive with no box; only slots carrying a real per-field {@link Iso}
 *       (rename with conversion, nested pair, container lift, constant, compute, when-gate) route
 *       through that Iso.
 *   <li><b>Construct side (target).</b> A record target, and a bean built through a constructor,
 *       pipe the per-slot filters straight into the raw constructor handle via {@link
 *       MethodHandles#filterArguments} + {@link MethodHandles#permuteArguments}. A bean built
 *       through its setters folds the raw no-arg constructor handle with one raw setter per slot
 *       via {@link MethodHandles#foldArguments} — the setter runs as a void side effect and the
 *       bean instance carries through; a bean built through its builder folds the builder's members
 *       over the builder instance the same way and finishes with {@code build()}. Identity and
 *       reference slots stay unboxed; a primitive slot that can be handed null is read boxed only
 *       so it can be null-guarded before unboxing (see {@code setterFromSource} and {@code
 *       argumentFromSource}).
 * </ul>
 *
 * <p><b>Lattice.</b> The result is a {@code Leaf} — an {@link Iso} whose forward/backward
 * <em>are</em> the composed handles (wrapped as null-guarded {@code Function}s, exactly as {@link
 * Iso#of(Function, Function)} would), and which additionally exposes those raw {@code
 * (Object)->Object} handles so a parent container lift can loop over them directly (see {@link
 * #liftCollection}/{@link #liftMap}). Composition above this leaf (nested pairs, {@code
 * liftList}/{@code liftMapValues}, {@code .then(...)}) is unchanged and still routes through the
 * optic lattice. This sharpens the leaf; it does not bypass the lattice.
 */
public final class MhIso {

  /**
   * The conversion of a property a bean built through its setters leaves unwritten while it is
   * built: its fold calls no setter for it, and the array leaf hands {@link Beans#UNWRITTEN}.
   */
  public static final Iso<Object, Object> UNWRITTEN = Iso.of(__ -> Beans.UNWRITTEN, __ -> Beans.UNWRITTEN);

  /**
   * Constructor-parameter ceiling for {@code filterArguments}/{@code permuteArguments} composition
   * of a record target. Bean targets fold one setter per slot and have no comparable arity limit,
   * but the source read side of a bean is still bounded by the number of properties, well under
   * this ceiling in practice.
   */
  private static final int MAX_ARITY = 250;

  private MhIso() {}

  /**
   * Whether the {@code source} &harr; {@code target} conversion can be composed with each bean side
   * built through its setters: each side must be a record within the arity ceiling, or a bean with
   * a no-arg constructor plus a public {@code setX} setter for every property. This is the shape
   * the seven-argument {@link #pair} composes; {@code DeepMap} instead asks {@link #composesBuild}
   * per direction, with the writer that direction's path would pick.
   */
  public static boolean supports(final Class<?> source, final Class<?> target) {
    return composesBuild(source, target, settersOrNull(target)) && composesBuild(target, source, settersOrNull(source));
  }

  /**
   * Whether this assembler can compose the one direction that reads {@code from} and builds {@code
   * to} with {@code writer}, the writer that direction's path picks for {@code to} ({@code null}
   * for a record). {@code from} must be a record within the arity ceiling or any bean, since a bean
   * is read through its getters. {@code to} must be a record within the ceiling, or a bean whose
   * writer the assembler reproduces exactly:
   *
   * <ul>
   *   <li>setters, when the bean has a no-arg constructor and a public setter for every property —
   *       requiring every property rather than only the mapped ones keeps this a per-class
   *       question, and a getter-only property is a shape the array leaf owns;
   *   <li>a constructor, when every argument it reads by name is a property;
   *   <li>a builder, always: its members are called for the properties it has one for, in property
   *       order, and {@code build()}'s result is checked as the writer checks it.
   * </ul>
   *
   * <p>No writer routes the direction to the array leaf. The composed build makes the same calls in
   * the same order as the writer, so the two produce the same value. {@code DeepMap} consults this
   * once per direction, at build time — a shape decision, not a runtime fallback.
   */
  public static boolean composesBuild(final Class<?> from, final Class<?> to, final Beans.BeanWriter<?> writer) {
    // Test seam for the differential parity oracle: with the system property below set,
    // MhIsoDifferentialParityTest routes the identical conversion through the legacy array leaf and
    // asserts byte-identical output against this leaf. Unset in production; read once at build time
    // (never per conversion), so no steady-state cost.
    if (Boolean.getBoolean(DISABLE_PROPERTY)) return false;
    if (from.isRecord() && from.getRecordComponents().length > MAX_ARITY) return false;
    if (to.isRecord()) return to.getRecordComponents().length <= MAX_ARITY;
    return switch (writer) {
      // The setter fold calls one setter per property; an adder takes each element in turn, which
      // the array leaf's writer does.
      case Beans.SettersWriter<?> setters -> setters.adders.isEmpty() &&
      Beans.isSetterConstructible(to, Beans.propertyNames(to));
      case Beans.ConstructorWriter<?> constructor -> argumentsAreProperties(to, constructor);
      case Beans.BuilderWriter<?> ignored -> true;
      case null -> false;
    };
  }

  /**
   * System property (test-only) that forces every pair to the legacy array leaf. See {@link
   * #composesBuild}.
   */
  public static final String DISABLE_PROPERTY = "io.github.eschizoid.telescope.mhiso.disabled";

  /**
   * Whether {@code iso} is a composed-handle {@code Leaf} this assembler produced (so it carries
   * raw forward/backward handles). {@code DeepMap} consults this to hand a parent pair the concrete
   * leaf for an acyclic nested slot — enabling full-tree fusion in {@link #pair}'s filters —
   * instead of a proxy that would force an {@code Iso.to} &rarr; {@code Function.apply} hop per
   * nested object.
   */
  public static boolean isComposedLeaf(final Iso<?, ?> iso) {
    // Test seam: with FUSION_DISABLE_PROPERTY set, DeepMap hands the parent the null-guarding proxy
    // rather than the leaf, so pair's filter routes the nested conversion through Iso.to over that
    // same leaf (the non-fused path). MhFusionParityTest flips this to prove fusion is
    // byte-identical.
    if (Boolean.getBoolean(FUSION_DISABLE_PROPERTY)) return false;
    return iso instanceof Leaf<?, ?>;
  }

  /**
   * System property (test-only) that forces a nested-pair slot back to the proxy dispatch (no
   * fusion) while keeping the same underlying leaf. See {@link #isComposedLeaf}.
   */
  public static final String FUSION_DISABLE_PROPERTY = "io.github.eschizoid.telescope.mhiso.fusion.disabled";

  /**
   * The setter writer for a bean, or {@code null} for a record or a bean it cannot be built for.
   */
  private static Beans.BeanWriter<?> settersOrNull(final Class<?> cls) {
    if (cls.isRecord()) return null;
    try {
      return Beans.settersWriter(cls);
    } catch (final RuntimeException e) {
      return null;
    }
  }

  /**
   * Whether every name {@code writer} reads an argument by is a property of {@code cls}. The array
   * leaf looks each up among the target's slots and has no slot for any other name.
   */
  private static boolean argumentsAreProperties(final Class<?> cls, final Beans.ConstructorWriter<?> writer) {
    final var props = Beans.propertyNames(cls);
    for (final var name : writer.argumentNames(props)) {
      if (indexOf(props, name) < 0) return false;
    }
    return true;
  }

  private static int indexOf(final String[] names, final String name) {
    for (var i = 0; i < names.length; i++) if (names[i].equals(name)) return i;
    return -1;
  }

  // (Iso, Object) -> Object  ==  iso.to(v) / iso.from(v). Bound per non-identity field.
  private static final MethodHandle ISO_TO;
  private static final MethodHandle ISO_FROM;
  // (Object) -> boolean  ==  value != null. Guards a primitive bean setter against a null value.
  private static final MethodHandle NON_NULL;
  // (Object) -> boolean  ==  value == null.
  private static final MethodHandle IS_NULL;
  // (Class, Class, Throwable) -> Object : throws what a composed leaf's forward lets a failure
  // travel as.
  private static final MethodHandle RETHROWN;
  // (Object, String, String, String) -> Object : the value, or a chain's refusal of a null a
  // primitive would have to take.
  private static final MethodHandle NEEDED;
  // Combinator primitives for the container-element loops (liftCollection / liftMap), all erased to
  // Object receivers so the loop bodies read/write through the raw element handle with no box.
  private static final MethodHandle ITERABLE_ITERATOR; // (Object) -> Iterator      Iterable.iterator
  private static final MethodHandle COLLECTION_ADD; //     (Object, Object) -> boolean Collection.add
  private static final MethodHandle MAP_ENTRYSET; //       (Object) -> Object        Map.entrySet
  private static final MethodHandle MAP_PUT; //            (Object, Object, Object) -> Object Map.put
  private static final MethodHandle ENTRY_KEY; //          (Object) -> Object        Map.Entry.getKey
  private static final MethodHandle ENTRY_VALUE; //        (Object) -> Object      Map.Entry.getValue
  private static final MethodHandle ALLOCATE; // (Function, Object) -> Object
  private static final MethodHandle SUPPLY; // (Supplier) -> Object
  // (Throwable, Object, Class, Class) -> Object : relabels a fused nested-conversion failure.
  private static final MethodHandle THROW_CONVERSION;
  // (Function, RuntimeException) -> Object : throws a failure a located slot names, as it travels.
  private static final MethodHandle THROW_RELOCATED;
  // (BiFunction, RuntimeException, Object, Object) -> Object : throws a failure an element loop
  // names by the element's index, the size of the collection built so far.
  private static final MethodHandle THROW_AT_SIZE;
  // (BiFunction, RuntimeException, Object, Object) -> Object : throws a failure a map loop names by
  // the entry's key.
  private static final MethodHandle THROW_AT_KEY;
  // (Object, Class, Class, String) -> Object : ResultCheck.checked, naming the property a value
  // its setter does not take was meant for.
  private static final MethodHandle CHECKED;

  static {
    try {
      final MethodHandles.Lookup lk = MethodHandles.lookup();
      ISO_TO = lk.findVirtual(Iso.class, "to", MethodType.methodType(Object.class, Object.class));
      ISO_FROM = lk.findVirtual(Iso.class, "from", MethodType.methodType(Object.class, Object.class));
      NON_NULL = lk.findStatic(Objects.class, "nonNull", MethodType.methodType(boolean.class, Object.class));
      IS_NULL = lk.findStatic(Objects.class, "isNull", MethodType.methodType(boolean.class, Object.class));
      RETHROWN = lk.findStatic(
        MhIso.class,
        "rethrown",
        MethodType.methodType(Object.class, Class.class, Class.class, Throwable.class)
      );
      CHECKED = lk.findStatic(
        ResultCheck.class,
        "checked",
        MethodType.methodType(Object.class, Object.class, Class.class, Class.class, String.class)
      );
      ITERABLE_ITERATOR = lk
        .findVirtual(Iterable.class, "iterator", MethodType.methodType(Iterator.class))
        .asType(MethodType.methodType(Iterator.class, Object.class));
      COLLECTION_ADD = lk
        .findVirtual(Collection.class, "add", MethodType.methodType(boolean.class, Object.class))
        .asType(MethodType.methodType(boolean.class, Object.class, Object.class));
      MAP_ENTRYSET = lk
        .findVirtual(Map.class, "entrySet", MethodType.methodType(Set.class))
        .asType(MethodType.methodType(Object.class, Object.class));
      MAP_PUT = lk
        .findVirtual(Map.class, "put", MethodType.methodType(Object.class, Object.class, Object.class))
        .asType(MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
      ENTRY_KEY = lk
        .findVirtual(Map.Entry.class, "getKey", MethodType.methodType(Object.class))
        .asType(MethodType.methodType(Object.class, Object.class));
      ENTRY_VALUE = lk
        .findVirtual(Map.Entry.class, "getValue", MethodType.methodType(Object.class))
        .asType(MethodType.methodType(Object.class, Object.class));
      ALLOCATE = lk.findVirtual(Function.class, "apply", MethodType.methodType(Object.class, Object.class));
      SUPPLY = lk.findVirtual(Supplier.class, "get", MethodType.methodType(Object.class));
      THROW_CONVERSION = lk.findStatic(
        MhIso.class,
        "throwConversion",
        MethodType.methodType(Object.class, Throwable.class, Class.class, Class.class)
      );
      NEEDED = lk.findStatic(
        MhIso.class,
        "needed",
        MethodType.methodType(Object.class, Object.class, String.class, String.class, String.class)
      );
      THROW_RELOCATED = lk.findStatic(
        MhIso.class,
        "throwRelocated",
        MethodType.methodType(Object.class, Function.class, RuntimeException.class)
      );
      final var atType = MethodType.methodType(
        Object.class,
        BiFunction.class,
        RuntimeException.class,
        Object.class,
        Object.class
      );
      THROW_AT_SIZE = lk.findStatic(MhIso.class, "throwAtSize", atType);
      THROW_AT_KEY = lk.findStatic(MhIso.class, "throwAtKey", atType);
    } catch (final ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  /**
   * Build the {@code source} &harr; {@code target} conversion as an {@link Iso} whose
   * forward/backward are single composed handles. Each side is dispatched by shape (record vs bean)
   * on both the read half and the construct half. The slot arrays are the same ones {@code
   * DeepMap.buildSlotMaps} produces: {@code fwdSrcPos[i]} is the source position feeding target
   * slot {@code i} ({@code -1} = no source), and {@code fwdIso[i]} is that slot's per-field Iso
   * ({@code == identity} for a plain same-name/same-type passthrough). Backward is symmetric.
   */
  public static <S, T> Iso<S, T> pair(
    final Class<S> source,
    final Class<T> target,
    final int[] fwdSrcPos,
    final Iso<Object, Object>[] fwdIso,
    final int[] bwdTgtPos,
    final Iso<Object, Object>[] bwdIso,
    final Iso<Object, Object> identity
  ) {
    return pair(
      source,
      target,
      fwdSrcPos,
      fwdIso,
      bwdTgtPos,
      bwdIso,
      identity,
      null,
      true,
      true,
      settersOrNull(target),
      settersOrNull(source)
    );
  }

  /**
   * {@link #pair} with each direction composed only when {@code composeForward} / {@code
   * composeBackward} says so, building its side with the writer given for it; a direction left out
   * runs through {@code other} instead. {@code DeepMap} composes a direction when {@link
   * #composesBuild} accepts the writer that direction's path picks for the side it builds, and
   * hands the other direction to the array leaf, so a pair whose source no composed build
   * reproduces still composes the forward direction, which only reads that source.
   *
   * <p>The result is still a composed leaf: a direction run through {@code other} exposes its raw
   * handle as {@code other}'s own transform, so a parent fuses it the same way.
   *
   * @param targetWriter the writer the forward direction builds {@code target} with, or {@code
   *     null} for a record
   * @param sourceWriter the writer the backward direction builds {@code source} with, or {@code
   *     null} for a record
   */
  public static <S, T> Iso<S, T> pair(
    final Class<S> source,
    final Class<T> target,
    final int[] fwdSrcPos,
    final Iso<Object, Object>[] fwdIso,
    final int[] bwdTgtPos,
    final Iso<Object, Object>[] bwdIso,
    final Iso<Object, Object> identity,
    final Iso<Object, Object> other,
    final boolean composeForward,
    final boolean composeBackward,
    final Beans.BeanWriter<?> targetWriter,
    final Beans.BeanWriter<?> sourceWriter
  ) {
    return pair(
      source,
      target,
      fwdSrcPos,
      fwdIso,
      bwdTgtPos,
      bwdIso,
      identity,
      other,
      composeForward,
      composeBackward,
      targetWriter,
      sourceWriter,
      false
    );
  }

  /**
   * As the overload above, the arguments of a record or a constructor built from {@code
   * declaredOrder} converted in the order the class declares its properties, as a chain's generated
   * mapper converts them, rather than last first, as {@code filterArguments} runs them.
   */
  public static <S, T> Iso<S, T> pair(
    final Class<S> source,
    final Class<T> target,
    final int[] fwdSrcPos,
    final Iso<Object, Object>[] fwdIso,
    final int[] bwdTgtPos,
    final Iso<Object, Object>[] bwdIso,
    final Iso<Object, Object> identity,
    final Iso<Object, Object> other,
    final boolean composeForward,
    final boolean composeBackward,
    final Beans.BeanWriter<?> targetWriter,
    final Beans.BeanWriter<?> sourceWriter,
    final boolean declaredOrder
  ) {
    return pair(
      source,
      target,
      fwdSrcPos,
      fwdIso,
      bwdTgtPos,
      bwdIso,
      identity,
      other,
      composeForward,
      composeBackward,
      targetWriter,
      sourceWriter,
      declaredOrder,
      null
    );
  }

  /**
   * As the overload above, each forward slot {@code needed} names refusing a null its primitive
   * parameter, setter or builder member would have to take, where it would take the default.
   */
  public static <S, T> Iso<S, T> pair(
    final Class<S> source,
    final Class<T> target,
    final int[] fwdSrcPos,
    final Iso<Object, Object>[] fwdIso,
    final int[] bwdTgtPos,
    final Iso<Object, Object>[] bwdIso,
    final Iso<Object, Object> identity,
    final Iso<Object, Object> other,
    final boolean composeForward,
    final boolean composeBackward,
    final Beans.BeanWriter<?> targetWriter,
    final Beans.BeanWriter<?> sourceWriter,
    final boolean declaredOrder,
    final Needed[] needed
  ) {
    // Erase both directions to (Object) -> Object so the Function SAM call site can invokeExact
    // them — the boundary casts (Object -> instance on entry, instance -> Object on exit) are cheap
    // reference casts; the primitive fields inside stay unboxed.
    final var erased = MethodType.methodType(Object.class, Object.class);
    final MethodHandle fwd = composeForward
      ? compose(source, target, fwdSrcPos, fwdIso, ISO_TO, identity, targetWriter, declaredOrder, needed).asType(erased)
      : ISO_TO.bindTo(other).asType(erased);
    final MethodHandle bwd = composeBackward
      ? compose(target, source, bwdTgtPos, bwdIso, ISO_FROM, identity, sourceWriter, declaredOrder, null).asType(erased)
      : ISO_FROM.bindTo(other).asType(erased);

    final Function<S, T> forward = s -> {
      if (s == null) return null;
      try {
        @SuppressWarnings("unchecked")
        final T out = (T) fwd.invokeExact((Object) s);
        return out;
      } catch (final Throwable e) {
        throw rethrow(source, target, e);
      }
    };
    final Function<T, S> backward = t -> {
      if (t == null) return null;
      try {
        @SuppressWarnings("unchecked")
        final S out = (S) bwd.invokeExact((Object) t);
        return out;
      } catch (final Throwable e) {
        throw rethrow(target, source, e);
      }
    };
    // Return a Leaf carrier rather than a bare Iso.of: it behaves identically as an Iso (to/from
    // delegate to the null-guarded Functions above) but also carries the raw (Object)->Object
    // composed handles and the element source/target classes, so a parent's container slot can loop
    // over the handles directly (liftCollection / liftMap) and label a per-element conversion
    // failure
    // with the real classes. The raw handles carry NO null guard (that lives in forward/backward);
    // the container loops add a per-element null guard so a null element maps to null, matching the
    // Java path's iso.to(null) == null.
    return new Leaf<>(source, target, forward, backward, fwd, bwd);
  }

  /**
   * The forward conversion of {@code iso} as a function that calls the composed handle as a
   * constant, so the JIT can compile the whole conversion into a caller that inlines the function,
   * where {@code iso} is a composed leaf; null for every other Iso. It answers what {@code iso.to}
   * answers: null for null, and a failure as {@code to} lets it travel.
   */
  @SuppressWarnings("unchecked")
  public static <S, T> Function<S, T> forward(final Iso<S, T> iso) {
    if (!(iso instanceof Leaf<S, T> leaf)) return null;
    final MethodHandle nullGuarded = MethodHandles.guardWithTest(
      IS_NULL,
      MethodHandles.dropArguments(MethodHandles.constant(Object.class, null), 0, Object.class),
      leaf.rawForward()
    );
    final MethodHandle handler = MethodHandles.dropArguments(
      MethodHandles.insertArguments(RETHROWN, 0, leaf.sourceClass(), leaf.targetClass()),
      1,
      Object.class
    );
    final var function = HandleFunctions.of(MethodHandles.catchException(nullGuarded, Throwable.class, handler));
    return (Function<S, T>) (Function<?, ?>) function;
  }

  /** Throws {@code e} as a composed leaf's forward lets it travel. */
  private static Object rethrown(final Class<?> from, final Class<?> to, final Throwable e) {
    throw rethrow(from, to, e);
  }

  /**
   * The slot of a target property a word fills from the whole source rather than from one property
   * of it: the value {@code function} gives for the source, on the composed handle, where it runs
   * after every slot a property of one name fills.
   */
  public static Iso<Object, Object> word(final Function<Object, Object> function) {
    return new Word(ALLOCATE.bindTo(function), function);
  }

  /**
   * As {@link #word(Function)}, with {@code filter}, {@code (Object) -> Object}, a handle doing
   * what {@code function} does, on the composed handle in its place.
   */
  public static Iso<Object, Object> word(final MethodHandle filter, final Function<Object, Object> function) {
    return new Word(filter.asType(MethodType.methodType(Object.class, Object.class)), function);
  }

  /** As {@link #word(Function)}, for the value {@code supplier} gives, whatever the source. */
  public static Iso<Object, Object> word(final Supplier<?> supplier) {
    return new Word(MethodHandles.dropArguments(SUPPLY.bindTo(supplier), 0, Object.class), source -> supplier.get());
  }

  /** As {@link #word(Function)}, for {@code value}, whatever the source. */
  public static Iso<Object, Object> wordValue(final Object value) {
    return new Word(MethodHandles.dropArguments(MethodHandles.constant(Object.class, value), 0, Object.class), source ->
      value
    );
  }

  /**
   * {@code word}, a word's slot, with a failure it throws handed to {@code relocate} as it travels
   * out: on the composed handle in a catch around the word's filter, which costs nothing until
   * something is thrown, and the slot stays a word's, so it still runs after the slots of one name.
   * Any other slot is wrapped as {@link #located} wraps it.
   */
  public static Iso<Object, Object> locatedWord(
    final Iso<Object, Object> word,
    final Function<RuntimeException, RuntimeException> relocate
  ) {
    if (!(word instanceof Word(final var filter, final var whole))) return located(word, relocate);
    final MethodHandle handler = MethodHandles.dropArguments(
      MethodHandles.insertArguments(THROW_RELOCATED, 0, relocate).asType(
        MethodType.methodType(Object.class, RuntimeException.class)
      ),
      1,
      Object.class
    );
    return new Word(MethodHandles.catchException(filter, RuntimeException.class, handler), source -> {
      try {
        return whole.apply(source);
      } catch (final RuntimeException failure) {
        throw relocate.apply(failure);
      }
    });
  }

  /**
   * A slot a word fills: {@code filter}, {@code (Object) -> Object}, takes the whole source, and
   * {@code to} gives what it gives. Forward only, since a word reads the source and writes nothing
   * back.
   */
  private record Word(MethodHandle filter, Function<Object, Object> whole) implements Iso<Object, Object> {
    @Override
    public Object to(final Object source) {
      return whole.apply(source);
    }

    @Override
    public Object from(final Object value) {
      throw new UnsupportedOperationException("a word fills its property forward only");
    }
  }

  /**
   * What a chain's slot writing a primitive refuses a null with: {@code property}, the primitive
   * property as {@code Item.quantity}, and {@code field}, where the value was read, or null where a
   * level around it names that. A slot with none writes the primitive's default, or skips a setter.
   */
  public record Needed(String property, String field) {}

  /**
   * {@code value}, or the refusal of its null, which a primitive {@code type} would have to take.
   */
  private static Object needed(final Object value, final String property, final String type, final String field) {
    if (value != null) return value;
    final var refused = ValueRefused.needed(property, type);
    throw field == null ? refused : refused.under(field);
  }

  /**
   * {@code boxed}, a slot's filter giving its value as an {@code Object}, refusing a null as {@code
   * needed} says, unboxed into the primitive {@code type}: the test the unboxing would make, made
   * once, where the primitive's default took its place.
   */
  private static MethodHandle refusingNull(
    final MethodHandle boxed,
    final Class<?> type,
    final Needed needed,
    final Class<?> srcCls
  ) {
    final MethodHandle check = MethodHandles.insertArguments(
      NEEDED,
      1,
      needed.property(),
      type.getName(),
      needed.field()
    );
    return MethodHandles.filterReturnValue(boxed, check).asType(MethodType.methodType(type, srcCls));
  }

  /**
   * {@code iso}, a slot's conversion, with a failure it throws forward handed to {@code relocate}
   * as it travels out, which names it by the slot's property; backward runs {@code iso} as it is.
   * Nothing is done until a failure is thrown, and a composed handle keeps the slot on the handle:
   * {@link #pair} catches the failure with a combinator around the slot's filter, so a slot whose
   * conversion is itself a composed leaf still fuses.
   */
  public static Iso<Object, Object> located(
    final Iso<Object, Object> iso,
    final Function<RuntimeException, RuntimeException> relocate
  ) {
    return new Located(iso, relocate);
  }

  /** A slot's conversion whose forward failures {@code relocate} names; see {@link #located}. */
  private record Located(
    Iso<Object, Object> inner,
    Function<RuntimeException, RuntimeException> relocate
  ) implements Iso<Object, Object> {
    @Override
    public Object to(final Object source) {
      try {
        return inner.to(source);
      } catch (final RuntimeException failure) {
        throw relocate.apply(failure);
      }
    }

    @Override
    public Object from(final Object value) {
      return inner.from(value);
    }
  }

  /** The {@code (RuntimeException) -> Object} catch handler of a {@link Located} slot. */
  private static Object throwRelocated(
    final Function<RuntimeException, RuntimeException> relocate,
    final RuntimeException failure
  ) {
    throw relocate.apply(failure);
  }

  /**
   * The catch handler of an element loop: the element being added is at the index the collection
   * built so far has as its size.
   */
  private static Object throwAtSize(
    final BiFunction<RuntimeException, Object, RuntimeException> at,
    final RuntimeException failure,
    final Object built,
    final Object element
  ) {
    throw at.apply(failure, ((Collection<?>) built).size());
  }

  /** The catch handler of a map loop: the value being put is at its entry's key. */
  private static Object throwAtKey(
    final BiFunction<RuntimeException, Object, RuntimeException> at,
    final RuntimeException failure,
    final Object built,
    final Object entry
  ) {
    throw at.apply(failure, ((Map.Entry<?, ?>) entry).getKey());
  }

  /**
   * The Iso returned by {@link #pair}: an ordinary structural-conversion {@link Iso} that also
   * exposes its raw {@code (Object)->Object} forward/backward handles and its element source/target
   * classes. A parent leaf that holds this as a container element's Iso ({@code List<Leaf>}, {@code
   * Set<Leaf>}, {@code Map<K, Leaf>}) can loop over {@link #rawForward()} / {@link #rawBackward()}
   * with a MethodHandle loop instead of dispatching {@code Iso.to} &rarr; {@code Function.apply}
   * per element, and label a per-element failure with {@link #sourceClass()} / {@link
   * #targetClass()}.
   */
  private record Leaf<S, T>(
    Class<S> sourceClass,
    Class<T> targetClass,
    Function<S, T> forward,
    Function<T, S> backward,
    MethodHandle rawFwd,
    MethodHandle rawBwd
  ) implements Iso<S, T> {
    @Override
    public T to(final S source) {
      return forward.apply(source);
    }

    @Override
    public S from(final T value) {
      return backward.apply(value);
    }

    MethodHandle rawForward() {
      return rawFwd;
    }

    MethodHandle rawBackward() {
      return rawBwd;
    }
  }

  /**
   * Compose {@code (srcCls) -> tgtCls}. First build one filter handle {@code (srcCls) -> slotType}
   * per target property (identity slot => raw source accessor; else route through the slot's
   * per-field Iso), then hand those filters to the record-constructor combinator or the bean
   * setter-fold combinator depending on the target's shape.
   */
  private static MethodHandle compose(
    final Class<?> srcCls,
    final Class<?> tgtCls,
    final int[] slotSrcPos,
    final Iso<Object, Object>[] slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity,
    final Beans.BeanWriter<?> writer,
    final boolean declaredOrder,
    final Needed[] needed
  ) {
    final MethodHandle[] srcAccessors = accessorHandlesFor(srcCls);
    if (tgtCls.isRecord()) {
      final MethodHandle tgtCtor = Records.info(tgtCls).ctorHandle();
      final Class<?>[] slotTypes = tgtCtor.type().parameterArray();
      final MethodHandle[] filters = buildFilters(
        srcCls,
        slotTypes,
        srcAccessors,
        slotSrcPos,
        slotIso,
        isoDir,
        identity
      );
      // A chain refuses a null a primitive component would have to take.
      for (var i = 0; needed != null && i < filters.length; i++) {
        final var primitiveRead =
          slotIso[i] == identity && slotSrcPos[i] >= 0 && srcAccessors[slotSrcPos[i]].type().returnType().isPrimitive();
        if (needed[i] == null || !slotTypes[i].isPrimitive() || primitiveRead) continue;
        filters[i] = refusingNull(
          buildFilter(srcCls, Object.class, srcAccessors, slotSrcPos[i], slotIso[i], isoDir, identity),
          slotTypes[i],
          needed[i],
          srcCls
        );
      }
      // A word's slot runs after every slot a property of one name fills, as a word written over
      // the object those build would.
      final int[] declared = new int[filters.length];
      for (var j = 0; j < declared.length; j++) declared[j] = slotIso[j] instanceof Word ? declared.length + j : j;
      final MethodHandle filtered = declaredOrder
        ? inOrder(tgtCtor, filters, declared)
        : MethodHandles.filterArguments(tgtCtor, 0, filters);
      final int[] toSingleInput = new int[slotTypes.length]; // all zeros: every filter reads slot 0
      return MethodHandles.permuteArguments(filtered, MethodType.methodType(tgtCls, srcCls), toSingleInput);
    }
    return switch (writer) {
      case Beans.ConstructorWriter<?> constructor -> beanConstructorBuild(
        srcCls,
        tgtCls,
        srcAccessors,
        slotSrcPos,
        slotIso,
        isoDir,
        identity,
        constructor,
        declaredOrder,
        needed
      );
      case Beans.BuilderWriter<?> builder -> beanBuilderFold(
        srcCls,
        tgtCls,
        srcAccessors,
        slotSrcPos,
        slotIso,
        isoDir,
        identity,
        builder,
        needed
      );
      case Beans.SettersWriter<?> ignored -> beanSetterFold(
        srcCls,
        tgtCls,
        srcAccessors,
        slotSrcPos,
        slotIso,
        isoDir,
        identity,
        needed
      );
    };
  }

  /**
   * {@code target} with each argument {@code j} filtered by {@code filters[j]}, the filters run in
   * the order of {@code declared[j]}, the place of the property each fills among those its class
   * declares, whatever the order of the arguments: of two values to refuse, the one a reader meets
   * first is refused, as the generated mapper refuses it. {@code filterArguments} runs the filter
   * of the last argument first, so each is wrapped in turn from the last property declared to the
   * first, which runs outermost. Built once, it costs nothing per call.
   */
  private static MethodHandle inOrder(final MethodHandle target, final MethodHandle[] filters, final int[] declared) {
    final var order = new Integer[filters.length];
    for (var j = 0; j < order.length; j++) order[j] = j;
    Arrays.sort(order, (a, b) -> Integer.compare(declared[b], declared[a]));
    var filtered = target;
    for (final var j : order) if (filters[j] != null) filtered = MethodHandles.filterArguments(filtered, j, filters[j]);
    return filtered;
  }

  /**
   * A bean built through its constructor, as {@code ConstructorWriter} builds it: one filter per
   * parameter, reading the property the writer reads that argument by, piped into the constructor
   * handle like a record's canonical constructor. A failure in the constructor is wrapped as the
   * writer wraps it.
   */
  private static MethodHandle beanConstructorBuild(
    final Class<?> srcCls,
    final Class<?> beanCls,
    final MethodHandle[] srcAccessors,
    final int[] slotSrcPos,
    final Iso<Object, Object>[] slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity,
    final Beans.ConstructorWriter<?> writer,
    final boolean declaredOrder,
    final Needed[] needed
  ) {
    final String[] props = Beans.propertyNames(beanCls);
    final String[] keys = writer.argumentNames(props);
    final MethodHandle ctor = writer.composableConstructor();
    final Class<?>[] params = ctor.type().parameterArray();
    final MethodHandle[] filters = new MethodHandle[params.length];
    final int[] declared = new int[params.length];
    for (var j = 0; j < params.length; j++) {
      final var slot = indexOf(props, keys[j]);
      declared[j] = slot;
      filters[j] = argumentFromSource(
        srcCls,
        params[j],
        srcAccessors,
        slotSrcPos[slot],
        slotIso[slot],
        isoDir,
        identity,
        writer.nullArgument(j),
        needed == null ? null : needed[slot]
      );
    }
    final MethodHandle filtered = declaredOrder
      ? inOrder(ctor, filters, declared)
      : MethodHandles.filterArguments(ctor, 0, filters);
    final MethodHandle single = MethodHandles.permuteArguments(
      filtered,
      MethodType.methodType(filtered.type().returnType(), srcCls),
      new int[params.length]
    );
    return single.asType(MethodType.methodType(beanCls, srcCls));
  }

  /**
   * A bean built through its builder, as {@code BuilderWriter} builds it: {@code builder()}, then
   * the member for each property the builder has one for, in property order and with its return
   * discarded, then {@code build()} and the writer's check on what it returns. The members fold
   * over the builder instance the way the setter fold folds over the bean.
   */
  private static MethodHandle beanBuilderFold(
    final Class<?> srcCls,
    final Class<?> beanCls,
    final MethodHandle[] srcAccessors,
    final int[] slotSrcPos,
    final Iso<Object, Object>[] slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity,
    final Beans.BuilderWriter<?> writer,
    final Needed[] needed
  ) {
    final String[] props = Beans.propertyNames(beanCls);
    final Class<?> builderCls = writer.builderType();
    MethodHandle mk = MethodHandles.dropArguments(writer.composableFactory(), 0, srcCls);
    for (var i = 0; i < props.length; i++) {
      final MethodHandle member = writer.composableMember(props[i]);
      if (member == null) continue;
      final Class<?> slotType = member.type().parameterType(1);
      final MethodHandle value = argumentFromSource(
        srcCls,
        slotType,
        srcAccessors,
        slotSrcPos[i],
        slotIso[i],
        isoDir,
        identity,
        writer.nullArgument(props[i]),
        needed == null ? null : needed[i]
      );
      final MethodHandle setFromS = MethodHandles.filterArguments(member, 1, value);
      final MethodHandle populate = MethodHandles.foldArguments(
        MethodHandles.dropArguments(MethodHandles.identity(builderCls), 1, srcCls),
        setFromS
      );
      mk = MethodHandles.foldArguments(populate, mk);
    }
    return MethodHandles.filterReturnValue(mk, writer.composableBuild()).asType(MethodType.methodType(beanCls, srcCls));
  }

  /**
   * {@code (srcCls) -> paramType}: the value a constructor parameter or builder member takes for
   * one slot. A primitive parameter that the slot can hand null — any slot but an identity read of
   * a primitive source — reads the value boxed and takes {@code nullValue}, its JLS default, in
   * place of null, as the constructor and builder writers do, or is refused where {@code needed}
   * names the slot; every other parameter reads as the record path does.
   */
  private static MethodHandle argumentFromSource(
    final Class<?> srcCls,
    final Class<?> paramType,
    final MethodHandle[] srcAccessors,
    final int sp,
    final Iso<Object, Object> slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity,
    final Object nullValue,
    final Needed needed
  ) {
    final var primitiveRead = slotIso == identity && sp >= 0 && srcAccessors[sp].type().returnType().isPrimitive();
    if (!paramType.isPrimitive() || primitiveRead) {
      return buildFilter(srcCls, paramType, srcAccessors, sp, slotIso, isoDir, identity);
    }
    final MethodHandle boxed = buildFilter(srcCls, Object.class, srcAccessors, sp, slotIso, isoDir, identity);
    if (needed != null) return refusingNull(boxed, paramType, needed, srcCls);
    final MethodHandle orDefault = MethodHandles.guardWithTest(
      NON_NULL,
      MethodHandles.identity(Object.class),
      MethodHandles.dropArguments(MethodHandles.constant(Object.class, nullValue), 0, Object.class)
    );
    return MethodHandles.filterReturnValue(boxed, orDefault).asType(MethodType.methodType(paramType, srcCls));
  }

  /** Raw, primitive-typed accessor handles for {@code cls} in {@code names(...)} order. */
  private static MethodHandle[] accessorHandlesFor(final Class<?> cls) {
    return cls.isRecord() ? Records.info(cls).accessorHandles() : Beans.beanAccessorHandles(cls);
  }

  /**
   * One filter handle {@code (srcCls) -> slotType[i]} per target slot. Identity slots with a source
   * read the raw accessor straight through, primitive-to-primitive, no box — the fast path this
   * assembler exists for. Every other slot mirrors the array path's {@code iso.to(v)} / {@code
   * iso.from(v)}, including the {@code sp < 0} case where {@code v == null} (constant / compute /
   * gated rows produce their value from a null input — this rule is load-bearing; do not drop it).
   */
  private static MethodHandle[] buildFilters(
    final Class<?> srcCls,
    final Class<?>[] slotTypes,
    final MethodHandle[] srcAccessors,
    final int[] slotSrcPos,
    final Iso<Object, Object>[] slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity
  ) {
    final MethodHandle[] filters = new MethodHandle[slotTypes.length];
    for (var i = 0; i < slotTypes.length; i++) {
      filters[i] = buildFilter(srcCls, slotTypes[i], srcAccessors, slotSrcPos[i], slotIso[i], isoDir, identity);
    }
    return filters;
  }

  /**
   * {@code srcAccessors} with the read at {@code sp} filtered by {@code check}, a {@code (Object)
   * -> Object} check of the value read, and every other read as it is.
   */
  private static MethodHandle[] checkedRead(
    final Class<?> srcCls,
    final MethodHandle[] srcAccessors,
    final int sp,
    final MethodHandle check
  ) {
    final MethodHandle[] reads = srcAccessors.clone();
    reads[sp] = MethodHandles.filterReturnValue(
      srcAccessors[sp].asType(MethodType.methodType(Object.class, srcCls)),
      check
    );
    return reads;
  }

  /** The single-slot filter — factored out so the record ctor path and bean fold path share it. */
  private static MethodHandle buildFilter(
    final Class<?> srcCls,
    final Class<?> slotType,
    final MethodHandle[] srcAccessors,
    final int sp,
    final Iso<Object, Object> slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity
  ) {
    // A word's slot: the word's filter, handed the whole source.
    if (slotIso instanceof Word word) return word.filter().asType(MethodType.methodType(slotType, srcCls));
    // A located slot: its conversion's own filter, with a failure it throws forward named by the
    // slot's property in a catch around it, which costs nothing until something is thrown.
    if (slotIso instanceof Located located) {
      final MethodHandle inner = buildFilter(srcCls, slotType, srcAccessors, sp, located.inner(), isoDir, identity);
      if (isoDir != ISO_TO) return inner;
      final MethodHandle handler = MethodHandles.dropArguments(
        MethodHandles.insertArguments(THROW_RELOCATED, 0, located.relocate()).asType(
          MethodType.methodType(slotType, RuntimeException.class)
        ),
        1,
        srcCls
      );
      return MethodHandles.catchException(inner, RuntimeException.class, handler);
    }
    // A slot a conversion of the row's own fills: the check of the value read where the row reads
    // it as a narrower class, the conversion's own filter, then the check of its result against
    // the member written, so the slot stays on the composed handle.
    if (slotIso instanceof ResultCheck check && sp >= 0) {
      final MethodHandle filter = isoDir == ISO_TO ? check.forwardFilter() : check.backwardFilter();
      final MethodHandle argument = isoDir == ISO_TO ? check.forwardArgumentFilter() : check.backwardArgumentFilter();
      final MethodHandle converted = buildFilter(
        srcCls,
        Object.class,
        argument == null ? srcAccessors : checkedRead(srcCls, srcAccessors, sp, argument),
        sp,
        check.conversion(),
        isoDir,
        identity
      );
      if (filter == null) return converted.asType(MethodType.methodType(slotType, srcCls));
      return MethodHandles.filterReturnValue(converted, filter).asType(MethodType.methodType(slotType, srcCls));
    }
    // A value handed across unchanged into a side that fixes its class: the raw read, filtered by
    // the check where the side written fixes one, so the slot stays on the composed handle.
    if (slotIso instanceof FixedCheck check && sp >= 0) {
      final MethodHandle filter = isoDir == ISO_TO ? check.forwardFilter() : check.backwardFilter();
      final MethodHandle read = srcAccessors[sp];
      if (filter == null) return read.asType(MethodType.methodType(slotType, srcCls));
      return MethodHandles.filterReturnValue(read.asType(MethodType.methodType(Object.class, srcCls)), filter).asType(
        MethodType.methodType(slotType, srcCls)
      );
    }
    final boolean isIdentity = slotIso == identity;
    if (isIdentity && sp >= 0) {
      // Plain passthrough: raw accessor straight into the slot, primitive-to-primitive, no box.
      return srcAccessors[sp].asType(MethodType.methodType(slotType, srcCls));
    } else if (isIdentity) {
      // Identity Iso but no source field: yield null. asType into a primitive slot unboxes null →
      // NPE at call time, identical to the array path's null value flowing into the slot.
      return MethodHandles.dropArguments(MethodHandles.constant(Object.class, null), 0, srcCls).asType(
        MethodType.methodType(slotType, srcCls)
      );
    }
    // Full-tree fusion: a nested-pair slot whose Iso is itself a composed-handle Leaf inlines that
    // leaf's raw (Object)->Object handle directly into this handle — no per-nested-object
    // slotIso.to -> Function.apply hop. A per-element null guard reproduces the leaf's own null
    // short-circuit (a null nested source maps to null), and a catchException relabels a nested
    // conversion failure with the leaf's own classes (matching the proxy path's Leaf.forward wrap,
    // and the container lift's containerIso relabel) instead of letting it surface under the root
    // pair's classes. Because sub-leaves are built the same way, their own nested slots are already
    // fused into their raw handle, so this fuses the whole acyclic subtree bottom-up. Only
    // reachable
    // for sp >= 0 (a Leaf converts a real source value); DeepMap hands the Leaf through for acyclic
    // pairs only (cyclic pairs keep the cycle-guarding proxy, never a Leaf).
    if (sp >= 0 && slotIso instanceof Leaf<?, ?> leaf) {
      final boolean forward = isoDir == ISO_TO;
      final MethodHandle raw = forward ? leaf.rawForward() : leaf.rawBackward();
      final Class<?> from = forward ? leaf.sourceClass() : leaf.targetClass();
      final Class<?> to = forward ? leaf.targetClass() : leaf.sourceClass();
      final MethodHandle rawStep = guardElement(labelFailures(raw, from, to));
      final Class<?> leafReadType = srcAccessors[sp].type().returnType();
      return MethodHandles.filterReturnValue(
        srcAccessors[sp],
        rawStep.asType(MethodType.methodType(Object.class, leafReadType))
      ).asType(MethodType.methodType(slotType, srcCls));
    }
    // Non-identity Iso (rename-with-conversion, nested pair, container lift, constant, compute,
    // when-gate): mirror the array path's iso.to(v), where v is the read value or null when the
    // slot has no source. isoStep : (Object) -> Object.
    final MethodHandle isoStep = isoDir.bindTo(slotIso);
    if (sp < 0) {
      // v == null: constant / compute / gated rows produce their value from a null input.
      return MethodHandles.dropArguments(MethodHandles.insertArguments(isoStep, 0, (Object) null), 0, srcCls).asType(
        MethodType.methodType(slotType, srcCls)
      );
    }
    final Class<?> readType = srcAccessors[sp].type().returnType();
    return MethodHandles.filterReturnValue(
      srcAccessors[sp],
      isoStep.asType(MethodType.methodType(Object.class, readType))
    ).asType(MethodType.methodType(slotType, srcCls));
  }

  /**
   * Compose {@code (srcCls) -> beanCls} as a setter fold. Start from {@code mk : (srcCls) ->
   * beanCls} that drops its source argument and runs the no-arg constructor. For each writable
   * property {@code i} (its setter {@code set_i : (beanCls, Pi) -> void} and the same per-slot
   * filter {@code readVal_i : (srcCls) -> Pi} the record path builds):
   *
   * <ol>
   *   <li>{@code set_i_fromS = filterArguments(set_i, 1, readVal_i)} : {@code (beanCls, srcCls) ->
   *       void} — the setter now takes the source instance in place of the raw value.
   *   <li>{@code populate_i = foldArguments(dropArguments(identity(beanCls), 1, srcCls),
   *       set_i_fromS)} : {@code (beanCls, srcCls) -> beanCls} — runs the void setter as a side
   *       effect, then returns arg0 (the bean).
   *   <li>{@code mk = foldArguments(populate_i, mk)} : {@code (srcCls) -> beanCls} — feeds the bean
   *       built so far and the source into the populate step.
   * </ol>
   *
   * <p>Properties in {@code names(...)} order are folded in turn; {@code MhIso.supports} guarantees
   * a setter for every one of them, so no slot is silently dropped. Identity primitive slots stay
   * unboxed (source primitive, never null); a primitive slot fed by a non-identity Iso is read
   * boxed and null-guarded in {@code setterFromSource}, matching the array leaf's {@code
   * SettersWriter}.
   */
  private static MethodHandle beanSetterFold(
    final Class<?> srcCls,
    final Class<?> beanCls,
    final MethodHandle[] srcAccessors,
    final int[] slotSrcPos,
    final Iso<Object, Object>[] slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity,
    final Needed[] needed
  ) {
    final String[] props = Beans.propertyNames(beanCls);
    MethodHandle mk = MethodHandles.dropArguments(Beans.beanNoArgCtorHandle(beanCls), 0, srcCls);
    for (var i = 0; i < props.length; i++) {
      if (slotIso[i] == UNWRITTEN) continue;
      final MethodHandle discovered = Beans.beanSetterHandle(beanCls, props[i]);
      final Class<?> parameter = discovered.type().parameterType(1);
      // A setter taking a class narrower than its getter's is handed the value as an Object and
      // checks it, so one it does not take is refused naming the property.
      final var narrows = !parameter.isPrimitive() && Beans.setterChoice(beanCls, props[i]).fit() == SetterFit.NARROWS;
      final Class<?> slotType = narrows ? Object.class : parameter;
      // An inherited setter (declared on a superclass) is unreflected against its DECLARING class,
      // so
      // its receiver type is that superclass, not beanCls. The fold produces a beanCls instance and
      // foldArguments requires the combiner's receiver to match — narrow the receiver to beanCls (a
      // safe upcast on invoke; no-op when the setter is declared on beanCls itself).
      final MethodHandle rawSetter = discovered.asType(discovered.type().changeParameterType(0, beanCls));
      // Fluent / chained setters (Lombok @Accessors(chain=true), builder-style beans) return the
      // bean rather than void. foldArguments needs a void combiner, so drop any returned value via
      // asType(void) — a plain void setter is unchanged by this.
      final MethodHandle voidSetter = rawSetter.asType(rawSetter.type().changeReturnType(void.class));
      final MethodHandle setter = narrows
        ? MethodHandles.filterArguments(
            voidSetter,
            1,
            MethodHandles.insertArguments(CHECKED, 1, parameter, beanCls, props[i]).asType(
              MethodType.methodType(parameter, Object.class)
            )
          )
        : voidSetter;
      final MethodHandle setFromS = setterFromSource(
        srcCls,
        beanCls,
        slotType,
        setter,
        srcAccessors,
        slotSrcPos[i],
        slotIso[i],
        isoDir,
        identity,
        needed == null ? null : needed[i]
      );
      final MethodHandle populate = MethodHandles.foldArguments(
        MethodHandles.dropArguments(MethodHandles.identity(beanCls), 1, srcCls),
        setFromS
      );
      mk = MethodHandles.foldArguments(populate, mk);
    }
    return mk.asType(MethodType.methodType(beanCls, srcCls));
  }

  /**
   * Build {@code (beanCls, srcCls) -> void} — read the slot value from the source and apply {@code
   * setter}. A <b>primitive</b> setter can be handed null by a <b>non-identity</b> Iso (a user
   * transform returning null) and by an identity slot whose source reads a reference (an {@code
   * Integer} property behind {@code setX(int)}), and unboxing null would NPE. The array leaf's
   * {@code SettersWriter} instead <em>skips</em> the setter on null, leaving the JLS default; this
   * mirrors that by reading the value boxed and guarding the setter with a null test. Which slots
   * need the guard is decided here, once, when the handle is built: an identity slot whose source
   * reads a primitive cannot be null and keeps the unboxed fast path, and a reference setter takes
   * null as the array leaf does.
   */
  private static MethodHandle setterFromSource(
    final Class<?> srcCls,
    final Class<?> beanCls,
    final Class<?> slotType,
    final MethodHandle setter,
    final MethodHandle[] srcAccessors,
    final int sp,
    final Iso<Object, Object> slotIso,
    final MethodHandle isoDir,
    final Iso<Object, Object> identity,
    final Needed needed
  ) {
    final var referenceRead = sp >= 0 && !srcAccessors[sp].type().returnType().isPrimitive();
    if (slotType.isPrimitive() && (slotIso != identity || referenceRead)) {
      final MethodHandle readBoxed = buildFilter(srcCls, Object.class, srcAccessors, sp, slotIso, isoDir, identity);
      // A chain refuses the null where the setter would be skipped.
      if (needed != null) return MethodHandles.filterArguments(
        setter,
        1,
        refusingNull(readBoxed, slotType, needed, srcCls)
      );
      final MethodType guardType = MethodType.methodType(void.class, beanCls, Object.class);
      final MethodHandle doSet = setter.asType(guardType); // unboxes the (non-null) Object into the primitive
      final MethodHandle skip = MethodHandles.empty(guardType);
      final MethodHandle test = MethodHandles.dropArguments(NON_NULL, 0, beanCls);
      final MethodHandle guarded = MethodHandles.guardWithTest(test, doSet, skip);
      return MethodHandles.filterArguments(guarded, 1, readBoxed);
    }
    final MethodHandle readVal = buildFilter(srcCls, slotType, srcAccessors, sp, slotIso, isoDir, identity);
    return MethodHandles.filterArguments(setter, 1, readVal);
  }

  /**
   * Sharpen a {@code Collection}-of-element container lift: when {@code elementIso} is a {@link
   * Leaf} (a record/bean pair this assembler composed), build the {@code List}/{@code Set}
   * conversion as a MethodHandle {@link MethodHandles#iteratedLoop} that invokes the leaf's raw
   * {@code (Object)->Object} handle per element — no {@code Iso.to} &rarr; {@code Function.apply}
   * SAM hop in the loop body. {@code srcAlloc}/{@code tgtAlloc} produce the concrete source/target
   * collection (the same allocators {@code DeepMap} uses), so iteration order and collection type
   * are preserved.
   *
   * <p>Returns {@code null} when {@code elementIso} is not a Leaf (a scalar element, or an element
   * on the array leaf) — the caller keeps its plain Java-loop lift for those. Mirrors the {@link
   * #supports} / {@link #pair} probe-then-build split: this is a build-time sharpening, never a
   * runtime fallback. Also returns {@code null} when {@link #CONTAINER_DISABLE_PROPERTY} is set
   * (the test seam that routes a Leaf element back through the Java loop for differential parity).
   */
  public static Iso<Object, Object> liftCollection(
    final Iso<Object, Object> elementIso,
    final Function<Object, Object> srcAlloc,
    final Function<Object, Object> tgtAlloc
  ) {
    return liftCollection(elementIso, srcAlloc, tgtAlloc, null);
  }

  /**
   * As {@link #liftCollection(Iso, Function, Function)}, with a failure an element's forward
   * conversion throws handed to {@code at} with the element's index as it travels out of the loop,
   * where {@code at} is not null. The index is the size of the collection built so far, so the
   * target has to keep every element it is given, as a list does.
   */
  public static Iso<Object, Object> liftCollection(
    final Iso<Object, Object> elementIso,
    final Function<Object, Object> srcAlloc,
    final Function<Object, Object> tgtAlloc,
    final BiFunction<RuntimeException, Object, RuntimeException> at
  ) {
    if (Boolean.getBoolean(CONTAINER_DISABLE_PROPERTY)) return null;
    if (!(elementIso instanceof Leaf<?, ?> leaf)) return null;
    final MethodHandle fwd = collectionLoop(guardElement(leaf.rawForward()), tgtAlloc, at, THROW_AT_SIZE);
    final MethodHandle bwd = collectionLoop(guardElement(leaf.rawBackward()), srcAlloc, null, null);
    return containerIso(fwd, bwd, leaf.sourceClass(), leaf.targetClass());
  }

  /**
   * System property (test-only) that forces every container lift back to its caller's Java loop
   * even for a Leaf element, so {@code MhContainerLoopParityTest} can compare the MethodHandle loop
   * against the Java loop over the identical Leaf. Unset in production; read once at build time.
   */
  public static final String CONTAINER_DISABLE_PROPERTY = "io.github.eschizoid.telescope.mhiso.container.disabled";

  /**
   * Sharpen a {@code Map}-values container lift the same way {@link #liftCollection} sharpens
   * List/Set: a MethodHandle loop over the source map's entry set that puts {@code key ->
   * rawElement(value)} into a fresh target map. Keys pass through verbatim (matching {@code
   * Iso.liftMapValues}); only values route through the Leaf's raw handle. Returns {@code null} when
   * the value element is not a Leaf (or the container test seam is set).
   */
  public static Iso<Object, Object> liftMap(
    final Iso<Object, Object> valueIso,
    final Function<Object, Object> srcAlloc,
    final Function<Object, Object> tgtAlloc
  ) {
    return liftMap(valueIso, srcAlloc, tgtAlloc, null);
  }

  /**
   * As {@link #liftMap(Iso, Function, Function)}, with a failure a value's forward conversion
   * throws handed to {@code at} with the value's key as it travels out of the loop, where {@code
   * at} is not null.
   */
  public static Iso<Object, Object> liftMap(
    final Iso<Object, Object> valueIso,
    final Function<Object, Object> srcAlloc,
    final Function<Object, Object> tgtAlloc,
    final BiFunction<RuntimeException, Object, RuntimeException> at
  ) {
    if (Boolean.getBoolean(CONTAINER_DISABLE_PROPERTY)) return null;
    if (!(valueIso instanceof Leaf<?, ?> leaf)) return null;
    final MethodHandle fwd = mapLoop(guardElement(leaf.rawForward()), tgtAlloc, at, THROW_AT_KEY);
    final MethodHandle bwd = mapLoop(guardElement(leaf.rawBackward()), srcAlloc, null, null);
    return containerIso(fwd, bwd, leaf.sourceClass(), leaf.targetClass());
  }

  /**
   * Wrap two {@code (Object)->Object} whole-container loop handles as an {@link Iso}. The null
   * guard for a null container reference stays here (outside the loop), mirroring the Java lifts'
   * {@code xs == null ? null} head; a null container round-trips to null. {@code elemSrc}/{@code
   * elemTgt} are the container element's source/target classes, so a per-element conversion failure
   * is labelled with the real types (and the right direction) exactly as the Java lift's {@code
   * elementIso.to} / {@code from} would — the forward direction converts {@code elemSrc ->
   * elemTgt}, the backward {@code elemTgt -> elemSrc}.
   */
  private static Iso<Object, Object> containerIso(
    final MethodHandle fwd,
    final MethodHandle bwd,
    final Class<?> elemSrc,
    final Class<?> elemTgt
  ) {
    return Iso.of(
      xs -> {
        if (xs == null) return null;
        try {
          return (Object) fwd.invokeExact(xs);
        } catch (final Throwable e) {
          throw rethrow(elemSrc, elemTgt, e);
        }
      },
      ys -> {
        if (ys == null) return null;
        try {
          return (Object) bwd.invokeExact(ys);
        } catch (final Throwable e) {
          throw rethrow(elemTgt, elemSrc, e);
        }
      }
    );
  }

  /**
   * Per-element null guard: {@code element == null ? null : raw(element)}. A container may hold
   * null elements; the Java lift calls {@code elementIso.to(null)} which returns null (the Leaf's
   * forward Function short-circuits on null). The raw handle has no such guard — apply one here so
   * the loop body matches byte-for-byte.
   */
  private static MethodHandle guardElement(final MethodHandle rawElem) {
    final MethodType t = MethodType.methodType(Object.class, Object.class);
    final MethodHandle nullConst = MethodHandles.dropArguments(
      MethodHandles.constant(Object.class, null),
      0,
      Object.class
    );
    return MethodHandles.guardWithTest(NON_NULL, rawElem.asType(t), nullConst);
  }

  /**
   * Wrap {@code (Object)->Object} {@code raw} so a throwable it raises is relabelled with {@code
   * from -> to} — the leaf's own classes — via {@link #rethrow}, matching the wrap the proxy path
   * applies through {@code Leaf.forward}/{@code backward}. The catch is a MethodHandle combinator,
   * so the fused handle stays one composed tree with no SAM boundary; the happy path pays nothing.
   */
  private static MethodHandle labelFailures(final MethodHandle raw, final Class<?> from, final Class<?> to) {
    // THROW_CONVERSION is (Throwable, Class, Class) -> Object; binding from/to at positions 1,2
    // leaves (Throwable) -> Object — a legal catchException handler (the handler may accept just
    // the exception and an empty prefix of the target's parameters).
    final MethodHandle handler = MethodHandles.insertArguments(THROW_CONVERSION, 1, from, to);
    return MethodHandles.catchException(
      raw.asType(MethodType.methodType(Object.class, Object.class)),
      Throwable.class,
      handler
    );
  }

  /**
   * {@code (Throwable, Class, Class) -> Object} catch handler; {@code from}/{@code to} are bound as
   * constants at combinator-build time, leaving a {@code (Throwable) -> Object} handler that always
   * throws, relabelling the failure via {@link #rethrow}.
   */
  private static Object throwConversion(final Throwable t, final Class<?> from, final Class<?> to) {
    throw rethrow(from, to, t);
  }

  /**
   * Build {@code (Object srcColl) -> Object tgtColl}: allocate a fresh target collection, iterate
   * the source, and {@code add(element(x))} for each. {@code element} is the null-guarded raw
   * handle.
   */
  private static MethodHandle collectionLoop(
    final MethodHandle element,
    final Function<Object, Object> tgtAlloc,
    final BiFunction<RuntimeException, Object, RuntimeException> at,
    final MethodHandle thrower
  ) {
    // init : (Object srcColl) -> Object tgtColl  == fresh target collection using source
    // size/comparator.
    final MethodHandle init = ALLOCATE.bindTo(tgtAlloc);
    // add(acc, element(x)) as a void side effect: (Object acc, Object x) -> void.
    final MethodHandle mapped = MethodHandles.filterArguments(COLLECTION_ADD, 1, element);
    final MethodHandle addVoid = mapped.asType(mapped.type().changeReturnType(void.class));
    // body : (Object acc, Object x, Object srcColl) -> Object acc  (run add, return the
    // accumulator).
    final MethodHandle retAcc = MethodHandles.dropArguments(MethodHandles.identity(Object.class), 1, Object.class);
    final MethodHandle body2 = located(MethodHandles.foldArguments(retAcc, addVoid), at, thrower);
    final MethodHandle body = MethodHandles.dropArguments(body2, 2, Object.class);
    return MethodHandles.iteratedLoop(ITERABLE_ITERATOR, init, body).asType(
      MethodType.methodType(Object.class, Object.class)
    );
  }

  /**
   * Build {@code (Object srcMap) -> Object tgtMap}: allocate a fresh target map, iterate the
   * source's entry set, and {@code put(entry.key, element(entry.value))} for each. Keys pass
   * through unchanged.
   */
  private static MethodHandle mapLoop(
    final MethodHandle element,
    final Function<Object, Object> tgtAlloc,
    final BiFunction<RuntimeException, Object, RuntimeException> at,
    final MethodHandle thrower
  ) {
    // iterator : (Object srcMap) -> Iterator over the entry set.
    final MethodHandle iterator = MethodHandles.filterReturnValue(MAP_ENTRYSET, ITERABLE_ITERATOR);
    // init : (Object srcMap) -> Object tgtMap.
    final MethodHandle init = ALLOCATE.bindTo(tgtAlloc);
    // put(acc, entry.key, element(entry.value)) as a void side effect.
    final MethodHandle valFromEntry = MethodHandles.filterReturnValue(ENTRY_VALUE, element);
    final MethodHandle putFromEntries = MethodHandles.filterArguments(MAP_PUT, 1, ENTRY_KEY, valFromEntry);
    // putFromEntries : (Object acc, Object entryForKey, Object entryForVal) -> Object; feed the
    // same
    // entry to both slots, drop the returned previous-value.
    final MethodHandle putEntry = MethodHandles.permuteArguments(
      putFromEntries.asType(putFromEntries.type().changeReturnType(void.class)),
      MethodType.methodType(void.class, Object.class, Object.class),
      0,
      1,
      1
    );
    // body : (Object acc, Object entry, Object srcMap) -> Object acc.
    final MethodHandle retAcc = MethodHandles.dropArguments(MethodHandles.identity(Object.class), 1, Object.class);
    final MethodHandle body2 = located(MethodHandles.foldArguments(retAcc, putEntry), at, thrower);
    final MethodHandle body = MethodHandles.dropArguments(body2, 2, Object.class);
    return MethodHandles.iteratedLoop(iterator, init, body).asType(MethodType.methodType(Object.class, Object.class));
  }

  /**
   * {@code step}, a loop body {@code (Object built, Object element) -> Object built}, with a
   * failure it throws handed to {@code at} through {@code thrower}, where {@code at} is not null.
   */
  private static MethodHandle located(
    final MethodHandle step,
    final BiFunction<RuntimeException, Object, RuntimeException> at,
    final MethodHandle thrower
  ) {
    if (at == null) return step;
    return MethodHandles.catchException(step, RuntimeException.class, MethodHandles.insertArguments(thrower, 0, at));
  }

  private static RuntimeException rethrow(final Class<?> from, final Class<?> to, final Throwable e) {
    // Let Errors (StackOverflowError, OutOfMemoryError, linkage faults) propagate unwrapped — the
    // array leaf has no try/catch and lets them through raw; masking them as a RuntimeException
    // would defeat monitoring/recovery that classifies VM-level errors separately.
    if (e instanceof Error err) throw err;
    // A checked exception a word threw without declaring it travels as itself, as it does from a
    // word written over the object.
    if (e instanceof Undeclared undeclared) throw MhIso.<RuntimeException>thrownAsItIs(undeclared.getCause());
    if (e instanceof RuntimeException re) return re;
    return new RuntimeException("Failed to convert " + from.getSimpleName() + " -> " + to.getSimpleName(), e);
  }

  /**
   * {@code failure}, a checked exception a word's function threw without declaring it, carried
   * through the composed handle to its edge, which throws it as itself.
   */
  public static RuntimeException undeclared(final Exception failure) {
    return new Undeclared(failure);
  }

  /** A checked exception a word threw undeclared, on its way to the composed handle's edge. */
  private static final class Undeclared extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    Undeclared(final Exception failure) {
      super(failure.getMessage(), failure, false, false);
    }
  }

  /** Throws {@code e} as it is, a checked exception included, which the compiler cannot see. */
  @SuppressWarnings("unchecked")
  private static <T extends Throwable> RuntimeException thrownAsItIs(final Throwable e) throws T {
    throw (T) e;
  }
}

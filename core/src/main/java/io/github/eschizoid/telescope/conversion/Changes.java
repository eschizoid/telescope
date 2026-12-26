package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * <b>Codegen-support seam — NOT public API.</b> What a mapper of {@code apply(...).to(...)} decides
 * about a held collection or map, the same way on the runtime path and in generated code: the new
 * contents are put together first, in a container of the kind the object holds, so whatever that
 * kind refuses, as a null in a sorted set, is refused before anything is written; then they are
 * written into the held container where it can take them, else through the setter, else the change
 * is refused by name.
 *
 * <p>A held container is written into only where the getter gives the same container twice: a
 * getter giving a copy or a view, a new one on each call, would take the write and drop it.
 */
public final class Changes {

  private Changes() {}

  /**
   * {@code value} as an object: a generated step's result, which a primitive would otherwise keep
   * from being tested for null.
   */
  public static <T> T box(final T value) {
    return value;
  }

  /**
   * Whether {@code sent}, the value a {@code setOnce} is sent for an element it holds, is the value
   * {@code held}: two {@link BigDecimal}s by {@code compareTo}, so {@code 1.5} is {@code 1.50}, and
   * anything else by {@code equals}.
   */
  public static boolean same(final Object sent, final Object held) {
    if (sent instanceof BigDecimal a && held instanceof BigDecimal b) return a.compareTo(b) == 0;
    return Objects.equals(sent, held);
  }

  /**
   * {@code refused}, a value a nested object refused, named under {@code property}, the property
   * holding that object, so the field it names is that of the value sent at every depth.
   */
  public static RefusedValueException under(final RefusedValueException refused, final String property) {
    return refused.under(property);
  }

  /**
   * {@code value}, a value converted for a primitive property, refused naming {@code field} with
   * {@code reason} where it is null, as an empty {@code Optional} converts: a primitive holds none.
   */
  public static Object needed(final Object value, final String field, final String reason) {
    if (value == null) throw new RefusedValueException(field, reason);
    return value;
  }

  /**
   * A new list of the values one object of a change refuses, which each of its writes adds to as it
   * is worked out, so every write is worked out and every bean asked whatever was refused before
   * it; {@link #refuse} throws them together.
   */
  public static List<RefusedValueException> refusals() {
    return new ArrayList<>();
  }

  /**
   * {@code value}, a value generated code worked out and stored, as the type of {@code type}, an
   * expression the code never evaluates, which names that type where no package of the
   * application's could write it.
   */
  @SuppressWarnings("unchecked")
  public static <T> T stored(final Object value, final T type) {
    return (T) value;
  }

  /**
   * {@code refused} with {@code one} added, a new list where {@code refused} is null: generated
   * code holds no list of refusals until its first, so a change nothing refuses allocates none.
   */
  public static List<RefusedValueException> refused(
    final List<RefusedValueException> refused,
    final RefusedValueException one
  ) {
    final var list = refused != null ? refused : new ArrayList<RefusedValueException>();
    list.add(one);
    return list;
  }

  /**
   * Throws the values of {@code refused}, where there are any, as one refusal holding each problem
   * in the order found; a value refused twice in one place counts once, and a single refusal is
   * thrown as it was made.
   *
   * @throws RefusedValueException where {@code refused} holds any
   */
  public static void refuse(final List<RefusedValueException> refused) {
    if (refused != null && !refused.isEmpty()) throw combined(refused);
  }

  /**
   * Throws the values of {@code refused}, where there are any, as {@link #refuse(List)} does, each
   * in the place the class sent declares the property it names: {@code declared} lists its
   * properties in that order, and a value at a place it does not list comes after them, in the
   * order found.
   *
   * @throws RefusedValueException where {@code refused} holds any
   */
  public static void refuse(final List<RefusedValueException> refused, final List<String> declared) {
    if (refused == null || refused.isEmpty()) return;
    refused.sort(Comparator.comparingInt(one -> rank(one, declared)));
    throw combined(refused);
  }

  /**
   * Where the property {@code refused} names first stands among {@code declared}: its first
   * segment, before a {@code .} or a {@code [}, else after every property declared.
   */
  private static int rank(final RefusedValueException refused, final List<String> declared) {
    final var field = refused.problems().getFirst().field();
    if (field == null) return declared.size();
    var end = field.length();
    final var dot = field.indexOf('.');
    final var bracket = field.indexOf('[');
    if (dot >= 0) end = dot;
    if (bracket >= 0 && bracket < end) end = bracket;
    final var at = declared.indexOf(field.substring(0, end));
    return at < 0 ? declared.size() : at;
  }

  /**
   * What to throw for {@code failure}, an error met while a change is worked out: itself where
   * nothing was refused before it, else the values of {@code refused}, which a failure after them
   * does not hide, with {@code failure} suppressed.
   */
  public static RuntimeException failed(final List<RefusedValueException> refused, final RuntimeException failure) {
    if (refused == null || refused.isEmpty()) return failure;
    final var thrown = combined(refused);
    // Kept as check keeps one: its class, stack and where the mapper was, never its message.
    // While a check runs, the check logs it once, with the place the change was made at.
    suppress(thrown, Checks.isOpen() ? KeptFailures.unlogged(failure) : KeptFailures.kept(failure, null));
    return thrown;
  }

  /**
   * The refusals of {@code refused}, at least one, as one, in their order: the first itself where
   * the others add no problem, else a refusal holding every problem, a value refused again in a
   * place already named counted once.
   */
  private static RefusedValueException combined(final List<RefusedValueException> refused) {
    final var all = new ArrayList<Problem>();
    final var places = new HashSet<String>();
    for (final var each : refused) {
      for (final var problem : each.problems())
        if (problem.field() == null || places.add(problem.field())) all.add(problem);
    }
    final var first = refused.getFirst();
    final var thrown = all.equals(first.problems()) ? first : new RefusedValueException(all);
    // A failure kept with a refusal stays kept, whatever refusals of other places join it.
    for (final var each : refused) if (each != thrown) suppress(thrown, each.getSuppressed());
    return thrown;
  }

  /** Adds each of {@code failures} that {@code refused} does not keep yet to those it keeps. */
  private static void suppress(final RefusedValueException refused, final Throwable... failures) {
    final var kept = List.of(refused.getSuppressed());
    for (final var failure : failures)
      if (failure != refused && !kept.contains(failure)) refused.addSuppressed(failure);
  }

  /**
   * {@code refused}, its problems naming no place given {@code place}, the property a word reads,
   * else the one it writes: two values one object refuses without naming them stay two problems
   * once the object's property names them both.
   */
  public static RefusedValueException placed(final RefusedValueException refused, final String place) {
    final var problems = refused.problems();
    if (problems.stream().allMatch(problem -> problem.field() != null)) return refused;
    final var named = new ArrayList<Problem>(problems.size());
    for (final var problem : problems)
      named.add(problem.field() != null ? problem : new Problem(place, problem.reason()));
    final var placed = new RefusedValueException(named);
    suppress(placed, refused.getSuppressed());
    return placed;
  }

  /**
   * Works out a change into a held object with {@code prepare}, which adds every write to the
   * writes it is handed, and makes them only where nothing was refused: a value refused anywhere,
   * and each reference that names no entity, which are looked up together once the change is worked
   * out, are thrown together, and nothing is written. A program's error met before any refusal is
   * thrown as it is. A change made while another is worked out, by a bean of the other, looks up
   * its own references before it writes.
   *
   * @throws RefusedValueException holding every value refused
   */
  public static void change(final Consumer<Writes> prepare) {
    final var writes = new Writes();
    final var made = ContainerCopy.changeReferences();
    try {
      final var refused = refusals();
      try {
        prepare.accept(writes);
      } catch (final RefusedValueException one) {
        refused.add(one);
      }
      if (made != null && !made.exist()) refused.addAll(made.refusals());
      refuse(refused);
    } catch (final RuntimeException failure) {
      writes.undo();
      throw failure;
    } finally {
      if (made != null) made.close();
    }
    writes.run();
  }

  /**
   * Works out the write of {@code sent}, a collection or a map, into the property of {@code owner}
   * that {@code getter} reads and {@code setter}, or null where the class has none, writes. A null
   * was not sent: an {@code update} writes nothing for it, and a {@code replace} empties the held
   * container, as it removes every element of an {@code each}. An empty collection was sent, and
   * empties the held one; an empty map merges nothing on an {@code update}.
   *
   * <p>A collection whose class has an adder or a remover, {@code adder} and {@code remover}, or
   * null, changes through them, as the elements of an {@code each} do: a value held and not sent is
   * taken out, a value sent and not held is added, and a list written in place takes the order sent
   * as far as the adder keeps what it adds. Where one is missing and a value must go through it,
   * the held collection is written directly where it can be, else a new one goes in through the
   * setter.
   *
   * @param declared the property's declared class, which a new container is of where none is held
   * @param field the field holding the mapper, as a refusal names it
   * @param path the property as a refusal names it, from the mapper's held class
   * @param setterName the setter a refusal says to add
   * @param sentField where the client sent the value, as a refused value names it
   */
  public static <O, C> void values(
    final O owner,
    final Function<? super O, ? extends C> getter,
    final BiConsumer<? super O, ? super C> setter,
    final BiConsumer<? super O, Object> adder,
    final BiConsumer<? super O, Object> remover,
    final Object sent,
    final boolean update,
    final Class<?> declared,
    final String field,
    final String path,
    final String setterName,
    final String sentField,
    final Writes writes
  ) {
    if (update && (sent == null || (sent instanceof Map<?, ?> map && map.isEmpty()))) return;
    final var held = getter.apply(owner);
    if (update && sent instanceof Map<?, ?> map) {
      merged(owner, getter, setter, held, map, given(map), declared, field, path, setterName, sentField, writes);
      return;
    }
    // The new contents are read before anything is written: what was sent may be the very container
    // held.
    // A replace sending null empties the held container, keeping it, and leaves a held null as it
    // is.
    final var next =
      sent != null
        ? filled(held, declared, sent, field, path, sentField)
        : held == null
          ? null
          : emptyOf(held, declared, field, path);
    if (
      (adder != null || remover != null) &&
      held instanceof Collection<?> collection &&
      next instanceof Collection<?> sentValues
    ) {
      if (throughMembers(owner, getter, adder, remover, collection, sentValues, writes)) return;
    }
    if (inPlace(owner, getter, held)) {
      // Only a write made early is ever undone, so only one keeps a copy of what it replaces.
      if (!writes.isUndoable()) {
        writes.add(() -> {
          refill(held, next);
          return KEPT;
        });
        return;
      }
      writes.add(() -> {
        final var old = emptyOf(held, declared, field, path);
        refill(old, held);
        refill(held, next);
        return () -> refill(held, old);
      });
      return;
    }
    if (setter != null) {
      final C old = cast(held);
      writes.add(() -> {
        setter.accept(owner, cast(next));
        return () -> setter.accept(owner, old);
      });
      return;
    }
    if (empty(held) && empty(next)) return;
    throw new IllegalStateException(ApplyWording.noCollection(field, path, setterName));
  }

  /**
   * Works out the write of {@code next}, the values a change sends, into {@code held}, the
   * collection {@code owner} holds, through the class's {@code adder} and {@code remover}: each
   * value held and not sent, counted as many times as it is held, taken out; each sent and not held
   * added, in the order sent; then a list written in place put in the order sent, as far as the
   * adder kept what it added. False where a value must go through one of the two the class does not
   * have and the collection cannot be written in place, which then goes in through the setter.
   */
  @SuppressWarnings("unchecked")
  private static <O, C> boolean throughMembers(
    final O owner,
    final Function<? super O, ? extends C> getter,
    final BiConsumer<? super O, Object> adder,
    final BiConsumer<? super O, Object> remover,
    final Collection<?> held,
    final Collection<?> next,
    final Writes writes
  ) {
    final var removed = new ArrayList<Object>(held);
    final var made = new ArrayList<Object>();
    for (final var value : next) if (!removed.remove(value)) made.add(value);
    final var inPlace = inPlace(owner, getter, held);
    if (((!made.isEmpty() && adder == null) || (!removed.isEmpty() && remover == null)) && !inPlace) return false;
    final var writable = (Collection<Object>) held;
    writes.add(() -> {
      final var before = new ArrayList<Object>(held);
      for (final var value : removed) {
        if (remover != null) remover.accept(owner, value);
        else writable.remove(value);
      }
      for (final var value : made) {
        if (adder != null) adder.accept(owner, value);
        else writable.add(value);
      }
      if (inPlace && held instanceof List<?> list) inSentOrder((List<Object>) list, next);
      return () -> {
        writable.clear();
        writable.addAll(before);
      };
    });
    return true;
  }

  /** {@code list} put in the order of {@code sent}, each value at its first place there. */
  private static void inSentOrder(final List<Object> list, final Collection<?> sent) {
    final var first = new HashMap<Object, Integer>();
    var at = 0;
    for (final var value : sent) first.putIfAbsent(value, at++);
    final var ordered = new ArrayList<Object>(list);
    ordered.sort(Comparator.comparingInt(value -> first.getOrDefault(value, Integer.MAX_VALUE)));
    if (ordered.equals(list)) return;
    for (var i = 0; i < ordered.size(); i++) list.set(i, ordered.get(i));
  }

  /** The entries of {@code sent} with a value; a null was not sent. */
  private static Map<Object, Object> given(final Map<?, ?> sent) {
    final var given = new LinkedHashMap<Object, Object>();
    for (final var entry : sent.entrySet()) if (entry.getValue() != null) given.put(entry.getKey(), entry.getValue());
    return given;
  }

  /**
   * Works out the write of {@code given}, entries an update sends, into the map {@code held} that
   * {@code owner} holds: each written over the one of its key, every entry not sent kept. The map
   * as it will be is put together first, in one of the kind held, so a kind refusing an entry
   * refuses it before anything is written; then the entries go into the held map where it can take
   * them, else the whole map through the setter, else the change is refused by name. Where none is
   * held, a sorted map {@code sent} keeps its comparator, where it is given and {@code declared}
   * takes it.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static <O, C> void merged(
    final O owner,
    final Function<? super O, ? extends C> getter,
    final BiConsumer<? super O, ? super C> setter,
    final Object held,
    final Object sent,
    final Map<Object, Object> given,
    final Class<?> declared,
    final String field,
    final String path,
    final String setterName,
    final String sentField,
    final Writes writes
  ) {
    if (given.isEmpty()) return;
    final var next = (Map) emptyOf(kindOf(held, sent, declared), declared, field, path);
    try {
      if (held != null) next.putAll((Map) held);
      next.putAll(given);
    } catch (final RuntimeException refused) {
      throw new RefusedValueException(sentField, ApplyWording.cannotHold(path, kind(held, next)));
    }
    if (inPlace(owner, getter, held)) {
      final var into = (Map<Object, Object>) held;
      writes.add(() -> {
        final var before = new LinkedHashMap<Object, Object>();
        final var absent = new ArrayList<Object>();
        for (final var key : given.keySet()) {
          if (into.containsKey(key)) before.put(key, into.get(key));
          else absent.add(key);
        }
        into.putAll(given);
        return () -> {
          for (final var key : absent) into.remove(key);
          into.putAll(before);
        };
      });
      return;
    }
    if (setter == null) throw new IllegalStateException(ApplyWording.noCollection(field, path, setterName));
    final C old = cast(held);
    writes.add(() -> {
      setter.accept(owner, cast(next));
      return () -> setter.accept(owner, old);
    });
  }

  /**
   * Works out the write of {@code sent}, a map of objects, into the map of objects {@code owner}
   * holds, key by key: an object held under a key sent is changed by {@code change}, and one under
   * a new key built by {@code build}. An {@code update} writes the entries sent with a value and
   * keeps every other; a {@code replace} makes the map hold the keys sent alone. A value refused is
   * named under its key, as {@code homes[work].city}.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public static <O, H, S, M extends Map<?, H>> void entries(
    final O owner,
    final Function<? super O, ? extends M> getter,
    final BiConsumer<? super O, ? super M> setter,
    final Map<?, ? extends S> sent,
    final boolean update,
    final Class<?> declared,
    final Matching.Change<? super H, ? super S> change,
    final Function<? super S, ? extends H> build,
    final String field,
    final String path,
    final String setterName,
    final String sentField,
    final Writes writes
  ) {
    if (update && empty(sent)) return;
    final var held = (Map<Object, Object>) getter.apply(owner);
    final var written = new LinkedHashMap<Object, Object>();
    if (sent != null) {
      // Every entry is worked out, and the values refused under every key thrown together.
      final var refused = refusals();
      for (final var entry : sent.entrySet()) {
        final var key = entry.getKey();
        final var value = entry.getValue();
        if (value == null) {
          if (!update) written.put(key, null);
          continue;
        }
        final var at = held == null ? null : (H) held.get(key);
        final var references = ContainerCopy.referencesOpen();
        if (references != null) references.enterElement(sentField, key);
        try {
          if (at != null) {
            change.prepare(at, value, writes);
            if (!update) written.put(key, at);
          } else {
            // A build giving null was sent nothing: no object is built under the key.
            final var made = build.apply(value);
            if (made != null) written.put(key, made);
          }
        } catch (final RefusedValueException one) {
          refused.add(one.at(key).under(sentField));
        } catch (final RuntimeException failure) {
          throw failed(refused, failure);
        } finally {
          if (references != null) references.leaveElement();
        }
      }
      refuse(refused);
    }
    if (update) {
      merged(owner, getter, setter, held, null, written, declared, field, path, setterName, sentField, writes);
      return;
    }
    final var next = held == null && sent == null ? null : (Map) emptyOf(held, declared, field, path);
    if (next != null) {
      try {
        next.putAll(written);
      } catch (final RuntimeException refused) {
        throw new RefusedValueException(sentField, ApplyWording.cannotHold(path, kind(held, next)));
      }
    }
    if (inPlace(owner, getter, held)) {
      writes.add(() -> {
        final var old = new LinkedHashMap<Object, Object>(held);
        refill(held, next);
        return () -> refill(held, old);
      });
      return;
    }
    if (setter != null) {
      final M old = (M) held;
      writes.add(() -> {
        setter.accept(owner, (M) next);
        return () -> setter.accept(owner, old);
      });
      return;
    }
    if (empty(held) && empty(next)) return;
    throw new IllegalStateException(ApplyWording.noCollection(field, path, setterName));
  }

  /**
   * Writes {@code sent}, a map of objects, into the map of objects of {@code made}, a new object,
   * each value built by {@code build}, in a map of the kind it holds, or of {@code declared}.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public static <O, H, S, M extends Map<?, H>> void entriesBuilt(
    final O made,
    final Function<? super O, ? extends M> getter,
    final BiConsumer<? super O, ? super M> setter,
    final Map<?, ? extends S> sent,
    final Class<?> declared,
    final Function<? super S, ? extends H> build,
    final String field,
    final String path,
    final String setterName,
    final String sentField
  ) {
    if (sent == null) {
      if (setter != null) setter.accept(made, null);
      return;
    }
    final var built = new LinkedHashMap<Object, Object>();
    final var refused = refusals();
    for (final var entry : sent.entrySet()) {
      final var references = ContainerCopy.referencesOpen();
      if (references != null) references.enterElement(sentField, entry.getKey());
      try {
        built.put(entry.getKey(), entry.getValue() == null ? null : build.apply(entry.getValue()));
      } catch (final RefusedValueException one) {
        refused.add(one.at(entry.getKey()).under(sentField));
      } catch (final RuntimeException failure) {
        throw failed(refused, failure);
      } finally {
        if (references != null) references.leaveElement();
      }
    }
    refuse(refused);
    valuesBuilt(made, getter, setter, null, built, declared, field, path, setterName, sentField);
  }

  /**
   * Writes {@code sent}, a collection or a map, into the property of {@code made}, a new object, in
   * a container of the kind it holds, or of {@code declared} where it holds none.
   */
  public static <O, C> void valuesBuilt(
    final O made,
    final Function<? super O, ? extends C> getter,
    final BiConsumer<? super O, ? super C> setter,
    final BiConsumer<? super O, Object> adder,
    final Object sent,
    final Class<?> declared,
    final String field,
    final String path,
    final String setterName,
    final String sentField
  ) {
    final var held = getter.apply(made);
    final var next = sent == null ? null : filled(held, declared, sent, field, path, sentField);
    // A new object's class fills its collection through its adder, where it has one.
    if (adder != null && held instanceof Collection<?> && next instanceof Collection<?> values) {
      for (final var value : values) adder.accept(made, value);
      return;
    }
    if (setter != null) {
      setter.accept(made, cast(next));
      return;
    }
    if (next == null) return;
    if (inPlace(made, getter, held)) refill(held, next);
    else if (!empty(next)) throw new IllegalStateException(ApplyWording.noCollection(field, path, setterName));
  }

  /**
   * Works out the writes of an {@code each}: the elements {@code matched} removes taken out of the
   * collection {@code owner} holds, and {@code made}, the new ones, added, through the class's
   * adder and remover where it has them, else in the held collection, else in a new one through the
   * setter. A back-reference, {@code pointBack} where the elements have one, is set on each element
   * added and cleared on each taken out where no adder or remover does it.
   *
   * <p>The collection as it will be is put together first, in one of the kind held, so a kind
   * refusing a new element, or dropping one as equal to another, is refused before anything else is
   * written. For a set telling its elements apart by the elements themselves, the writes into its
   * matched elements are made now, before every other write, and the set's own rule asked of the
   * elements as they now are: where two have become one, those writes are put back and the change
   * refused; where a hash or an order changed, the held set takes its elements again; else it is
   * left as it is. A new collection is put together again when it is written, from the one held
   * then, so an object two collections reach keeps what each of them adds.
   *
   * @param property the collection's property, which the container policy is told was changed
   */
  @SuppressWarnings("unchecked")
  public static <O, E, C extends Collection<E>> void elements(
    final O owner,
    final Function<? super O, ? extends C> getter,
    final BiConsumer<? super O, ? super C> setter,
    final BiConsumer<? super O, ? super E> adder,
    final BiConsumer<? super O, ? super E> remover,
    final BiConsumer<? super E, ? super O> pointBack,
    final Function<? super E, ?> pointsAt,
    final Matching<E, ?> matched,
    final List<? extends E> made,
    final Class<?> declared,
    final String property,
    final String field,
    final String path,
    final String setterName,
    final Writes writes
  ) {
    final var removed = matched.removed();
    final var held = getter.apply(owner);
    // The collection the writes start from: the one held, or the one a write already added sets.
    final var base = (C) writes.latest(owner, property, held);
    if (matched.writesInPlace()) refuseCopies(owner, getter, held, field, path);
    var retake = false;
    if (matched.early() != null) {
      writes.makeNow(matched.early());
      try {
        rebuilt(held, removed, made, declared, field, path);
      } catch (final RuntimeException refused) {
        writes.undo();
        throw refused;
      }
      retake = matched.moved(held);
    } else if (!made.isEmpty() || !removed.isEmpty()) {
      rebuilt(held, removed, made, declared, field, path);
    }
    final var direct = retake || (!made.isEmpty() && adder == null) || (!removed.isEmpty() && remover == null);
    final var inPlace = inPlace(owner, getter, held);
    // A replace puts a list in the order sent: in place where the list can be written there, which
    // sets only the places holding another element, else in a new list through the setter, where
    // the class has neither an adder nor a remover and the container policy allows a new instance
    // only to reorder. A list already in the order sent is not written; any other keeps its order.
    List<E> wanted = matched.<E>inSentOrder(made);
    if (wanted != null && (!(base == null || base instanceof List<?>) || inOrder(base, removed, made, wanted))) {
      wanted = null;
    }
    // A list the container policy says its provider cannot reorder where it is keeps its order.
    if (wanted != null && base == held && inPlace && !ContainerCopy.reorderable(owner, property)) wanted = null;
    final var reorderInPlace = wanted != null && (base == held ? inPlace : base != null);
    final var setterReorder =
      wanted != null &&
      !reorderInPlace &&
      setter != null &&
      adder == null &&
      remover == null &&
      ContainerCopy.replaceable(owner, property);
    final var through = (direct || setterReorder) && !(inPlace && base == held);
    if (wanted != null && !through && !reorderInPlace) wanted = null;
    final var order = wanted;
    if (made.isEmpty() && removed.isEmpty() && !retake && order == null) {
      // A replace sending an empty collection where none is held writes an empty one.
      if (matched.replacing() && !matched.sentNull() && base == null && setter != null) {
        final var empty = (C) emptyOf(null, declared, field, path);
        writes.setsTo(owner, property, empty);
        writes.add(() -> {
          setter.accept(owner, empty);
          return () -> setter.accept(owner, null);
        });
        return;
      }
      writes.add(() -> {
        matched.changed(owner, property, base, false);
        return () -> {};
      });
      return;
    }
    if (direct && !inPlace && setter == null) {
      writes.undo();
      throw new IllegalStateException(ApplyWording.noCollection(field, path, setterName));
    }
    // A collection the container policy says no new one may replace, as an entity's, is written
    // through an adder and a remover only.
    if (!retake && !inPlace && held != null && base == held && !ContainerCopy.replaceable(owner, property)) {
      final var missing =
        !removed.isEmpty() && remover == null
          ? "remove" + elementName(removed)
          : !made.isEmpty() && adder == null
            ? "add" + elementName(made)
            : null;
      if (missing != null) {
        writes.undo();
        throw new IllegalStateException(ApplyWording.notReplaceable(field, path, missing));
      }
    }
    final var all = retake;
    // Through the setter, the new collection is put together now, in the order sent on a replace.
    final var next = through ? (C) ordered(rebuilt(base, removed, made, declared, field, path), order) : null;
    if (through) writes.setsTo(owner, property, next);
    writes.add(() -> {
      final var current = base;
      final var before = current == null ? null : new ArrayList<E>(current);
      final var pointed = new IdentityHashMap<E, Object>();
      for (final var element : removed) pointed.put(element, pointsAt == null ? owner : pointsAt.apply(element));
      if (through) {
        setter.accept(owner, next);
        // A set taken again through the setter still has each element leaving go out through
        // the
        // remover and each new one in through the adder, which untie and tie it; a set holds an
        // element once, however often it is added.
        if (all) {
          if (remover != null) for (final var element : removed) remover.accept(owner, element);
          if (adder != null) for (final var element : made) adder.accept(owner, element);
        }
      } else if (all) {
        // The set takes the elements it holds again, so it finds each by its hash or its order
        // as
        // it now is; then each element leaving goes out through the remover and each new one in
        // through the adder, as in any other write.
        final var again = rebuilt(current, List.of(), List.of(), declared, field, path);
        current.clear();
        current.addAll(again);
        for (final var element : removed) {
          if (remover != null) remover.accept(owner, element);
          else current.removeIf(candidate -> candidate == element);
        }
        for (final var element : made) {
          if (adder != null) adder.accept(owner, element);
          else current.add(element);
        }
      } else {
        for (final var element : removed) {
          if (remover != null) remover.accept(owner, element);
          else current.removeIf(candidate -> candidate == element);
        }
        for (final var element : made) {
          if (adder != null) adder.accept(owner, element);
          else current.add(element);
        }
        if (order != null && current instanceof List<E> list) reorder(list, order);
      }
      if (through || all || remover == null) for (final var element : removed)
        unpoint(pointBack, pointsAt, element, owner);
      if (through || all || adder == null) if (pointBack != null) for (final var element : made)
        pointBack.accept(element, owner);
      matched.changed(owner, property, through ? next : current, order != null);
      return () -> {
        if (through) setter.accept(owner, current);
        else if (current != null) {
          current.clear();
          current.addAll(before);
        }
        if (pointBack != null) {
          for (final var element : made) pointBack.accept(element, null);
          for (final var entry : pointed.entrySet())
            pointBack.accept(entry.getKey(), entry.getValue() == owner ? owner : null);
        }
      };
    });
    if (pointBack == null) ContainerCopy.checkMade(owner, property, made, writes);
  }

  /**
   * Whether {@code held}, less {@code removed} and with {@code made} added after it, is already in
   * {@code order}.
   */
  private static <E> boolean inOrder(
    final Collection<E> held,
    final List<E> removed,
    final List<? extends E> made,
    final List<E> order
  ) {
    final var gone = new IdentityHashMap<Object, Boolean>();
    for (final var element : removed) gone.put(element, Boolean.TRUE);
    final var after = new ArrayList<E>();
    if (held != null) for (final var element : held) if (!gone.containsKey(element)) after.add(element);
    after.addAll(made);
    if (after.size() != order.size()) return false;
    for (var i = 0; i < after.size(); i++) if (after.get(i) != order.get(i)) return false;
    return true;
  }

  /**
   * {@code collection} in {@code order} where it is a list and an order is given, else as it is.
   */
  @SuppressWarnings("unchecked")
  private static <E> Collection<E> ordered(final Collection<E> collection, final List<E> order) {
    if (order == null || !(collection instanceof List<E> list)) return collection;
    reorder(list, order);
    return collection;
  }

  /**
   * Puts the elements of {@code list} in {@code order}, which holds the same elements, in place:
   * each place holding another element than it should is set, and no other, so a list already in
   * order is not written at all, and no element is taken out and added again.
   */
  private static <E> void reorder(final List<E> list, final List<E> order) {
    if (list.size() != order.size()) return;
    for (var i = 0; i < order.size(); i++) if (list.get(i) != order.get(i)) list.set(i, order.get(i));
  }

  /**
   * Refuses, before anything is written, a change written into an element of {@code held} that a
   * getter giving copies of its elements hands out, which would take the write and drop it.
   */
  private static <O> void refuseCopies(
    final O owner,
    final Function<? super O, ?> getter,
    final Collection<?> held,
    final String field,
    final String path
  ) {
    if (held == null || held.isEmpty()) return;
    final var again = getter.apply(owner);
    if (again == held || !(again instanceof Collection<?> other)) return;
    final var same = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    same.addAll(other);
    for (final var element : held) {
      if (!same.contains(element)) throw new IllegalStateException(ApplyWording.elementCopies(field, path));
    }
  }

  /**
   * Adds {@code made}, the elements of a new object's collection, to {@code owner}: through the
   * class's adder where it has one, else in a collection of the kind it holds, or of {@code
   * declared}, written where it is held or through the setter.
   */
  @SuppressWarnings("unchecked")
  public static <O, E, C extends Collection<E>> void elementsBuilt(
    final O owner,
    final Function<? super O, ? extends C> getter,
    final BiConsumer<? super O, ? super C> setter,
    final BiConsumer<? super O, ? super E> adder,
    final BiConsumer<? super E, ? super O> pointBack,
    final List<? extends E> made,
    final Class<?> declared,
    final String property,
    final String field,
    final String path,
    final String setterName
  ) {
    if (made.isEmpty()) return;
    if (adder != null) {
      for (final var element : made) adder.accept(owner, element);
    } else {
      final var held = getter.apply(owner);
      final var next = rebuilt(held, List.of(), made, declared, field, path);
      if (inPlace(owner, getter, held)) ((Collection<E>) held).addAll(made);
      else if (setter != null) setter.accept(owner, (C) next);
      else throw new IllegalStateException(ApplyWording.noCollection(field, path, setterName));
      if (pointBack != null) for (final var element : made) pointBack.accept(element, owner);
    }
    if (pointBack == null) ContainerCopy.checkMade(owner, property, made, null);
  }

  /**
   * {@code held}, less {@code removed} and with {@code made} added, in a new collection of its
   * kind, refused where the kind refuses a new element or drops one as equal to one it holds.
   */
  @SuppressWarnings("unchecked")
  private static <E> Collection<E> rebuilt(
    final Collection<E> held,
    final List<E> removed,
    final List<? extends E> made,
    final Class<?> declared,
    final String field,
    final String path
  ) {
    final var gone = new IdentityHashMap<Object, Boolean>();
    for (final var element : removed) gone.put(element, Boolean.TRUE);
    final var next = (Collection<E>) emptyOf(held, declared, field, path);
    try {
      var kept = 0;
      if (held != null) for (final var element : held) {
        if (gone.containsKey(element)) continue;
        next.add(element);
        kept++;
      }
      if (next.size() < kept) throw new RefusedValueException(field(path), ApplyWording.merged(path, kind(held, next)));
      final var before = next.size();
      next.addAll(made);
      if (next.size() < before + made.size()) throw new RefusedValueException(
        field(path),
        ApplyWording.dropped(path, kind(held, next))
      );
    } catch (final RefusedValueException refused) {
      throw refused;
    } catch (final RuntimeException refused) {
      throw new RefusedValueException(field(path), ApplyWording.cannotHold(path, kind(held, next)));
    }
    return next;
  }

  /** The simple name of the class the first of {@code elements} stands for. */
  private static String elementName(final List<?> elements) {
    return Beans.persistentClassOf(elements.getFirst()).getSimpleName();
  }

  /**
   * Whether {@code held}, read by {@code getter} from {@code owner}, can be written where it is.
   */
  private static <O> boolean inPlace(final O owner, final Function<? super O, ?> getter, final Object held) {
    return ContainerCopy.writableInPlace(held) && getter.apply(owner) == held;
  }

  /**
   * An empty container of the kind of {@code held}, or of {@code declared} where none is held, as
   * {@link ContainerCopy#emptyLike} gives it, refused by name where it gives none, as for an {@code
   * EnumSet}, whose element class nothing names.
   */
  private static Object emptyOf(final Object held, final Class<?> declared, final String field, final String path) {
    try {
      return ContainerCopy.emptyLike(held, declared);
    } catch (final IllegalStateException none) {
      throw new IllegalStateException(ApplyWording.noneOfKind(field, path, declared.getSimpleName()), none);
    }
  }

  /**
   * {@code sent} in a new container of the kind of {@code held}, or, where none is held, of the
   * class {@code declared} is rebuilt as, a sorted one sent keeping its comparator where {@code
   * declared} takes it, as {@code map} copies it, so no order sent is lost. A sent {@code EnumSet}
   * where nothing else says which to build.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Object filled(
    final Object held,
    final Class<?> declared,
    final Object sent,
    final String field,
    final String path,
    final String sentField
  ) {
    if (held == null && sent instanceof EnumSet<?> set && declared.isAssignableFrom(EnumSet.class)) return set.clone();
    final var next = emptyOf(kindOf(held, sent, declared), declared, field, path);
    try {
      if (next instanceof Map map) map.putAll((Map) sent);
      else {
        // A list sized for what was sent takes it in one copy, where growing would copy twice.
        if (next.getClass() == ArrayList.class) ((ArrayList) next).ensureCapacity(((Collection) sent).size());
        ((Collection) next).addAll((Collection) sent);
      }
    } catch (final RuntimeException refused) {
      throw new RefusedValueException(sentField, ApplyWording.cannotHold(path, kind(held, next)));
    }
    return next;
  }

  /**
   * The container whose kind a new one takes: {@code held}, else a sorted {@code sent} where {@code
   * declared} takes it, so the order a comparator gives what was sent is kept where none is held.
   */
  private static Object kindOf(final Object held, final Object sent, final Class<?> declared) {
    if (held != null || !declared.isInstance(sent)) return held;
    return sent instanceof SortedSet<?> || sent instanceof SortedMap<?, ?> ? sent : null;
  }

  /** The kind a refusal names: the held container's class, else the new one's. */
  private static String kind(final Object held, final Object next) {
    return (held != null ? held : next).getClass().getSimpleName();
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static void refill(final Object held, final Object next) {
    if (held instanceof Map map) {
      map.clear();
      if (next != null) map.putAll((Map) next);
    } else {
      ((Collection) held).clear();
      if (next != null) ((Collection) held).addAll((Collection) next);
    }
  }

  /** What a write never undone puts back: nothing. */
  private static final Runnable KEPT = () -> {};

  private static <E, O> void unpoint(
    final BiConsumer<? super E, ? super O> pointBack,
    final Function<? super E, ?> pointsAt,
    final E element,
    final O owner
  ) {
    // With no getter, an element taken out of the owner's collection is taken to point at it.
    if (pointBack != null && (pointsAt == null || pointsAt.apply(element) == owner)) pointBack.accept(element, null);
  }

  /** Whether {@code value}, a collection or a map, holds nothing. */
  private static boolean empty(final Object value) {
    return (
      value == null ||
      (value instanceof Collection<?> c && c.isEmpty()) ||
      (value instanceof Map<?, ?> m && m.isEmpty())
    );
  }

  /** The field a refused value names for {@code path}, the path less the held class's name. */
  private static String field(final String path) {
    final var dot = path.indexOf('.');
    return dot < 0 ? path : path.substring(dot + 1);
  }

  @SuppressWarnings("unchecked")
  private static <C> C cast(final Object value) {
    return (C) value;
  }
}

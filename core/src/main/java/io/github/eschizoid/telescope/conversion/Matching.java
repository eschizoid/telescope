package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.function.Function;

/**
 * <b>Codegen-support seam — NOT public API.</b> Which held element of a collection each sent
 * element of an {@code each} is, decided before a change writes anything: the elements a sent key
 * matches, the sent elements with no key, which are new, and the held elements a {@code replace}
 * removes. The runtime path and the generated code match through this one class, so both refuse in
 * the same words: a sent key the owner holds no element of, without saying whether one exists
 * elsewhere, a key sent twice, two held elements of one key, and an {@code update} through a mapper
 * with no {@code matching}. A refusal names an element of a sent list by its index, and one of a
 * sent set by the set alone, since a set keeps no order the client can count by.
 *
 * @param <H> a held element
 * @param <S> a sent element
 */
public final class Matching<H, S> {

  /**
   * A held element and the sent element its key matches, at {@code index} of the sent collection.
   */
  public record Pair<H, S>(H held, S sent, int index) {}

  /**
   * How the elements of one collection are matched: the field holding the mapper, the collection as
   * a refusal names it on both sides, the held element's class, the key's name, and how each side
   * reads it; or, for a mapper with no {@code matching}, the word and the line to add.
   *
   * @param <H> a held element
   * @param <S> a sent element
   */
  public static final class Key<H, S> {

    private final String field;
    private final String path;
    private final String sentPath;
    private final String sentElement;
    private final String element;
    private final String key;
    private final String sentName;
    private final Function<? super H, ?> heldKey;
    private final Function<? super S, ?> sentKey;
    private final String word;
    private final String mapper;
    private final String line;
    private final boolean zeroIsNone;

    private Key(
      final String field,
      final String path,
      final String sentPath,
      final String sentElement,
      final String element,
      final String key,
      final String sentName,
      final Function<? super H, ?> heldKey,
      final Function<? super S, ?> sentKey,
      final String word,
      final String mapper,
      final String line,
      final boolean zeroIsNone
    ) {
      this.field = field;
      this.path = path;
      this.sentPath = sentPath;
      this.sentElement = sentElement;
      this.element = element;
      this.key = key;
      this.sentName = sentName;
      this.heldKey = heldKey;
      this.sentKey = sentKey;
      this.word = word;
      this.mapper = mapper;
      this.line = line;
      this.zeroIsNone = zeroIsNone;
    }

    private Object named(final Object value) {
      return Matching.named(value, zeroIsNone);
    }

    /**
     * The elements of {@code sent} laid over {@code held} by an {@code update}: those a key
     * matches, and those with no key, which are added; a held element not sent stays. An element
     * with no key that {@code code} says sends nothing is not added, and keeps its place, so a
     * refusal names each other element where it was sent. Nothing for a null or empty {@code sent}.
     *
     * @throws RefusedValueException for a sent key {@code held} has no element of, or a key sent
     *     twice
     * @throws IllegalStateException for a mapper with no {@code matching}
     * @throws IllegalStateException for two held elements of one key
     */
    public Matching<H, S> update(
      final Collection<? extends H> held,
      final Collection<? extends S> sent,
      final ApplyCode<? super S, ?> code
    ) {
      return updated(held, sent, code).heldIn(held).listed(sent);
    }

    private Matching<H, S> updated(
      final Collection<? extends H> held,
      final Collection<? extends S> sent,
      final ApplyCode<? super S, ?> code
    ) {
      if (sent == null || sendsNothing(sent, code)) return new Matching<>(
        collection(),
        NO_PAIRS,
        NO_INDICES,
        0,
        List.of(),
        List.of(),
        List.of()
      );
      if (heldKey == null) {
        // A null the client sent is refused before the program's own error is reported.
        Changes.refuse(every(new ArrayList<>(sent), List.of(), listed(sent)).refused);
        throw new IllegalStateException(ApplyWording.eachUnmatched(field, path, mapper, element, sentElement, line));
      }
      return matched(held, sent, false, listed(sent), code);
    }

    /**
     * Whether every element of {@code sent}, sent on an {@code update}, has no key and sends
     * nothing.
     */
    private static <S> boolean sendsNothing(final Collection<? extends S> sent, final ApplyCode<? super S, ?> code) {
      for (final var element : sent) if (!nothing(element, code)) return false;
      return true;
    }

    /**
     * Whether {@code element}, sent on an {@code update}, has no key and sends nothing. A key that
     * does not convert into the held key's type is a key sent, which the matching refuses.
     */
    private static <S> boolean nothing(final S element, final ApplyCode<? super S, ?> code) {
      if (element == null) return false;
      try {
        if (code.key(element) != null) return false;
      } catch (final RefusedValueException refused) {
        return false;
      }
      return code.nothing(element);
    }

    /** Whether the elements of {@code sent} are named by their index: those of a list. */
    private static boolean listed(final Collection<?> sent) {
      return sent == null || sent instanceof List<?>;
    }

    /**
     * The elements of {@code sent} written over {@code held} by a {@code replace}: those a key
     * matches, those with no key, which are added, and the held elements not sent, which are
     * removed. A null {@code sent} removes every held element. With no {@code matching}, every held
     * element is removed and every sent one added.
     *
     * @throws RefusedValueException for a sent key {@code held} has no element of, or a key sent
     *     twice
     * @throws IllegalStateException for two held elements of one key
     */
    public Matching<H, S> replace(final Collection<? extends H> held, final Collection<? extends S> sent) {
      final var replaced = replaced(held, sent).heldIn(held).listed(sent);
      replaced.replacing = true;
      replaced.sentNull = sent == null;
      return replaced;
    }

    private Matching<H, S> replaced(final Collection<? extends H> held, final Collection<? extends S> sent) {
      final List<S> sending = sent == null ? List.of() : new ArrayList<>(sent);
      final List<H> holding = held == null ? List.of() : new ArrayList<>(held);
      if (heldKey == null) return every(sending, holding, listed(sent));
      return matched(holding, sending, true, listed(sent), null);
    }

    /**
     * Every element of {@code sending} as new, and every one of {@code holding} removed; a null
     * element is refused, and the rest go on.
     */
    private Matching<H, S> every(final List<S> sending, final List<H> holding, final boolean listed) {
      final var refused = new ArrayList<RefusedValueException>();
      final var added = new ArrayList<S>(sending.size());
      final var at = new ArrayList<Integer>(sending.size());
      for (var i = 0; i < sending.size(); i++) {
        if (sending.get(i) == null) refused.add(nullAt(i, listed));
        else {
          added.add(sending.get(i));
          at.add(i);
        }
      }
      final var every = new Matching<H, S>(
        collection(),
        NO_PAIRS,
        NO_INDICES,
        0,
        List.copyOf(added),
        List.copyOf(at),
        holding
      );
      every.refused.addAll(refused);
      return every;
    }

    /**
     * Every element of {@code sent} as new, for an object built whole; nothing for a null {@code
     * sent}.
     *
     * @throws RefusedValueException for a null element
     */
    public Matching<H, S> all(final Collection<? extends S> sent) {
      if (sent == null) return new Matching<>(collection(), NO_PAIRS, NO_INDICES, 0, List.of(), List.of(), List.of());
      return every(new ArrayList<>(sent), List.of(), listed(sent)).listed(sent);
    }

    /**
     * The refusal of a null element the client sent at {@code index}: named by its index in a list,
     * and by the collection alone otherwise.
     */
    private RefusedValueException nullAt(final int index, final boolean listed) {
      return new RefusedValueException(
        listed ? collection() + "[" + index + "]" : collection(),
        ApplyWording.nullElement()
      );
    }

    /**
     * Where the key {@code value}, sent again, was sent first among {@code sent}, as a refused
     * value's field names it. Its keys are read again only here, for a refusal.
     */
    private String firstSent(
      final Collection<? extends S> sent,
      final Object value,
      final boolean listed,
      final ApplyCode<? super S, ?> code
    ) {
      var index = -1;
      for (final var element : sent) {
        index++;
        if (element == null || (code != null && nothing(element, code))) continue;
        try {
          if (value.equals(named(sentKey.apply(element)))) return at(index, listed);
        } catch (final RefusedValueException __) {
          // A key that does not convert is refused at its own place, and is no first sending.
        }
      }
      return at(index, listed);
    }

    /** The sent collection as a refused value's field names it: the path less the sent class. */
    private String collection() {
      final var dot = sentPath.indexOf('.');
      return dot < 0 ? sentPath : sentPath.substring(dot + 1);
    }

    /**
     * Where the key of the sent element at {@code index} is, as a refused value's field names it:
     * by its index in a list, and by the collection alone otherwise.
     */
    private String at(final int index, final boolean listed) {
      return collection() + (listed ? "[" + index + "]." : ".") + sentName;
    }

    private Matching<H, S> matched(
      final Collection<? extends H> held,
      final Collection<? extends S> sent,
      final boolean removing,
      final boolean listed,
      final ApplyCode<? super S, ?> code
    ) {
      // Each held element by its key, and each key sent once taken: the map then says both which
      // held element a key names and whether the key was sent before.
      final var byKey = HashMap.<Object, Object>newHashMap(held == null ? 0 : held.size());
      // A replace takes out the held elements no sent key took, by the keys read here, once each.
      final var heldKeys = removing && held != null ? new Object[held.size()] : null;
      var at = 0;
      if (held != null) for (final var element : held) {
        final var value = named(heldKey.apply(element));
        if (heldKeys != null) heldKeys[at++] = value;
        if (value != null && byKey.putIfAbsent(value, element) != null) throw new IllegalStateException(
          ApplyWording.keyHeldTwice(field, path, this.element, key, value)
        );
      }
      // Each held element a key takes and the sent element, in the order sent, and the sent one's
      // place, held in two arrays rather than in an object for each pair.
      final var pairs = new Object[2 * sent.size()];
      final var indices = new int[sent.size()];
      var count = 0;
      // Each list below is made at its first element: a change that adds no element and refuses
      // nothing makes none of them.
      List<S> added = null;
      List<Integer> addedAt = null;
      // A null element, a key sent twice and a key naming no held element are each refused, and the
      // other elements go on, so every refusal of the change is found.
      List<RefusedValueException> nulls = null;
      List<RefusedValueException> keys = null;
      var index = -1;
      for (final var element : sent) {
        index++;
        if (element == null) {
          nulls = with(nulls, nullAt(index, listed));
          continue;
        }
        if (code != null && nothing(element, code)) continue;
        // A key sent as a value that does not convert into the held key's type is refused there.
        final Object value;
        try {
          value = named(sentKey.apply(element));
        } catch (final RefusedValueException refused) {
          keys = with(keys, new RefusedValueException(at(index, listed), refused.getReason()));
          continue;
        }
        if (value == null) {
          added = with(added, element);
          addedAt = with(addedAt, index);
          continue;
        }
        final var match = byKey.put(value, TAKEN);
        if (match == TAKEN) {
          keys = with(
            keys,
            new RefusedValueException(
              at(index, listed),
              ApplyWording.keySentTwice(firstSent(sent, value, listed, code))
            )
          );
          continue;
        }
        if (match == null) {
          keys = with(keys, new RefusedValueException(at(index, listed), ApplyWording.keyUnknown()));
          continue;
        }
        pairs[2 * count] = match;
        pairs[2 * count + 1] = element;
        indices[count++] = index;
      }
      // A held element a sent key took is matched; one of no key, or of a key not sent, is removed.
      List<H> removed = null;
      if (heldKeys != null) {
        var place = 0;
        for (final var element : held) {
          final var value = heldKeys[place++];
          if (value == null || byKey.get(value) != TAKEN) removed = with(removed, element);
        }
      }
      // Lists no caller changes, handed over as they are.
      final var matching = new Matching<H, S>(
        collection(),
        pairs,
        indices,
        count,
        added == null ? List.of() : added,
        addedAt == null ? List.of() : addedAt,
        removed == null ? List.of() : removed
      );
      if (nulls != null) matching.refused.addAll(nulls);
      if (keys != null) matching.refused.addAll(keys);
      return matching;
    }

    /** {@code list} with {@code element} added, a new list where {@code list} is null. */
    private static <T> List<T> with(final List<T> list, final T element) {
      final var into = list != null ? list : new ArrayList<T>();
      into.add(element);
      return into;
    }
  }

  /**
   * How the elements of collection {@code path} are matched by {@code key}, as {@code Order.lines}
   * by {@code id}: {@code heldKey} reads it from a held element, of class {@code element}, and
   * {@code sentKey}, named {@code sentName}, from a sent one, of class {@code sentElement}, whose
   * collection is {@code sentPath}. Where {@code zeroIsNone}, a side of the key is primitive, and a
   * key of 0 names no element on either side, as a persistence provider reads an unsaved one: a
   * held element of key 0 is matched by none, and a sent one is new.
   */
  public static <H, S> Key<H, S> key(
    final String field,
    final String path,
    final String sentPath,
    final String sentElement,
    final String element,
    final String key,
    final String sentName,
    final Function<? super H, ?> heldKey,
    final Function<? super S, ?> sentKey,
    final boolean zeroIsNone
  ) {
    return new Key<>(
      field,
      path,
      sentPath,
      sentElement,
      element,
      key,
      sentName,
      heldKey,
      sentKey,
      null,
      null,
      null,
      zeroIsNone
    );
  }

  /**
   * How the elements of an {@code each} written as {@code word} are matched where its mapper, as a
   * refusal names it, has no {@code matching}: an {@code update} is refused, naming {@code line} to
   * add, and a {@code replace} replaces every element.
   */
  public static <H, S> Key<H, S> unkeyed(
    final String field,
    final String path,
    final String sentPath,
    final String sentElement,
    final String element,
    final String word,
    final String mapper,
    final String line
  ) {
    return new Key<>(field, path, sentPath, sentElement, element, null, null, null, null, word, mapper, line, false);
  }

  /**
   * {@code value}, a key, or null where it names no element: where {@code zeroIsNone}, a side of
   * the key is primitive, and its 0 is an unsaved element's, as a persistence provider reads it.
   */
  public static Object named(final Object value, final boolean zeroIsNone) {
    if (!zeroIsNone) return value;
    return switch (value) {
      case Long l when l == 0L -> null;
      case Integer i when i == 0 -> null;
      case Short s when s == 0 -> null;
      case Byte b when b == 0 -> null;
      case null, default -> value;
    };
  }

  private static final Object[] NO_PAIRS = {};
  private static final int[] NO_INDICES = {};

  /** The held element of matched pair {@code i}. */
  @SuppressWarnings("unchecked")
  private H heldAt(final int i) {
    return (H) pairs[2 * i];
  }

  /** The sent element of matched pair {@code i}. */
  @SuppressWarnings("unchecked")
  private S sentAt(final int i) {
    return (S) pairs[2 * i + 1];
  }

  /** What a key sent once stands for in the map of held elements by key. */
  private static final Object TAKEN = new Object();

  private final String collection;
  private boolean listed = true;
  // The values refused so far, each named inside the sent collection, which build throws together.
  private final List<RefusedValueException> refused = new ArrayList<>();
  private boolean replacing;
  private boolean sentNull;
  private boolean writesInPlace;
  private boolean selfDeciding;
  private Writes early;
  // The hash of each matched element of a set telling its elements apart by the elements
  // themselves, taken before the change writes into it; null for every other collection.
  private Map<Object, Integer> hashes;
  // Each matched held element at 2i and the sent element at 2i + 1, and the sent one's place at
  // indices[i], for i below count.
  private final Object[] pairs;
  private final int[] indices;
  private final int count;
  private final List<S> added;
  private final List<Integer> addedAt;
  private final List<H> removed;

  private Matching(
    final String collection,
    final Object[] pairs,
    final int[] indices,
    final int count,
    final List<S> added,
    final List<Integer> addedAt,
    final List<H> removed
  ) {
    this.collection = collection;
    this.pairs = pairs;
    this.indices = indices;
    this.count = count;
    this.added = added;
    this.addedAt = addedAt;
    this.removed = removed;
  }

  /**
   * How the writes into one matched held element are worked out: from the sent element, added to
   * the writes it is handed.
   *
   * @param <H> a held element
   * @param <S> a sent element
   */
  @FunctionalInterface
  public interface Change<H, S> {
    /** Works out the writes of {@code sent} into {@code held}, adding them to {@code writes}. */
    void prepare(H held, S sent, Writes writes);
  }

  /**
   * Runs {@code change} on each matched pair, a held element and the sent one, which adds the
   * writes into the held element to {@code writes}; a value it refuses is named inside the sent
   * collection, at the element's place, as {@code lines[0].quantity}. The writes into the elements
   * of a set telling them apart by the elements themselves are gathered apart instead, to be made
   * before every other write, so the set can be asked what it makes of them.
   */
  public void prepare(final Change<? super H, ? super S> change, final Writes writes) {
    final var into = selfDeciding ? Writes.undoable() : writes;
    final var before = into.size();
    if (selfDeciding) {
      if (hashes == null) hashes = new IdentityHashMap<>();
      for (var i = 0; i < count; i++) hashes.put(heldAt(i), heldAt(i).hashCode());
    }
    for (var i = 0; i < count; i++) {
      final var made = ContainerCopy.referencesOpen();
      if (made != null) made.enterElement(collection, position(indices[i]));
      try {
        change.prepare(heldAt(i), sentAt(i), into);
      } catch (final RefusedValueException one) {
        refused.add(placed(one, indices[i]));
      } catch (final RuntimeException failure) {
        throw Changes.failed(refused, failure);
      } finally {
        if (made != null) made.leaveElement();
      }
    }
    writesInPlace = into.size() > before || into.madeAny();
    if (selfDeciding && writesInPlace) early = into;
  }

  /**
   * How a matched held element's change is checked, with no write gathered: every value read and
   * converted, every getter called and every refusal made, as {@link Change} works it out, each
   * value it would write stored in {@code values} from {@code at} on, or {@link #UNSENT} where an
   * update sends none.
   *
   * @param <H> a held element
   * @param <S> a sent element
   */
  @FunctionalInterface
  public interface Check<H, S> {
    /** Checks the change of {@code sent} into {@code held}: whether it writes anything. */
    boolean check(H held, S sent, Object[] values, int at);
  }

  /**
   * How a matched held element's change, checked already, is written: the values its check stored
   * in {@code values} from {@code at} on set, reading nothing sent again.
   *
   * @param <H> a held element
   * @param <S> a sent element
   */
  @FunctionalInterface
  public interface Write<H, S> {
    /**
     * Writes into {@code held} the values stored from {@code at} on; {@code sent}, the element they
     * were worked out of, gives the generated code the types of those values, and is not read.
     */
    void write(H held, S sent, Object[] values, int at);
  }

  /**
   * What a {@link Check} stores for a value an update does not send, which its write leaves out.
   */
  public static final Object UNSENT = new Object();

  /** What a write made for every matched element puts back: nothing, since it is never undone. */
  private static final Runnable KEPT = () -> {};

  /**
   * As {@link #prepare(Change, Writes)}, for elements whose change only copies sent values: each
   * matched pair is checked by {@code check}, which stores the {@code slots} values it would write
   * in one array for every pair, every refusal made as {@link #prepare(Change, Writes)} makes it,
   * and one write added to {@code writes} sets every pair's values through {@code write}, in their
   * order, in place of a write per property. Everything sent is read before that write is made. A
   * set telling its elements apart by the elements themselves, and writes that may be undone, are
   * worked out by {@code change}, as there.
   */
  public void prepare(
    final Change<? super H, ? super S> change,
    final Check<? super H, ? super S> check,
    final Write<? super H, ? super S> write,
    final int slots,
    final Writes writes
  ) {
    // Writes that may be undone each put back the value they replaced, which only a write per
    // property remembers.
    if (selfDeciding || writes.isUndoable()) {
      prepare(change, writes);
      return;
    }
    final var values = new Object[count * slots];
    var any = false;
    for (var i = 0; i < count; i++) {
      final var made = ContainerCopy.referencesOpen();
      if (made != null) made.enterElement(collection, position(indices[i]));
      try {
        any |= check.check(heldAt(i), sentAt(i), values, i * slots);
      } catch (final RefusedValueException one) {
        refused.add(placed(one, indices[i]));
      } catch (final RuntimeException failure) {
        throw Changes.failed(refused, failure);
      } finally {
        if (made != null) made.leaveElement();
      }
    }
    writesInPlace = any;
    if (any) writes.add(() -> {
      for (var i = 0; i < count; i++) write.write(heldAt(i), sentAt(i), values, i * slots);
      return KEPT;
    });
  }

  /** Whether a {@code replace} made this matching. */
  boolean replacing() {
    return replacing;
  }

  /** Whether the collection sent was null. */
  boolean sentNull() {
    return sentNull;
  }

  /**
   * The elements a {@code replace} leaves, in the order they were sent: each held element a sent
   * key matches at the sent one's place, and each of {@code made}, built of a sent element with no
   * key, at that element's place; null for an {@code update}.
   */
  @SuppressWarnings("unchecked")
  <E> List<E> inSentOrder(final List<? extends E> made) {
    if (!replacing || made.size() != added.size()) return null;
    final var slots = new Object[count + added.size()];
    for (var i = 0; i < count; i++) slots[indices[i]] = heldAt(i);
    for (var i = 0; i < made.size(); i++) slots[addedAt.get(i)] = made.get(i);
    final var order = new ArrayList<E>(slots.length);
    for (final var slot : slots) order.add((E) slot);
    return order;
  }

  /** Whether {@link #prepare} added a write into a held element. */
  boolean writesInPlace() {
    return writesInPlace;
  }

  /**
   * The writes into the matched elements of a set telling its elements apart by the elements
   * themselves, to be made before every other write, or null.
   */
  Writes early() {
    return early;
  }

  /**
   * Whether {@code held}, its matched elements now written, has to take its elements again to find
   * them: a hash of one changed, or its order no longer holds.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  boolean moved(final Collection<?> held) {
    if (hashes != null) for (final var entry : hashes.entrySet()) {
      if (entry.getKey().hashCode() != entry.getValue()) return true;
    }
    if (!(held instanceof SortedSet<?> sorted)) return false;
    final var order = (Comparator<Object>) (sorted.comparator() != null
      ? sorted.comparator()
      : (Comparator) Comparator.naturalOrder());
    Object last = null;
    var first = true;
    for (final var element : sorted) {
      if (!first && order.compare(last, element) > 0) return true;
      last = element;
      first = false;
    }
    return false;
  }

  /** This matching, its elements named by their index where {@code sent} is a list. */
  private Matching<H, S> listed(final Collection<?> sent) {
    listed = Key.listed(sent);
    return this;
  }

  /** Where an element at {@code index} was sent: the index in a list, and none in a set. */
  private Integer position(final int index) {
    return listed ? index : null;
  }

  /**
   * {@code refused}, named inside the sent collection: at the element's {@code index} in a list,
   * and by the collection alone otherwise.
   */
  private RefusedValueException placed(final RefusedValueException refused, final int index) {
    return (listed ? refused.at(index) : refused).under(collection);
  }

  /**
   * This matching of elements {@code held} holds: one telling its elements apart by the elements
   * themselves where it is a sorted set, or a set of elements with an {@code equals} or a {@code
   * hashCode} of their own.
   */
  private Matching<H, S> heldIn(final Collection<?> held) {
    selfDeciding =
      held instanceof SortedSet<?> ||
      (held instanceof Set<?> && !held.isEmpty() && !identity(held.iterator().next().getClass()));
    return this;
  }

  /** Whether elements of {@code type} keep the equals and hashCode of Object. */
  static boolean identity(final Class<?> type) {
    try {
      return (
        type.getMethod("equals", Object.class).getDeclaringClass() == Object.class &&
        type.getMethod("hashCode").getDeclaringClass() == Object.class
      );
    } catch (final NoSuchMethodException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * What {@code make} builds of each sent element with no key, in order; a value it refuses is
   * named inside the sent collection, at the element's place. Every element is built, and then
   * every value refused in this collection, by the matching, by {@link #prepare} or here, is thrown
   * together, in that order.
   *
   * @throws RefusedValueException holding each value refused in the collection
   */
  public <T> List<T> build(final Function<? super S, ? extends T> make) {
    final var made = new ArrayList<T>(added.size());
    for (var i = 0; i < added.size(); i++) {
      final var references = ContainerCopy.referencesOpen();
      if (references != null) references.enterElement(collection, position(addedAt.get(i)));
      try {
        made.add(make.apply(added.get(i)));
      } catch (final RefusedValueException one) {
        refused.add(placed(one, addedAt.get(i)));
      } catch (final RuntimeException failure) {
        throw Changes.failed(refused, failure);
      } finally {
        if (references != null) references.leaveElement();
      }
    }
    Changes.refuse(refused);
    return made;
  }

  /** Each held element a sent key matches, with the sent element. */
  public List<Pair<H, S>> matched() {
    final var matched = new ArrayList<Pair<H, S>>(count);
    for (var i = 0; i < count; i++) matched.add(new Pair<>(heldAt(i), sentAt(i), indices[i]));
    return matched;
  }

  /** The sent elements with no key, which are new. */
  public List<S> added() {
    return added;
  }

  /** The held elements a {@code replace} removes. */
  public List<H> removed() {
    return removed;
  }

  /**
   * Tells the container policy what writing these elements into collection {@code property} of
   * {@code owner}, which holds {@code collection}, did, once they are written: members added or
   * removed, or put in another order the persistence mapping stores, and the held elements written
   * into, so a persistence module can increment the owner's version.
   */
  public void changed(final Object owner, final String property, final Object collection, final boolean reordered) {
    if (!ContainerCopy.tracksChanges()) return;
    final var inPlace = new ArrayList<Object>(count);
    for (var i = 0; i < count; i++) inPlace.add(heldAt(i));
    final var members =
      !added.isEmpty() || !removed.isEmpty() || (reordered && ContainerCopy.orderStored(owner, property));
    ContainerCopy.changed(owner, property, collection, members, inPlace);
  }
}

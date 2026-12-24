package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.internal.Beans;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.BiConsumer;

/**
 * Merges a collection of entities by identifier: a converted element whose identifier matches an
 * element the collection holds is written into that element in place, a new one is added, and a
 * held element nothing matches is removed. Clearing and refilling would keep the collection but
 * replace every element, which a provider writes as a DELETE and an INSERT per row, and which it
 * refuses at flush for a new instance carrying the identifier of a managed one.
 *
 * <ul>
 *   <li>An element's identifier is read from the converted element, so whatever the element
 *       conversion writes into it is what is matched. Where it carries none, as an edit mapper
 *       writes no generated identifier, it is read from the source's element it was converted from,
 *       its property of the identifier's name. An element with neither, or with a primitive
 *       identifier at its default, is new.
 *   <li>A non-null identifier that matches nothing is new where the identifier is assigned, and
 *       refused where it is generated, since the provider assigns a new row's generated identifier.
 *       Two converted elements carrying one identifier are refused, and so are two sent elements
 *       carrying different identifiers that a set kept one of because they converted equal.
 *   <li>The elements are matched in the check that runs before the first write, which follows each
 *       matched element into its own collections, so a refusal at any depth is made before anything
 *       is written. A collection the provider has not loaded is loaded there, so its refusals come
 *       before the first write too. Outside its session it cannot be loaded, and core writes the
 *       property through its setter, as without this module.
 *   <li>Matched elements are written first; the collection then drops what nothing matched before
 *       it takes a new element. A list ends in the converted collection's order. A collection that
 *       already holds the merged elements, in that order for a list and each where it looks for it
 *       for any other, is left untouched, so an unchanged collection leaves its owner clean; any
 *       other is cleared and given the merged elements again, held ones directly and new ones as
 *       the write adds them, which also files each element of a set under its current hash.
 * </ul>
 *
 * <p>Anything this does not apply to is written as the standard refill writes it: a map, elements
 * whose conversion cannot write one into another in place, a collection holding or given an element
 * that is no entity with a readable identifier, and a write in which no element matches, where the
 * merge and the refill are the same.
 */
final class IdMerge {

  /** Stands in the index for an identifier a converted element has already taken. */
  private static final Object CLAIMED = new Object();

  /** What a check hands the refill of a write the merge does not apply to. */
  private static final Object STANDARD = new Object();

  /**
   * What Hibernate throws for a lazy collection read outside its session, named rather than linked,
   * so the module needs no provider at compile time.
   */
  private static final String OUTSIDE_SESSION = "org.hibernate.LazyInitializationException";

  private IdMerge() {}

  /**
   * Matches the write's elements before anything is written, refusing a write the merge would
   * refuse, and answers the match for the refill of the same write. A held collection the provider
   * has not loaded is loaded here, which costs no query the refill would not issue reading it, so
   * its elements are matched, and refused, before the first write as every other's are.
   */
  static Object check(final ContainerCopy.Refill refill) {
    if (refill.held() instanceof Collection<?> held && !LoadStates.loaded(held) && !loads(held)) return STANDARD;
    final var plan = plan(refill);
    return plan == null ? STANDARD : plan;
  }

  /**
   * Loads {@code held} by reading it, and answers whether it could be. A lazy collection outside
   * its session cannot, and the refill then writes the property through its setter, as without this
   * module. Anything else reading it throws, such as a database error, reaches the caller.
   */
  private static boolean loads(final Collection<?> held) {
    try {
      held.iterator().hasNext();
      return true;
    } catch (final RuntimeException failed) {
      if (outsideSession(failed)) return false;
      throw failed;
    }
  }

  /**
   * Whether {@code failed} is a provider's refusal to read a lazy collection outside its session.
   */
  private static boolean outsideSession(final RuntimeException failed) {
    for (Class<?> type = failed.getClass(); type != null; type = type.getSuperclass()) if (
      type.getName().equals(OUTSIDE_SESSION)
    ) return true;
    return false;
  }

  /**
   * What a write did to the collection held: whether its members changed, the collection then
   * holding other elements or the same ones in another order, and the held elements it wrote in
   * place, whose own state may have changed.
   *
   * @param members whether the members changed
   * @param inPlace the held elements written in place
   */
  record Change(boolean members, List<Object> inPlace) {
    /** Whether the write may have changed the collection, in its members or in an element. */
    boolean any() {
      return members || !inPlace.isEmpty();
    }
  }

  /**
   * Writes {@code refill}, merged by identifier where it applies and refilled where not, and
   * answers what it did to the collection held. The members a refill without a merge leaves are
   * compared with the ones before only where {@code tracked} asks, since that copies them first.
   */
  static Change refill(final ContainerCopy.Refill refill, final boolean tracked) {
    final var prepared = refill.prepared();
    final var plan =
      prepared == STANDARD ? null : prepared instanceof Plan known && known.fits(refill) ? known : plan(refill);
    if (plan != null) return write(refill, plan);
    final var before = tracked ? members(refill.held()) : null;
    refill.standard();
    return new Change(before == null || !sameMembers(before, refill.held()), List.of());
  }

  /**
   * The elements {@code held} holds, in its order, or null where it is not a collection the
   * provider has loaded, whose members are not read.
   */
  private static List<Object> members(final Object held) {
    return held instanceof Collection<?> collection && LoadStates.loaded(collection)
      ? new ArrayList<>(collection)
      : null;
  }

  /**
   * Whether {@code held} holds the elements {@code before} lists, the very instances: in the same
   * order for any collection but a set, whose order is not its own.
   */
  private static boolean sameMembers(final List<Object> before, final Object held) {
    if (!(held instanceof Collection<?> after) || after.size() != before.size()) return false;
    if (after instanceof Set<?>) {
      final var known = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>(before.size() * 2));
      known.addAll(before);
      for (final var element : after) if (!known.contains(element)) return false;
      return true;
    }
    final Iterator<?> elements = after.iterator();
    for (final var element : before) if (elements.next() != element) return false;
    return true;
  }

  /**
   * The match of a write's converted elements to its held ones: the collection held, the converted
   * container it was planned for, the converted elements in the order they are written, the held
   * element each matched by its position among them, how many matched, and the source's elements by
   * the same positions where they are known, or null.
   */
  private record Plan(
    Collection<?> held,
    Object incoming,
    List<?> elements,
    Object[] matched,
    int matches,
    List<?> sent
  ) {
    /** Whether this is the match of {@code refill}'s containers. */
    boolean fits(final ContainerCopy.Refill refill) {
      return refill.held() == held && refill.incoming() == incoming;
    }

    /**
     * The source's element the converted element at {@code position} was converted from, or null.
     */
    Object sentAt(final int position) {
      return sent == null ? null : sent.get(position);
    }
  }

  /**
   * Matches the converted elements to the held ones, and checks each match's own write, refusing
   * what the merge refuses. Null where the merge does not apply or nothing matches, so the standard
   * refill is the write.
   */
  private static Plan plan(final ContainerCopy.Refill refill) {
    if (!refill.writesElements()) return null;
    if (
      !(refill.held() instanceof Collection<?> held) || !(refill.incoming() instanceof Collection<?> incoming)
    ) return null;
    // Each converted element beside the source's element it was converted from. A list converted
    // into a list of as many elements lines up element by element; elsewhere, where no converted
    // element carries an identifier, as no edit mapper writes a generated one, each sent element
    // is converted again beside the one it came from, and where one does, as an assigned identifier
    // is written, each converted element is paired with the sent element naming the same one.
    List<?> elements = incoming instanceof List<?> list ? list : List.copyOf(withoutNulls(incoming));
    List<?> sent = aligned(refill, incoming);
    var reconverted = false;
    if (sent == null && !anyIdentified(refill, elements, null) && refill.sent() instanceof Collection<?> given) {
      final var converted = new ArrayList<Object>(given.size());
      final var from = new ArrayList<Object>(given.size());
      for (final var element : given) {
        from.add(element);
        converted.add(element == null ? null : refill.convertSent(element));
      }
      elements = converted;
      sent = from;
      reconverted = true;
    }
    if (sent == null && refill.sent() instanceof Collection<?> given) sent = pairedByIdentifier(
      refill,
      elements,
      given
    );
    if (!anyIdentified(refill, elements, sent)) return null;
    final var index = heldIndex(held);
    if (index == null) return null;
    final var matched = new Object[elements.size()];
    var matches = 0;
    for (var at = 0; at < elements.size(); at++) {
      final var element = elements.get(at);
      if (element == null) continue;
      final var identifier = identifierOf(element);
      if (identifier == Identifiers.NONE) return null;
      final var id = keyOf(refill, identifier, element, sent == null ? null : sent.get(at));
      if (id == null) continue;
      final var found = index.put(id, CLAIMED);
      if (found == CLAIMED) throw refill.refused(twice(id, identifier));
      if (found == null) {
        if (identifier.generated()) throw refill.refused(unknown(id, identifier));
        continue;
      }
      matched[at] = found;
      matches++;
    }
    if (reconverted) refuseEqualNew(refill, elements, matched);
    else refuseCollapsed(refill, incoming);
    if (matches == 0) return null;
    final var plan = new Plan(held, incoming, elements, matched, matches, sent);
    for (var at = 0; at < elements.size(); at++) {
      final var kept = matched[at];
      final var element = elements.get(at);
      if (kept != null && kept != element) refill.checkElement(kept, element, plan.sentAt(at));
    }
    return plan;
  }

  /**
   * The identifier {@code converted} is matched by: the one it carries, else the value {@code
   * sent}, the source's element it was converted from, has for each identifier property, which no
   * conversion of an edit mapper writes into it. Null where neither has one.
   */
  private static Object keyOf(
    final ContainerCopy.Refill refill,
    final Identifiers.Identifier identifier,
    final Object converted,
    final Object sent
  ) {
    final var carried = identifier.of(converted);
    if (carried != null || sent == null) return carried;
    return identifier.sentBy(name -> refill.sentValue(sent, name));
  }

  /**
   * The source's elements, by the positions of {@code elements}, the converted ones, each the one
   * of {@code given} naming the identifier the converted element carries, through its properties of
   * the identifier properties' names; null at a position no sent element names, or where the
   * converted element carries none.
   */
  private static List<Object> pairedByIdentifier(
    final ContainerCopy.Refill refill,
    final List<?> elements,
    final Collection<?> given
  ) {
    final var bySent = new HashMap<Identifiers.Identifier, Map<Object, Object>>();
    final var paired = new ArrayList<Object>(elements.size());
    for (final var element : elements) {
      final var identifier = element == null ? Identifiers.NONE : identifierOf(element);
      final var id = identifier == Identifiers.NONE ? null : identifier.of(element);
      if (id == null) {
        paired.add(null);
        continue;
      }
      final var sentById = bySent.computeIfAbsent(identifier, named -> {
        final var byId = new HashMap<Object, Object>();
        for (final var sentElement : given) {
          if (sentElement == null) continue;
          final var sentId = named.sentBy(name -> refill.sentValue(sentElement, name));
          if (sentId != null) byId.putIfAbsent(sentId, sentElement);
        }
        return byId;
      });
      paired.add(sentById.get(id));
    }
    return paired;
  }

  /** The elements of {@code incoming} other than null, in its order. */
  private static List<Object> withoutNulls(final Collection<?> incoming) {
    final var elements = new ArrayList<Object>(incoming.size());
    for (final var element : incoming) if (element != null) elements.add(element);
    return elements;
  }

  /**
   * The held elements by identifier, or null where the merge does not apply because an element is
   * no entity with a readable identifier.
   */
  private static Index heldIndex(final Collection<?> held) {
    final var index = new Index(held.size());
    for (final var element : held) {
      if (element == null) continue;
      final var identifier = identifierOf(element);
      if (identifier == Identifiers.NONE) return null;
      final var id = identifier.of(element);
      if (id != null) index.put(id, element);
    }
    return index;
  }

  /**
   * The source's elements, by the positions of the converted ones, where they line up: a list
   * converted into a list of as many elements, element by element. Null otherwise.
   */
  private static List<?> aligned(final ContainerCopy.Refill refill, final Collection<?> incoming) {
    return refill.sent() instanceof List<?> sent && incoming instanceof List<?> && sent.size() == incoming.size()
      ? sent
      : null;
  }

  /**
   * Refuses a converted set that kept one of two sent elements carrying different identifiers,
   * because the two converted equal: written as it stands, the held element the dropped one names
   * would be removed. Each sent element is converted again to read its identifier, which only a set
   * holding fewer elements than were sent costs.
   */
  private static void refuseCollapsed(final ContainerCopy.Refill refill, final Collection<?> incoming) {
    if (!(incoming instanceof Set<?> set) || !(refill.sent() instanceof Collection<?> sent)) return;
    if (sent.size() <= set.size()) return;
    final var kept = new Index(set.size());
    for (final var element : set) {
      if (element == null) continue;
      final var id = identifierOf(element).of(element);
      if (id != null) kept.put(id, element);
    }
    for (final var element : sent) {
      if (element == null) continue;
      final var converted = refill.convertSent(element);
      if (converted == null) continue;
      final var identifier = identifierOf(converted);
      final var id = identifier.of(converted);
      if (id == null || kept.get(id) != null) continue;
      Object survivor = null;
      for (final var held : set) if (converted.equals(held)) survivor = held;
      throw refill.refused(collapsed(id, survivor == null ? null : identifierOf(survivor).of(survivor), identifier));
    }
  }

  /**
   * Refuses two new elements equal to each other, where the write fills a set: {@code elements} are
   * the sent elements converted one by one, and an element {@code matched} pairs with no held one
   * goes into the set as it was converted, so two equal ones would be one to the set and the other
   * lost. Equality of matched elements is asked once they are written, in {@link #write}, since a
   * held element's identifier, which no conversion carries, may decide it.
   */
  private static void refuseEqualNew(
    final ContainerCopy.Refill refill,
    final List<?> elements,
    final Object[] matched
  ) {
    if (!(refill.held() instanceof Set<?>)) return;
    final var added = HashSet.newHashSet(elements.size());
    for (var at = 0; at < elements.size(); at++) {
      final var element = elements.get(at);
      if (element == null || matched[at] != null) continue;
      if (!added.add(element)) throw refill.refused(newEqual(identifierOf(element)));
    }
  }

  /** Writes the merge {@code plan} matched. */
  private static Change write(final ContainerCopy.Refill refill, final Plan plan) {
    final var held = plan.held();
    final var elements = plan.elements();
    final var matched = plan.matched();
    final var inPlace = new ArrayList<Object>(plan.matches());
    // A set is asked what it makes of its elements once the matched ones are written, so the values
    // each held before are kept to put back on a clash.
    final var before = held instanceof Set<?> ? new ArrayList<Snapshot>(plan.matches()) : null;
    for (var at = 0; at < elements.size(); at++) {
      final var kept = matched[at];
      final var element = elements.get(at);
      if (kept == null || kept == element) continue;
      if (before != null) before.add(Snapshot.of(kept));
      refill.writeElement(kept, element, plan.sentAt(at));
      inPlace.add(kept);
    }
    if (held instanceof Set<?> set && clashes(set, plan)) {
      if (before.stream().allMatch(Objects::nonNull)) for (final var snapshot : before) snapshot.putBack();
      throw refill.refused(becameEqual());
    }
    if (
      plan.matches() == held.size() && plan.matches() == elements.size() && holdsAlready(held, matched)
    ) return new Change(false, inPlace);
    held.clear();
    for (var at = 0; at < elements.size(); at++) {
      final var kept = matched[at];
      if (kept != null) refill.keep(kept);
      else if (elements.get(at) != null) refill.add(elements.get(at));
    }
    return new Change(true, inPlace);
  }

  /**
   * Whether two of the elements {@code held}, a set, is to hold once the matched ones are written
   * are equal, by the set's own measure: it would keep one of them, and the other's row would be
   * removed. The matched elements are asked with their identifiers as they are held, which is why
   * this waits for their writes.
   */
  @SuppressWarnings("unchecked")
  private static boolean clashes(final Set<?> held, final Plan plan) {
    final Set<Object> finals =
      held instanceof SortedSet<?> sorted
        ? new TreeSet<>((Comparator<Object>) sorted.comparator())
        : HashSet.newHashSet(plan.elements().size());
    for (var at = 0; at < plan.elements().size(); at++) {
      final var element = plan.matched()[at] != null ? plan.matched()[at] : plan.elements().get(at);
      if (element != null && !finals.add(element)) return true;
    }
    return false;
  }

  /**
   * The values a held element had, before a write in place, for each property with a getter and a
   * setter, to put back through the setters. None where a property holds a collection or a map,
   * which a write may refill in place, where its setter would not undo it.
   */
  private record Snapshot(Object element, List<BiConsumer<Object, Object>> setters, List<Object> values) {
    static Snapshot of(final Object element) {
      final var type = Beans.persistentClassOf(element);
      final var names = Beans.propertyNames(type);
      final var setters = new ArrayList<BiConsumer<Object, Object>>(names.length);
      final var values = new ArrayList<Object>(names.length);
      for (final var name : names) {
        final var setter = Beans.capturedWriter(type, name);
        if (setter == null) continue;
        final var value = Beans.readProperty(element, name);
        if (value instanceof Collection<?> || value instanceof Map<?, ?>) return null;
        setters.add(setter);
        values.add(value);
      }
      return new Snapshot(element, setters, values);
    }

    void putBack() {
      for (var i = 0; i < setters.size(); i++) setters.get(i).accept(element, values.get(i));
    }
  }

  /**
   * Whether any converted element is an entity matched by an identifier, its own or, by the same
   * position in {@code sent} where that is known, its source element's.
   */
  private static boolean anyIdentified(final ContainerCopy.Refill refill, final List<?> elements, final List<?> sent) {
    for (var at = 0; at < elements.size(); at++) {
      final var element = elements.get(at);
      if (element == null) continue;
      final var identifier = identifierOf(element);
      if (identifier == Identifiers.NONE) continue;
      if (keyOf(refill, identifier, element, sent == null ? null : sent.get(at)) != null) return true;
    }
    return false;
  }

  private static Identifiers.Identifier identifierOf(final Object element) {
    return Identifiers.of(Beans.persistentClassOf(element));
  }

  /**
   * Whether {@code held}, every element of which a converted one matched, holds the merged elements
   * where it would put them: a list, or any collection but a set, in the converted collection's
   * order, and a set each element where it looks for it, so none sits under a hash its write
   * changed.
   */
  private static boolean holdsAlready(final Collection<?> held, final Object[] matched) {
    if (held instanceof Set<?> set) {
      for (final var element : matched) if (!set.contains(element)) return false;
      return true;
    }
    final Iterator<?> elements = held.iterator();
    for (final var element : matched) if (!elements.hasNext() || elements.next() != element) return false;
    return true;
  }

  /**
   * Identifiers to the elements carrying them, open-addressed over two arrays, so matching
   * allocates no entry per element. Sized for the elements expected at half load, and doubled past
   * three quarters, which only identifiers sent for new elements reach.
   */
  private static final class Index {

    private Object[] keys;
    private Object[] values;
    private int size;

    Index(final int expected) {
      final var capacity = Integer.highestOneBit(Math.max(2, expected * 2) - 1) << 1;
      keys = new Object[capacity];
      values = new Object[capacity];
    }

    /** What is filed under {@code key}, or null. */
    Object get(final Object key) {
      final var mask = keys.length - 1;
      for (var slot = spread(key.hashCode()) & mask; keys[slot] != null; slot = (slot + 1) & mask) if (
        keys[slot].equals(key)
      ) return values[slot];
      return null;
    }

    /** Files {@code value} under {@code key}, answering what was filed there before, or null. */
    Object put(final Object key, final Object value) {
      final var mask = keys.length - 1;
      for (var slot = spread(key.hashCode()) & mask; ; slot = (slot + 1) & mask) {
        if (keys[slot] == null) {
          keys[slot] = key;
          values[slot] = value;
          if (++size * 4 > keys.length * 3) grow();
          return null;
        }
        if (keys[slot].equals(key)) {
          final var previous = values[slot];
          values[slot] = value;
          return previous;
        }
      }
    }

    private void grow() {
      final var oldKeys = keys;
      final var oldValues = values;
      keys = new Object[oldKeys.length * 2];
      values = new Object[oldKeys.length * 2];
      size = 0;
      for (var i = 0; i < oldKeys.length; i++) if (oldKeys[i] != null) put(oldKeys[i], oldValues[i]);
    }

    private static int spread(final int hash) {
      return hash ^ (hash >>> 16);
    }
  }

  private static String twice(final Object id, final Identifiers.Identifier identifier) {
    return (
      "Two converted elements carry the identifier " +
      id +
      " of " +
      identifier.entity() +
      ", and a held element can take the values of only one. Send each element once."
    );
  }

  private static String unknown(final Object id, final Identifiers.Identifier identifier) {
    return (
      "A converted element carries the identifier " +
      id +
      ", which no element the collection holds has, and the identifier of " +
      identifier.entity() +
      " is generated, so a new element cannot arrive with one. Send a new element without an" +
      " identifier, or the identifier of an element the collection holds."
    );
  }

  private static String collapsed(
    final Object dropped,
    final Object survivor,
    final Identifiers.Identifier identifier
  ) {
    return (
      "The sent elements carrying the identifiers " +
      dropped +
      " and " +
      survivor +
      " converted into equal values of " +
      identifier.entity() +
      ", and the set keeps one of them, so the element carrying " +
      dropped +
      " would be removed. Give " +
      identifier.entity() +
      " an equals two different rows never share, such as one over its identifier."
    );
  }

  private static String newEqual(final Identifiers.Identifier identifier) {
    return (
      "Two of the elements sent with no identifier converted into equal values of " +
      identifier.entity() +
      ", and the set keeps one of them, so the other would be lost. Give " +
      identifier.entity() +
      " an equals under which an element no row carries yet equals only itself."
    );
  }

  private static String becameEqual() {
    return (
      "Written in place, two of its elements would be equal, and the set would keep one of them. Give" +
      " the element class an equals two different rows never share, such as one over its identifier."
    );
  }
}

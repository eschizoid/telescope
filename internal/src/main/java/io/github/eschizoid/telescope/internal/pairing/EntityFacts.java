package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * What a persistence mapping says of a class, as telescope-jpa answers it, and the decisions a
 * mapper of {@code map(...).to(...)} and one of {@code apply(...).to(...)} take from it alike, on
 * the runtime path and in the processor.
 *
 * <p>A property the persistence mapping fills is written by neither mapper and needs no word: an
 * identifier with a generator and a version, which the provider writes, and a back-reference, the
 * property a collection's {@code mappedBy} names on its elements, which the write of the collection
 * points at its owner. A property that refers to another entity is written from what the source
 * sends under its name: its identifier, or a value carrying the identifier under the identifier's
 * name.
 *
 * @param <T> the world's type handle
 */
public interface EntityFacts<T> {
  /**
   * Whether {@code property} of {@code owner} holds what its persistence mapping generates, an
   * identifier with a generator or a version.
   */
  boolean generated(T owner, String property);

  /**
   * Whether {@code property} of {@code owner} is the version its persistence provider increments,
   * which no word may write. None where the persistence mapping is not known.
   */
  default boolean version(final T owner, final String property) {
    return false;
  }

  /**
   * How {@code property} of {@code owner} refers to another entity by identifier, or null where it
   * does not.
   */
  Reference<T> reference(T owner, String property);

  /**
   * The property the elements of {@code owner}'s collection {@code collection} point back at {@code
   * owner} by, as its {@code mappedBy} names it, or null where none does.
   */
  String mappedBy(T owner, String collection);

  /**
   * Whether {@code property} of {@code owner} may be the one a collection's {@code mappedBy} names:
   * the owning side of a relation. Where it may not, the class it holds is not opened to look for
   * such a collection. True where this world cannot tell.
   */
  default boolean joins(final T owner, final String property) {
    return true;
  }

  /**
   * A property that refers to an entity, written from its identifier: the entity, its identifier
   * property, null where it has several, and that property's type.
   */
  record Reference<T>(T entity, String identifier, T identifierType) {}

  /** How a reference is written from the type a source sends for it. */
  enum Shape {
    /** The source is the identifier. */
    SENT,
    /** The source is a value carrying the identifier under the identifier's name. */
    CARRIED,
    /** The source names no entity a reference can be made to. */
    REFUSED,
  }

  /**
   * Whether a mapper building {@code target} may make a reference to another entity. It may not
   * only where every class the tree of {@code target} can hold is known and none of their
   * properties refers to one: the classes of its properties at any depth, the type arguments of
   * each, as the elements of a collection or the keys and values of a map, an array's component,
   * and the cases of a sealed type. Anything the tree leaves unsure answers that it may: a type
   * variable or a wildcard, a class with type parameters of its own, a class others can extend or
   * an interface that is not sealed, and a class of the application that is itself a collection, a
   * map or an optional. Known when the mapper is built, so a mapper that can make none opens no
   * check of the references a call makes.
   */
  static <T> boolean refersBelow(final PropertySystem<T> props, final EntityFacts<T> facts, final T target) {
    final var seen = new HashSet<String>();
    final var queue = new ArrayDeque<T>();
    queue.add(target);
    while (!queue.isEmpty()) {
      final var type = queue.poll();
      if (props.isPrimitive(type)) continue;
      if (props.isArrayType(type)) {
        queue.add(props.componentType(type));
        continue;
      }
      if (props.isTypeVariable(type) || props.isWildcard(type)) return true;
      queue.addAll(props.typeArguments(type));
      final var at = props.rawType(type);
      if (!props.isClassType(at)) return true;
      if (!seen.add(props.typeName(at))) continue;
      final var pkg = props.packageName(at);
      if (pkg.startsWith("java.") || pkg.startsWith("javax.") || props.isEnumType(at)) continue;
      if (
        !props.typeParameters(at).isEmpty() ||
        props.isSubtypeOf(at, PropertySystem.WellKnown.COLLECTION) ||
        props.isSubtypeOf(at, PropertySystem.WellKnown.MAP) ||
        props.isSubtypeOf(at, PropertySystem.WellKnown.OPTIONAL)
      ) return true;
      final var cases = props.permittedSubclasses(at);
      if (cases.isEmpty() && (props.isInterfaceType(at) || props.isAbstractType(at) || props.isExtendable(at))) {
        return true;
      }
      queue.addAll(cases);
      for (final var property : props.properties(at)) {
        if (facts.reference(at, property.name()) != null) return true;
        queue.add(property.member());
      }
    }
    return false;
  }

  /**
   * Whether a mapper converting {@code source} into {@code target} may make a reference to another
   * entity, asked only of what it converts: {@code target} and, below it, the class of each
   * property whose source property of the same name holds another class, through the elements of a
   * container and an array's component; a property holding the same class on both sides is handed
   * across, and nothing below it is made. Unsure, it answers that it may, as {@link #refersBelow(
   * PropertySystem, EntityFacts, Object)} does, and also for a property with no source property of
   * its name, which a word fills, that holds a class of the application, a list of them included.
   */
  static <T> boolean refersBelow(
    final PropertySystem<T> props,
    final EntityFacts<T> facts,
    final T source,
    final T target
  ) {
    final var seen = new HashSet<String>();
    final var queue = new ArrayDeque<List<T>>();
    queue.add(List.of(source, target));
    while (!queue.isEmpty()) {
      final var pair = queue.poll();
      final var from = pair.get(0);
      final var type = pair.get(1);
      if (props.isPrimitive(type) || props.sameType(from, type)) continue;
      if (props.isArrayType(type)) {
        if (!props.isArrayType(from)) return true;
        queue.add(List.of(props.componentType(from), props.componentType(type)));
        continue;
      }
      if (props.isTypeVariable(type) || props.isWildcard(type)) return true;
      final var at = props.rawType(type);
      if (!props.isClassType(at)) return true;
      final var pkg = props.packageName(at);
      if (pkg.startsWith("java.") || pkg.startsWith("javax.")) {
        if (props.isEnumType(at)) continue;
        final var arguments = props.typeArguments(type);
        final var given = props.isClassType(props.rawType(from)) ? props.typeArguments(from) : List.<T>of();
        if (arguments.size() != given.size()) return !arguments.isEmpty();
        for (var i = 0; i < arguments.size(); i++) queue.add(List.of(given.get(i), arguments.get(i)));
        continue;
      }
      if (props.isEnumType(at) || !seen.add(props.typeName(props.rawType(from)) + ">" + props.typeName(at))) continue;
      if (
        !props.typeParameters(at).isEmpty() ||
        props.isSubtypeOf(at, PropertySystem.WellKnown.COLLECTION) ||
        props.isSubtypeOf(at, PropertySystem.WellKnown.MAP) ||
        props.isSubtypeOf(at, PropertySystem.WellKnown.OPTIONAL) ||
        !props.permittedSubclasses(at).isEmpty() ||
        props.isInterfaceType(at) ||
        props.isAbstractType(at) ||
        props.isExtendable(at)
      ) return true;
      final var sent = new HashMap<String, T>();
      final var fromRaw = props.rawType(from);
      if (props.isClassType(fromRaw) && !props.isPrimitive(fromRaw)) {
        final var fromPkg = props.packageName(fromRaw);
        if (!fromPkg.startsWith("java.") && !fromPkg.startsWith("javax.")) {
          for (final var property : props.properties(fromRaw)) sent.put(property.name(), property.member());
        }
      }
      for (final var property : props.properties(at)) {
        if (facts.reference(at, property.name()) != null) return true;
        final var read = sent.get(property.name());
        if (read != null) queue.add(List.of(read, property.member()));
        else if (namesApplication(props, property.member())) return true;
      }
    }
    return false;
  }

  /**
   * Whether {@code type}, or a type argument or component of it at any depth, names a class of the
   * application other than an enum, or is left open.
   */
  private static <T> boolean namesApplication(final PropertySystem<T> props, final T type) {
    if (props.isPrimitive(type)) return false;
    if (props.isTypeVariable(type) || props.isWildcard(type)) return true;
    if (props.isArrayType(type)) return namesApplication(props, props.componentType(type));
    final var raw = props.rawType(type);
    if (!props.isClassType(raw)) return true;
    final var pkg = props.packageName(raw);
    if (!pkg.startsWith("java.") && !pkg.startsWith("javax.")) return !props.isEnumType(raw);
    for (final var argument : props.typeArguments(type)) if (namesApplication(props, argument)) return true;
    return false;
  }

  /**
   * Whether {@code property} of {@code owner} is a back-reference: its type is a class holding a
   * collection of {@code owner}'s class whose {@code mappedBy} names it.
   */
  static <T> boolean pointsBack(
    final PropertySystem<T> props,
    final EntityFacts<T> facts,
    final T owner,
    final String property
  ) {
    if (props.isRecordType(owner)) return false;
    T type = null;
    for (final var each : props.properties(owner)) if (each.name().equals(property)) type = each.member();
    if (type == null || !props.isClassType(type) || props.isRecordType(type)) return false;
    final var pkg = props.packageName(type);
    if (pkg.startsWith("java.") || pkg.startsWith("javax.") || !facts.joins(owner, property)) return false;
    for (final var collection : props.properties(type)) {
      final var held = collection.member();
      if (!props.isSubtypeOf(props.rawType(held), PropertySystem.WellKnown.COLLECTION)) continue;
      final var arguments = props.typeArgumentsAs(held, PropertySystem.WellKnown.COLLECTION);
      if (arguments.size() != 1 || props.isWildcard(arguments.getFirst())) continue;
      if (!props.isAssignable(props.rawType(owner), props.rawType(arguments.getFirst()))) continue;
      if (property.equals(facts.mappedBy(type, collection.name()))) return true;
    }
    return false;
  }

  /**
   * The back-reference elements of {@code owner}'s collection {@code collection} point at the owner
   * by, where {@code elementSent}, what the elements are made from, sends a property of its name,
   * so a mapper of one element would write it from what was sent; else null. Reached through the
   * collection, a back-reference is the owner's to fill.
   */
  static <T> String backReferenceSent(
    final PropertySystem<T> props,
    final EntityFacts<T> facts,
    final T owner,
    final String collection,
    final T elementSent
  ) {
    final var back = facts.mappedBy(owner, collection);
    if (back == null) return null;
    for (final var property : props.properties(elementSent)) if (property.name().equals(back)) return back;
    return null;
  }

  /**
   * How {@code reference} is written from a source of type {@code sent}: from the identifier of the
   * identifier's type, boxed, or from a value whose property of the identifier's name has that
   * type; refused where the entity has several identifier properties, where {@code sent} is
   * primitive, which is always sent and so cannot say that no entity is named, and for any other
   * type.
   */
  static <T> Shape shape(final PropertySystem<T> props, final T sent, final Reference<T> reference) {
    if (reference.identifier() == null || props.isPrimitive(sent)) return Shape.REFUSED;
    final var identifierType = props.boxed(props.erasure(reference.identifierType()));
    if (props.sameType(props.boxed(props.erasure(sent)), identifierType)) return Shape.SENT;
    for (final var carried : props.properties(props.erasure(sent))) {
      if (!carried.name().equals(reference.identifier())) continue;
      return props.sameType(props.boxed(props.erasure(carried.member())), identifierType)
        ? Shape.CARRIED
        : Shape.REFUSED;
    }
    return Shape.REFUSED;
  }
}

package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which properties of a {@code mapAll(...)} mapper's source no word reads, at every depth, decided
 * once for the runtime path and the processor. A property is read where a word reads it: a step
 * reading it as a property, a lambda calling it on its parameter, a pair of one name filling a
 * target property from it, a named mapper handed it. What a step hands on whole, to a method that
 * is no property or to a named mapper, counts as read with everything below it; a word handing on
 * the whole source, to a method or a bean, reads nothing. Where a property is read through, as a
 * step reading one of its own properties does, or a nested pair of one name converting it, each of
 * its properties is asked about in turn.
 *
 * @param <T> the world's type handle
 */
public final class ReadsAll<T> {

  private final PropertySystem<T> props;
  private final PairingRules<T> rules;

  public ReadsAll(final PropertySystem<T> props) {
    this.props = props;
    this.rules = new PairingRules<>(props);
  }

  /** One property read: the class {@code owner} it is a property of, and its name. */
  public record Hop<T>(T owner, String property) {}

  /**
   * What the word {@code word}, as written, reads, as the properties it reads one through another:
   * every hop but the last read through, the last read whole.
   */
  public record Path<T>(List<Hop<T>> hops, String word) {}

  /**
   * What a mapper reads: the paths its words read, the source properties each pair of one name
   * fills a target property from, by the source class's name, and the classes of the pairs a pair
   * of one name converts through, by name, whose own properties are asked about in turn.
   */
  public record Reads<T>(List<Path<T>> paths, Map<String, Set<String>> byName, Set<String> converted) {
    /** What reads nothing. */
    public static <T> Reads<T> none() {
      return new Reads<>(List.of(), Map.of(), Set.of());
    }

    /** These reads and {@code other}'s, together. */
    public Reads<T> and(final Reads<T> other) {
      final var paths = new ArrayList<>(this.paths);
      paths.addAll(other.paths);
      final var byName = new HashMap<String, Set<String>>();
      for (final var entry : this.byName.entrySet()) byName.put(entry.getKey(), new HashSet<>(entry.getValue()));
      for (final var entry : other.byName.entrySet()) {
        byName.computeIfAbsent(entry.getKey(), __ -> new HashSet<>()).addAll(entry.getValue());
      }
      final var converted = new HashSet<>(this.converted);
      converted.addAll(other.converted);
      return new Reads<>(List.copyOf(paths), Map.copyOf(byName), Set.copyOf(converted));
    }
  }

  /** How a property is read: through, so its own properties are asked about, or whole. */
  private enum Kind {
    THROUGH,
    WHOLE,
  }

  /**
   * The refusal of the {@code mapAll} mapper {@code field}, whose source is {@code source}, where a
   * property of the source or of a class it reaches through what it reads is read by no word and
   * named in no {@code except}; or null. {@code excepted} holds what its {@code except} names, as
   * {@code typeName#property}.
   */
  public String refusal(final String field, final T source, final Reads<T> reads, final Set<String> excepted) {
    final var read = new HashMap<String, Map<String, Kind>>();
    for (final var path : reads.paths()) {
      for (var i = 0; i < path.hops().size(); i++) {
        final var hop = path.hops().get(i);
        final var kind = i < path.hops().size() - 1 ? Kind.THROUGH : Kind.WHOLE;
        mark(read, props.typeName(props.rawType(hop.owner())), hop.property(), kind);
      }
    }
    final var unread = new ArrayList<String[]>();
    walk(props.rawType(source), read, reads, excepted, new HashSet<>(), unread);
    if (unread.isEmpty()) return null;
    final var names = new ArrayList<String>();
    final var accessors = new ArrayList<String>();
    for (final var each : unread) {
      names.add(each[0] + "." + each[1]);
      accessors.add(each[0] + "::" + each[2]);
    }
    return ChainWording.unreadByAll(field, props.simpleName(props.rawType(source)), names, accessors);
  }

  private static void mark(
    final Map<String, Map<String, Kind>> read,
    final String owner,
    final String property,
    final Kind kind
  ) {
    read
      .computeIfAbsent(owner, __ -> new HashMap<>())
      .merge(property, kind, (a, b) -> a == Kind.WHOLE || b == Kind.WHOLE ? Kind.WHOLE : Kind.THROUGH);
  }

  /**
   * Asks about each property of {@code owner}, adding to {@code unread} each that nothing reads.
   */
  private void walk(
    final T owner,
    final Map<String, Map<String, Kind>> read,
    final Reads<T> reads,
    final Set<String> excepted,
    final Set<String> asked,
    final List<String[]> unread
  ) {
    final var ownerName = props.typeName(owner);
    if (!asked.add(ownerName) || props.packageName(owner).startsWith("java")) return;
    final var byName = reads.byName().getOrDefault(ownerName, Set.of());
    for (final var property : props.properties(owner)) {
      final var name = property.name();
      if (excepted.contains(ownerName + "#" + name)) continue;
      var kind = read.getOrDefault(ownerName, Map.of()).get(name);
      final var held = held(property.member());
      if (byName.contains(name)) {
        final var byNameKind =
          held != null && reads.converted().contains(props.typeName(held)) ? Kind.THROUGH : Kind.WHOLE;
        kind = kind == Kind.WHOLE || byNameKind == Kind.WHOLE ? Kind.WHOLE : Kind.THROUGH;
      }
      if (kind == null) {
        final var primitiveBoolean =
          props.isPrimitive(property.declared()) && props.simpleName(property.declared()).equals("boolean");
        unread.add(
          new String[] {
            props.simpleName(owner),
            name,
            ChainWording.accessor(name, props.isRecordType(owner), primitiveBoolean),
          }
        );
        continue;
      }
      if (kind == Kind.THROUGH && held != null) walk(held, read, reads, excepted, asked, unread);
    }
  }

  /**
   * The class a property of type {@code member} holds, the element of a collection, an array, a
   * map's values or an {@code Optional} included; null for a primitive or a type variable.
   */
  private T held(final T member) {
    final var view = rules.containerViewOf(member);
    final var held = view != null && view.elementType() != null ? view.elementType() : member;
    final var plain = props.isArrayType(held) ? props.componentType(held) : held;
    if (props.isPrimitive(plain) || props.isTypeVariable(plain)) return null;
    return props.rawType(plain);
  }

  /**
   * Whether the method {@code method} of {@code owner}, taking nothing, reads a property of it, and
   * which: a record component, or a getter {@code getX()} or {@code isX()}; else null.
   */
  public String propertyRead(final T owner, final String method) {
    for (final var property : props.properties(props.rawType(owner))) {
      final var name = property.name();
      final var capitalised = name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
      if (method.equals(name) || method.equals("get" + capitalised) || method.equals("is" + capitalised)) return name;
    }
    return null;
  }
}

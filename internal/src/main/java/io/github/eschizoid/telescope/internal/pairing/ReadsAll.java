package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which properties of a {@code mapAll(...)} mapper's source no word reads, decided once for the
 * runtime path and the processor. A property is counted by its place, the path of properties from
 * the source to it, so a property read under one property says nothing of the same property under
 * another. A place is read where a word reads it: a step reading it as a property, a lambda calling
 * it on its parameter, a pair of one name filling a target property from it, a named mapper handed
 * it. What a word hands on whole counts as read with every place below it; where a place is read
 * through, each of its properties is asked about in turn, through the elements of a collection, an
 * array, the values of a map and an {@code Optional}, and through every case of a sealed interface.
 * An {@code except} names a property of a class, and so every place that class is reached.
 *
 * @param <T> the world's type handle
 */
public final class ReadsAll<T> {

  private final PropertySystem<T> props;

  public ReadsAll(final PropertySystem<T> props) {
    this.props = props;
  }

  /** One property read: the class {@code owner} it is a property of, and its name. */
  public record Hop<T>(T owner, String property) {}

  /**
   * What the word {@code word}, as written, reads, as the properties it reads one through another
   * from the source: every hop but the last read through, the last read whole. A last hop whose
   * property is {@link #EVERY} reads every property of its owner at the place the hops before it
   * reach, as a mapper handed a case of a sealed source reads that case.
   */
  public record Path<T>(List<Hop<T>> hops, String word) {}

  /** The property of a hop that stands for every property of its owner. */
  public static final String EVERY = "*";

  /**
   * What a mapper reads: the paths its words read; the source properties each pair of one name
   * fills a target property from, by the source class's name; the classes of the pairs a pair of
   * one name converts through, by name, whose own properties are asked about in turn; and the notes
   * of what its words do that the reads stand in for.
   */
  public record Reads<T>(
    List<Path<T>> paths,
    Map<String, Set<String>> byName,
    Set<String> converted,
    List<String> notes
  ) {
    /** What reads nothing. */
    public static <T> Reads<T> none() {
      return new Reads<>(List.of(), Map.of(), Set.of(), List.of());
    }

    /** What {@code paths} read, and nothing else. */
    public static <T> Reads<T> of(final List<Path<T>> paths) {
      return new Reads<>(List.copyOf(paths), Map.of(), Set.of(), List.of());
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
      final var notes = new LinkedHashSet<>(this.notes);
      notes.addAll(other.notes);
      return new Reads<>(List.copyOf(paths), Map.copyOf(byName), Set.copyOf(converted), List.copyOf(notes));
    }

    /**
     * These reads with {@code word} appended to each path's word, as {@code "set(T::x) of M.N"}.
     */
    public Reads<T> placedIn(final String suffix) {
      final var placed = new ArrayList<Path<T>>();
      for (final var path : paths) placed.add(new Path<>(path.hops(), path.word() + suffix));
      return new Reads<>(List.copyOf(placed), byName, converted, notes);
    }
  }

  /** What a {@code mapAll} check found: the refusal, or null, and the notes to print beside it. */
  public record Verdict(String refusal, List<String> notes) {}

  /** How a place is read: through, so its own properties are asked about, or whole. */
  private enum Kind {
    THROUGH,
    WHOLE,
  }

  /**
   * The verdict on the {@code mapAll} mapper {@code field}, whose source is {@code source} and
   * whose words and pairs read {@code reads}, with its {@code except} naming {@code excepted}: an
   * {@code except} naming what it may not is refused first, in {@link ExceptRules}' words; then,
   * where {@code unread}, a place of the source read by no word, below a place read through, and
   * named in no {@code except}.
   */
  public Verdict check(
    final String field,
    final T source,
    final Reads<T> reads,
    final List<ExceptRules.Named<T>> excepted,
    final boolean unread
  ) {
    final var walk = new Walk(reads, excepted);
    walk.visit(source, "", props.simpleName(props.rawType(source)), true, new HashSet<>());
    final var notes = new ArrayList<>(reads.notes());
    for (final var note : walk.notes) notes.add(field + ": " + note);
    final var refusedExcept = new ExceptRules<>(props).refusal(field, source, excepted, walk.readEverywhere());
    if (refusedExcept != null) return new Verdict(refusedExcept, List.copyOf(notes));
    if (!unread || walk.unread.isEmpty()) return new Verdict(null, List.copyOf(notes));
    // A bean's getters come in no fixed order from reflection; both paths name what is unread
    // alike.
    walk.unread.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
    final var names = new ArrayList<String>();
    final var accessors = new LinkedHashSet<String>();
    for (final var each : walk.unread) {
      names.add(each[0]);
      accessors.add(each[1]);
    }
    return new Verdict(
      ChainWording.unreadByAll(field, props.simpleName(props.rawType(source)), names, List.copyOf(accessors)),
      List.copyOf(notes)
    );
  }

  /** One walk of the source's places. */
  private final class Walk {

    private final Map<String, Kind> marks = new HashMap<>();
    private final Map<String, String> words = new HashMap<>();
    private final Reads<T> reads;
    private final List<ExceptRules.Named<T>> excepted;
    private final List<String[]> unread = new ArrayList<>();
    private final Set<String> notes = new LinkedHashSet<>();
    // By owner#property: the class, how many places reach it, how many read it, and a word that
    // does.
    private final Map<String, T> owners = new LinkedHashMap<>();
    private final Map<String, int[]> counts = new HashMap<>();
    private final Map<String, String> readBy = new HashMap<>();

    // Whether a word reads the whole source, as handing it to a mapper whose reads are not seen.
    private boolean all;
    // By owner@place, the classes every property of which a word reads at a place.
    private final Set<String> every = new HashSet<>();

    Walk(final Reads<T> reads, final List<ExceptRules.Named<T>> excepted) {
      this.reads = reads;
      this.excepted = excepted;
      for (final var path : reads.paths()) {
        if (path.hops().isEmpty()) all = true;
        var key = "";
        for (var i = 0; i < path.hops().size(); i++) {
          final var hop = path.hops().get(i);
          if (hop.property().equals(EVERY)) {
            every.add(props.typeName(props.rawType(hop.owner())) + "@" + key);
            break;
          }
          key = key.isEmpty() ? hop.property() : key + "." + hop.property();
          final var kind = i < path.hops().size() - 1 ? Kind.THROUGH : Kind.WHOLE;
          marks.merge(key, kind, (a, b) -> a == Kind.WHOLE || b == Kind.WHOLE ? Kind.WHOLE : Kind.THROUGH);
          words.putIfAbsent(key, path.word());
        }
      }
    }

    /**
     * Asks about each property of {@code type} at the place {@code key}, shown as {@code shown};
     * {@code byName} where a pair of one name converts the value at this place. {@code path} holds
     * the classes walked by name above it, which a pair of one name is not followed into again.
     */
    void visit(final T type, final String key, final String shown, final boolean byName, final Set<String> path) {
      final var raw = props.rawType(type);
      if (props.isPrimitive(raw) || jdk(raw) || props.isEnumType(raw)) return;
      if (props.isSealedInterfaceType(raw)) {
        // A case's place names the case, as S.payment[Card].number, so two cases' properties of one
        // name are told apart.
        for (final var each : props.permittedSubclasses(raw)) {
          visit(each, key, shown + "[" + props.simpleName(props.rawType(each)) + "]", byName, path);
        }
        return;
      }
      final var ownerName = props.typeName(raw);
      final var named = byName ? namedByName(raw) : Set.<String>of();
      for (final var unseen : props.unseenReaders(raw))
        notes.add(ChainWording.unseenReader(props.simpleName(raw), unseen));
      for (final var property : propertiesOf(raw)) {
        final var name = property.name();
        final var at = key.isEmpty() ? name : key + "." + name;
        final var place = shown + "." + name;
        final var id = ownerName + "#" + name;
        owners.putIfAbsent(id, raw);
        final var count = counts.computeIfAbsent(id, __ -> new int[2]);
        count[0]++;
        final var member = resolved(property.member(), type, raw);
        final var held = held(member, place);
        var kind = marks.get(at);
        var nextByName = false;
        if (named.contains(name)) {
          nextByName = held.stream().anyMatch(each -> reads.converted().contains(props.typeName(props.rawType(each))));
          kind = kind == Kind.WHOLE || !nextByName ? Kind.WHOLE : Kind.THROUGH;
          readBy.putIfAbsent(id, "its pair of one name");
        }
        if (kind == null && (all || every.contains(ownerName + "@" + key))) kind = Kind.WHOLE;
        if (kind != null) {
          count[1]++;
          readBy.putIfAbsent(id, words.getOrDefault(at, "its pair of one name"));
        }
        if (excepts(raw, name)) continue;
        if (kind == null) {
          unread.add(new String[] { place, props.simpleName(raw) + "::" + property.reader() });
          continue;
        }
        if (kind == Kind.WHOLE) continue;
        for (final var each : held) {
          final var heldName = props.typeName(props.rawType(each));
          // A pair of one name met again below itself converts the same way; only a word reaching
          // further down asks about the places below.
          if (path.contains(heldName) && !markedBelow(at)) continue;
          final var below = new HashSet<>(path);
          below.add(ownerName);
          visit(each, at, place, nextByName, below);
        }
      }
    }

    /**
     * What pairs of one name read of {@code raw}: of the class itself and of every class it extends
     * or implements, since a mapper of a superclass reads the properties it inherits.
     */
    private Set<String> namedByName(final T raw) {
      final var named = new HashSet<String>();
      final var queue = new ArrayList<T>();
      queue.add(raw);
      final var seen = new HashSet<String>();
      while (!queue.isEmpty()) {
        final var at = props.rawType(queue.removeLast());
        if (!seen.add(props.typeName(at)) || jdk(at)) continue;
        named.addAll(reads.byName().getOrDefault(props.typeName(at), Set.of()));
        queue.addAll(props.supertypes(at));
      }
      return named;
    }

    /** Whether a word reads a place below {@code at}. */
    private boolean markedBelow(final String at) {
      for (final var marked : marks.keySet()) if (marked.startsWith(at + ".")) return true;
      return false;
    }

    /**
     * Whether an {@code except} names {@code property} of {@code owner} or of a class it extends.
     */
    private boolean excepts(final T owner, final String property) {
      for (final var each : excepted) {
        if (each.property().equals(property) && props.isAssignable(owner, props.rawType(each.owner()))) return true;
      }
      return false;
    }

    /** The properties read every place they are reached, each with a word reading it. */
    List<ExceptRules.Read<T>> readEverywhere() {
      final var read = new ArrayList<ExceptRules.Read<T>>();
      for (final var entry : owners.entrySet()) {
        final var count = counts.get(entry.getKey());
        if (count[0] == 0 || count[1] < count[0]) continue;
        final var property = entry.getKey().substring(entry.getKey().indexOf('#') + 1);
        read.add(new ExceptRules.Read<>(entry.getValue(), property, readBy.get(entry.getKey())));
      }
      return read;
    }

    /**
     * The classes a property of type {@code member}, at the place shown as {@code place}, holds:
     * itself, or the elements of a collection, an array, the values of a map or an {@code
     * Optional}, at any depth; a map's keys of a class of the application, and a type variable left
     * open, are noted as not asked about.
     */
    private List<T> held(final T member, final String place) {
      if (props.isPrimitive(member)) return List.of();
      if (props.isWildcard(member)) return held(props.upperBound(member), place);
      if (props.isTypeVariable(member)) {
        notes.add(ChainWording.unseenVariable(place, props.typeName(member)));
        return List.of();
      }
      if (props.isArrayType(member)) return held(props.componentType(member), place);
      if (props.isSubtypeOf(props.rawType(member), PropertySystem.WellKnown.MAP)) {
        final var arguments = props.typeArgumentsAs(member, PropertySystem.WellKnown.MAP);
        if (arguments.size() != 2) return List.of();
        final var keys = props.rawType(arguments.get(0));
        if (!props.isPrimitive(keys) && !jdk(keys) && !props.isEnumType(keys)) {
          notes.add(ChainWording.unseenKeys(place, props.simpleName(keys)));
        }
        return held(arguments.get(1), place);
      }
      for (final var container : List.of(PropertySystem.WellKnown.COLLECTION, PropertySystem.WellKnown.OPTIONAL)) {
        if (!props.isSubtypeOf(props.rawType(member), container)) continue;
        final var arguments = props.typeArgumentsAs(member, container);
        return arguments.size() == 1 ? held(arguments.get(0), place) : List.of();
      }
      return List.of(member);
    }

    /**
     * {@code member}, the type of a property of {@code raw}, with the type arguments {@code type}
     * gives.
     */
    private T resolved(final T member, final T type, final T raw) {
      final var parameters = props.typeParameters(raw);
      final var arguments = props.typeArguments(type);
      if (parameters.isEmpty() || parameters.size() != arguments.size()) return member;
      return props.substitute(member, parameters, arguments);
    }
  }

  /** The properties of {@code type}: a record's or bean's, or an interface's readers. */
  private List<Property<T>> propertiesOf(final T type) {
    final var listed = props.properties(type);
    return listed.isEmpty() && props.isInterfaceType(type) ? props.interfaceReaders(type) : listed;
  }

  /** Whether {@code type} is a class of the JDK, whose properties a mapAll does not ask about. */
  private boolean jdk(final T type) {
    final var name = props.packageName(type);
    return (
      name.equals("java") ||
      name.startsWith("java.") ||
      name.startsWith("javax.") ||
      name.startsWith("jdk.") ||
      name.startsWith("sun.") ||
      name.startsWith("com.sun.")
    );
  }

  /**
   * The type of the property {@code property} of {@code owner}, as a member of it: a record's or a
   * bean's, or an interface's reader; or null where it has none of that name.
   */
  public T memberType(final T owner, final String property) {
    for (final var each : propertiesOf(props.rawType(owner))) if (each.name().equals(property)) return each.member();
    return null;
  }

  /**
   * Whether the method {@code method} of {@code owner}, taking nothing, reads a property of it, and
   * which: a record component, or a getter {@code getX()} or {@code isX()}; else null.
   */
  public String propertyRead(final T owner, final String method) {
    for (final var property : propertiesOf(props.rawType(owner))) {
      if (method.equals(property.reader()) || method.equals(property.name())) return property.name();
    }
    return null;
  }
}

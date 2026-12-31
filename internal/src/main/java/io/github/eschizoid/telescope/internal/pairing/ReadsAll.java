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
 * Which properties of a {@code mapStrict(...)} mapper's source no word reads, decided once for the
 * runtime path and the processor. A property is counted by its place, the path of properties from
 * the source to it, so a property read under one property says nothing of the same property under
 * another. A place is read where a word reads it: a step reading it as a property, a lambda calling
 * it on its parameter, a pair of one name filling a target property from it, a named mapper handed
 * it. What a word hands on whole counts as read with every place below it; where a place is read
 * through, each of its properties is asked about in turn, through the elements of a collection, an
 * array, the values of a map and an {@code Optional}, and through every case of a sealed interface.
 * An {@code ignoring} names a property of a class, and so every place that class is reached.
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
   * The hop into the case {@code type} of a sealed type, whose place names the case by its full
   * name, so two cases of one simple name in different classes are two places.
   */
  public Hop<T> caseOf(final T type) {
    final var raw = props.rawType(type);
    return new Hop<>(raw, "[" + props.typeName(raw) + "]");
  }

  /**
   * How a place names the case {@code type} among {@code permitted}: by its simple name, or with
   * its outer classes where another of them has the same simple name, as {@code H1.Cr}.
   */
  private String shownCase(final T type, final List<T> permitted) {
    final var raw = props.rawType(type);
    final var simple = props.simpleName(raw);
    var alike = 0;
    for (final var each : permitted) if (props.simpleName(props.rawType(each)).equals(simple)) alike++;
    return alike < 2 ? simple : outerName(raw);
  }

  /** {@code raw}'s name with its outer classes and without its package, as {@code H1.Cr}. */
  private String outerName(final T raw) {
    final var pkg = props.packageName(raw);
    final var full = props.sourceName(raw);
    return pkg.isEmpty() || !full.startsWith(pkg + ".") ? full : full.substring(pkg.length() + 1);
  }

  /**
   * What the word {@code word}, as written, reads, as the properties it reads one through another
   * from the source: every hop but the last read through, the last read whole. A last hop whose
   * property is {@link #EVERY} reads every property of its owner at the place the hops before it
   * reach, as a mapper handed a case of a sealed source reads that case.
   */
  public record Path<T>(List<Hop<T>> hops, String word) {}

  /** The property of a hop that stands for every property of its owner. */
  public static final String EVERY = "*";

  /** What reads a property its pair of one name fills a property of the target from. */
  static final String PAIR_OF_ONE_NAME = "its pair of one name";

  /**
   * The property of a last hop that reads the container at the place before it and nothing of its
   * elements, as its size or whether it is empty.
   */
  public static final String SIZE = "#size";

  /**
   * The property of a last hop that says the place before it is only compared, tested or looked up
   * by: it counts as read, and none of the properties of what it holds.
   */
  public static final String COMPARED = "#compared";

  /**
   * The property of a last hop that reads the place before it through and not whole, as a value
   * holding no class of the application read there, a map's key or a list's text, does.
   */
  public static final String THROUGH_ONLY = "#through";

  /**
   * What a mapper reads: the paths its words read; the source properties each pair of one name
   * fills a target property from, by the source class's name; the classes of the pairs a pair of
   * one name converts through, by name, whose own properties are asked about in turn; the notes of
   * what its words do that the reads stand in for; and the methods its words hand the whole source
   * to, as {@code Messages.payload}, which read what nobody sees.
   */
  public record Reads<T>(
    List<Path<T>> paths,
    Map<String, Set<String>> byName,
    Set<String> converted,
    List<String> notes,
    List<String> blind,
    List<Taker> takers
  ) {
    /** These reads, taking no case of a sealed source to a mapper. */
    public Reads(
      final List<Path<T>> paths,
      final Map<String, Set<String>> byName,
      final Set<String> converted,
      final List<String> notes,
      final List<String> blind
    ) {
      this(paths, byName, converted, notes, blind, List.of());
    }

    /** These reads, handing the whole source to no method. */
    public Reads(
      final List<Path<T>> paths,
      final Map<String, Set<String>> byName,
      final Set<String> converted,
      final List<String> notes
    ) {
      this(paths, byName, converted, notes, List.of());
    }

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
      final var blind = new LinkedHashSet<>(this.blind);
      blind.addAll(other.blind);
      final var takers = new LinkedHashSet<>(this.takers);
      takers.addAll(other.takers);
      return new Reads<>(
        List.copyOf(paths),
        Map.copyOf(byName),
        Set.copyOf(converted),
        List.copyOf(notes),
        List.copyOf(blind),
        List.copyOf(takers)
      );
    }

    /** These reads, and {@code taker} taking a case of the source. */
    public Reads<T> taking(final Taker taker) {
      final var takers = new ArrayList<>(this.takers);
      if (!takers.contains(taker)) takers.add(taker);
      return new Reads<>(paths, byName, converted, notes, blind, List.copyOf(takers));
    }

    /**
     * These reads under {@code hop}, a case of a sealed source a mapper is handed: each path starts
     * there, and a read of the whole source reads every property of the case.
     */
    public Reads<T> under(final Hop<T> hop) {
      final var placed = new ArrayList<Path<T>>();
      for (final var path : paths) {
        final var hops = new ArrayList<Hop<T>>();
        hops.add(path.hops().isEmpty() ? new Hop<>(hop.owner(), EVERY) : hop);
        hops.addAll(path.hops());
        placed.add(new Path<>(List.copyOf(hops), path.word()));
      }
      return new Reads<>(List.copyOf(placed), byName, converted, notes, blind, takers);
    }

    /**
     * These reads with {@code word} appended to each path's word, as {@code "set(T::x) of M.N"}.
     */
    public Reads<T> placedIn(final String suffix) {
      final var placed = new ArrayList<Path<T>>();
      for (final var path : paths) placed.add(new Path<>(path.hops(), path.word() + suffix));
      return new Reads<>(List.copyOf(placed), byName, converted, notes, blind, takers);
    }
  }

  /**
   * A mapper of a {@code from(FIRST, SECOND, ...)} taking the case {@code caseName} of a sealed
   * source, by the full name a place keeps it by: the mapper {@code mapper}, as the word names it,
   * which makes a {@code made}. A property of the case nothing reads may be read by a word in that
   * mapper.
   */
  public record Taker(String caseName, String mapper, String made) {}

  /**
   * What a {@code mapStrict} check found: the refusal, or null, and the notes to print beside it.
   */
  public record Verdict(String refusal, List<String> notes) {
    /**
     * This verdict, for a mapper of {@code source} into {@code target}, with the note that a class
     * mapped into itself copies what it gains, once for the mapper {@code field}.
     */
    public Verdict into(final String field, final String source, final String target) {
      if (!source.equals(target)) return this;
      final var more = new ArrayList<String>();
      more.add(ChainWording.sameClass(field, source.substring(source.lastIndexOf('.') + 1).replace('$', '.')));
      more.addAll(notes);
      return new Verdict(refusal, List.copyOf(more));
    }
  }

  /** How a place is read: through, so its own properties are asked about, or whole. */
  private enum Kind {
    THROUGH,
    WHOLE,
  }

  /**
   * The verdict on the {@code mapStrict} mapper {@code field}, whose source is {@code source} and
   * whose words and pairs read {@code reads}, with its {@code ignoring} naming {@code excepted}: an
   * {@code ignoring} naming what it may not is refused first, in {@link IgnoringRules}' words;
   * then, where {@code unread}, a place of the source read by no word, below a place read through,
   * and named in no {@code ignoring}.
   */
  public Verdict check(
    final String field,
    final T source,
    final T target,
    final Reads<T> reads,
    final List<IgnoringRules.Named<T>> excepted,
    final boolean unread
  ) {
    final var walk = new Walk(reads, excepted);
    walk.visit(source, "", List.of(), props.simpleName(props.rawType(source)), true, new HashSet<>());
    final var notes = new ArrayList<>(reads.notes());
    for (final var note : walk.notes) notes.add(field + ": " + note);
    final var refusedExcept = new IgnoringRules<>(props).refusal(
      field,
      source,
      excepted,
      walk.readEverywhere(source, target)
    );
    if (refusedExcept != null) return new Verdict(refusedExcept, List.copyOf(notes));
    if (!unread || walk.unread.isEmpty()) return new Verdict(null, List.copyOf(notes));
    // A bean's getters come in no fixed order from reflection; both paths name what is unread
    // alike.
    walk.unread.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
    walk.qualifyAlike();
    final var names = new ArrayList<String>();
    final var accessors = new LinkedHashSet<String>();
    for (final var each : walk.unread) {
      names.add(each[0]);
      accessors.add(each[1]);
    }
    final var sourceName = props.simpleName(props.rawType(source));
    final var refusal = ChainWording.unreadByAll(
      field,
      sourceName,
      names,
      List.copyOf(accessors),
      inTakers(walk.unread, reads.takers())
    );
    return new Verdict(
      reads.blind().isEmpty()
        ? refusal
        : refusal +
          "\n\n  " +
          ChainWording.handedWhole(reads.blind(), sourceName, props.isSealedInterfaceType(props.rawType(source))),
      List.copyOf(notes)
    );
  }

  /**
   * The words that read each of {@code unread}, a place as shown, its reader and its place as kept,
   * that sits right below a case a mapper of {@code takers} takes, in that mapper: each a line and
   * where it goes.
   */
  private static List<List<String>> inTakers(final List<String[]> unread, final List<Taker> takers) {
    final var lines = new ArrayList<List<String>>();
    for (final var each : unread) {
      final var place = each[0];
      final var dot = place.lastIndexOf('.');
      final var keyDot = each[2].lastIndexOf('.');
      if (dot < 1 || place.charAt(dot - 1) != ']' || keyDot < 1 || each[2].charAt(keyDot - 1) != ']') continue;
      final var caseName = place.substring(place.lastIndexOf('[', dot) + 1, dot - 1);
      final var caseKey = each[2].substring(each[2].lastIndexOf('[', keyDot) + 1, keyDot - 1);
      for (final var taker : takers) {
        if (!taker.caseName().equals(caseKey)) continue;
        final var reader = each[1].substring(each[1].indexOf("::") + 2);
        lines.add(
          List.of(
            ".set(" + taker.made() + "::" + ChainWording.UNKNOWN + ").from(" + caseName + "::" + reader + ")",
            "in " + taker.mapper() + ": the property that holds it"
          )
        );
      }
    }
    return lines;
  }

  /**
   * The places of {@code source} its words and pairs, reading {@code reads}, leave unread, each as
   * {@code check} names it, as {@code Order.internalNote}, in the order it names them: with {@code
   * excepted} empty, every place read by no word, below a place read through; otherwise only those
   * of the places an {@code ignoring} names that no word reads.
   */
  public List<String> unread(final T source, final Reads<T> reads, final List<IgnoringRules.Named<T>> excepted) {
    final var walk = new Walk(reads, excepted);
    walk.listExcepted = !excepted.isEmpty();
    walk.visit(source, "", List.of(), props.simpleName(props.rawType(source)), true, new HashSet<>());
    walk.unread.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
    final var names = new ArrayList<String>(walk.unread.size());
    for (final var each : walk.unread) names.add(each[0]);
    return List.copyOf(names);
  }

  /** One walk of the source's places. */
  private final class Walk {

    // Whether the walk lists the places an ignoring names that no word reads, rather than the
    // places no word reads and no ignoring names.
    private boolean listExcepted;

    private final Map<String, Kind> marks = new HashMap<>();
    private final Map<String, String> words = new HashMap<>();
    private final Reads<T> reads;
    private final List<IgnoringRules.Named<T>> excepted;
    private final List<String[]> unread = new ArrayList<>();
    // The classes whose properties the walk asked about, by full name.
    private final Map<String, T> walked = new LinkedHashMap<>();

    /**
     * Each unread place's reader written with its class's outer classes where another class the
     * walk asked about has the same simple name, as {@code H2.Cr::x}, so the {@code ignoring} a
     * refusal offers names the one class.
     */
    void qualifyAlike() {
      final var bySimple = new HashMap<String, Integer>();
      for (final var raw : walked.values()) bySimple.merge(props.simpleName(raw), 1, Integer::sum);
      for (final var each : unread) {
        final var raw = walked.get(each[3]);
        if (raw == null || bySimple.getOrDefault(props.simpleName(raw), 0) < 2) continue;
        each[1] = outerName(raw) + each[1].substring(each[1].indexOf("::"));
      }
    }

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
    // The places of containers a word reads only the size of.
    private final Set<String> sized = new HashSet<>();
    // The places of values a word only compares.
    private final Set<String> compared = new HashSet<>();

    Walk(final Reads<T> reads, final List<IgnoringRules.Named<T>> excepted) {
      this.reads = reads;
      this.excepted = excepted;
      for (final var path : reads.paths()) {
        final var hops = path.hops();
        if (hops.isEmpty()) {
          all = true;
          continue;
        }
        final var last = hops.getLast();
        final var marker =
          last.property().equals(EVERY) ||
          last.property().equals(SIZE) ||
          last.property().equals(THROUGH_ONLY) ||
          last.property().equals(COMPARED);
        final var real = marker ? hops.subList(0, hops.size() - 1) : hops;
        var key = "";
        for (var i = 0; i < real.size(); i++) {
          final var hop = real.get(i);
          key = key.isEmpty() ? hop.property() : key + "." + hop.property();
          final var lastReal = i == real.size() - 1;
          // A container read for its size alone is not read: what it holds is asked about by name.
          if (lastReal && last.property().equals(SIZE)) {
            sized.add(key);
            break;
          }
          // A value only compared is read, and nothing below it: it is not marked through.
          if (lastReal && last.property().equals(COMPARED)) {
            compared.add(key);
            words.putIfAbsent(key, path.word());
            break;
          }
          final var kind = !lastReal || marker ? Kind.THROUGH : Kind.WHOLE;
          marks.merge(key, kind, (a, b) -> a == Kind.WHOLE || b == Kind.WHOLE ? Kind.WHOLE : Kind.THROUGH);
          words.putIfAbsent(key, path.word());
        }
        if (last.property().equals(EVERY)) every.add(props.typeName(props.rawType(last.owner())) + "@" + key);
      }
    }

    /**
     * Asks about each property of {@code type} at the place {@code key}, shown as {@code shown};
     * {@code aliases} are the same place as a read names it where it names none, or only some, of
     * the cases of sealed types above it, which counts for every case it does not name; {@code
     * byName} where a pair of one name converts the value at this place. {@code path} holds the
     * classes walked by name above it, which a pair of one name is not followed into again.
     */
    void visit(
      final T type,
      final String key,
      final List<String> aliases,
      final String shown,
      final boolean byName,
      final Set<String> path
    ) {
      final var raw = props.rawType(type);
      if (props.isPrimitive(raw) || jdk(raw) || props.isEnumType(raw)) return;
      if (props.isSealedInterfaceType(raw)) {
        // A case's place names the case, as S.payment[Card].number, so a property read under one
        // case is not read under another; a read naming no case counts for each. The interface is
        // walked once on a path, so a case holding the interface again is not followed into it.
        final var below = new HashSet<>(path);
        below.add(props.typeName(raw));
        final var permitted = props.permittedSubclasses(raw);
        // A mapper reading every property of the sealed type reads every property of each case.
        final var everyHere =
          every.contains(props.typeName(raw) + "@" + key) ||
          aliases.stream().anyMatch(alias -> every.contains(props.typeName(raw) + "@" + alias));
        for (final var each : permitted) {
          final var name = caseOf(each).property();
          if (everyHere) every.add(props.typeName(props.rawType(each)) + "@" + join(key, name));
          // The case's place is also the place above it with or without the case named, under each
          // name that place goes by.
          final var named = new LinkedHashSet<String>();
          named.add(key);
          for (final var alias : aliases) {
            named.add(alias);
            named.add(join(alias, name));
          }
          named.remove(join(key, name));
          visit(
            each,
            join(key, name),
            List.copyOf(named),
            shown + "[" + shownCase(each, permitted) + "]",
            byName,
            below
          );
        }
        return;
      }
      final var ownerName = props.typeName(raw);
      walked.putIfAbsent(ownerName, raw);
      // An abstract class or an open interface may be any subclass, whose properties nothing here
      // names; the place says so once.
      if (props.isAbstractType(raw) && !props.isSealedInterfaceType(raw) && props.permittedSubclasses(raw).isEmpty()) {
        notes.add(ChainWording.openType(shown, props.simpleName(raw)));
      }
      final var named = byName ? namedByName(raw) : Set.<String>of();
      for (final var unseen : props.unseenReaders(raw))
        notes.add(ChainWording.unseenReader(props.simpleName(raw), unseen));
      for (final var property : propertiesOf(raw)) {
        final var name = property.name();
        final var at = join(key, name);
        final var also = new ArrayList<String>(aliases.size());
        for (final var alias : aliases) also.add(join(alias, name));
        final var place = shown + "." + name;
        final var id = ownerName + "#" + name;
        owners.putIfAbsent(id, raw);
        final var count = counts.computeIfAbsent(id, __ -> new int[2]);
        count[0]++;
        final var member = resolved(property.member(), type, raw);
        final var held = held(member, place);
        var kind = marks.get(at);
        for (final var each : also) kind = stronger(kind, marks.get(each));
        var nextByName = false;
        if (named.contains(name)) {
          nextByName = held.stream().anyMatch(each -> reads.converted().contains(props.typeName(props.rawType(each))));
          kind = kind == Kind.WHOLE || !nextByName ? Kind.WHOLE : Kind.THROUGH;
          readBy.putIfAbsent(id, PAIR_OF_ONE_NAME);
        }
        final var everyHere =
          every.contains(ownerName + "@" + key) ||
          aliases.stream().anyMatch(alias -> every.contains(ownerName + "@" + alias));
        if (kind == null && (all || everyHere)) kind = Kind.WHOLE;
        final var comparedHere = compared.contains(at) || also.stream().anyMatch(compared::contains);
        // A map whose keys are read and whose values are only compared reads through its keys'
        // place alone.
        final var onlyKeysBelow =
          kind == Kind.THROUGH && !valuesBelow(at) && also.stream().noneMatch(this::valuesBelow);
        if (comparedHere && (kind == null || onlyKeysBelow)) {
          // Only compared: the property is read, and what its value holds is noted once, unless
          // ignoring names every property of it.
          count[1]++;
          readBy.putIfAbsent(id, wordAt(at, also, "a comparison"));
          if (excepts(raw, name)) continue;
          for (final var each : held) {
            final var heldRaw = props.rawType(each);
            if (props.isPrimitive(heldRaw) || jdk(heldRaw) || props.isEnumType(heldRaw)) continue;
            final var readers = new ArrayList<String>();
            for (final var inner : propertiesOf(heldRaw)) {
              if (!excepts(heldRaw, inner.name())) readers.add(props.simpleName(heldRaw) + "::" + inner.reader());
            }
            if (!readers.isEmpty()) notes.add(ChainWording.comparedOnly(place, props.simpleName(heldRaw), readers));
          }
          continue;
        }
        if (kind != null) {
          count[1]++;
          readBy.putIfAbsent(id, wordAt(at, also, PAIR_OF_ONE_NAME));
        }
        final var exceptedHere = excepts(raw, name);
        if (kind == null) {
          // A container read only for its size is named whole: what it holds is not read.
          final var listedAs =
            sized.contains(at) || also.stream().anyMatch(sized::contains) ? place + " beyond its size" : place;
          if (exceptedHere == listExcepted) unread.add(
            new String[] { listedAs, props.simpleName(raw) + "::" + property.reader(), at, ownerName }
          );
          // A place whose read is not seen, as a lambda's on the runtime path, still holds the
          // places an ignoring names below it, which are known without seeing any read.
          if (listExcepted && !exceptedHere) {
            for (final var each : held) {
              if (path.contains(props.typeName(props.rawType(each)))) continue;
              final var below = new HashSet<>(path);
              below.add(ownerName);
              visit(each, at, also, place, false, below);
            }
          }
          continue;
        }
        if (exceptedHere) continue;
        if (kind == Kind.WHOLE) continue;
        for (final var each : held) {
          final var heldName = props.typeName(props.rawType(each));
          // A pair of one name met again below itself converts the same way; only a word reaching
          // further down asks about the places below.
          if (path.contains(heldName) && !markedBelow(at) && also.stream().noneMatch(this::markedBelow)) continue;
          final var below = new HashSet<>(path);
          below.add(ownerName);
          visit(each, at, also, place, nextByName, below);
        }
      }
    }

    /** The word reading the place {@code at}, or one of {@code also}, or {@code otherwise}. */
    private String wordAt(final String at, final List<String> also, final String otherwise) {
      final var word = words.get(at);
      if (word != null) return word;
      for (final var each : also) if (words.containsKey(each)) return words.get(each);
      return otherwise;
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

    /** The stronger of two reads of a place, a whole read over one through, either over none. */
    private static Kind stronger(final Kind a, final Kind b) {
      if (a == Kind.WHOLE || b == Kind.WHOLE) return Kind.WHOLE;
      return a != null ? a : b;
    }

    /** {@code key} and {@code name} joined as a place, as {@code billing.city}. */
    private static String join(final String key, final String name) {
      return key.isEmpty() ? name : key + "." + name;
    }

    /**
     * Whether a word reads, compares or sizes anything below {@code at} other than a map's keys,
     * which are a place apart from what the map holds.
     */
    private boolean valuesBelow(final String at) {
      final var below = at + ".";
      final var keys = at + ".[key]";
      for (final var each : List.of(marks.keySet(), compared, sized)) {
        for (final var marked : each) if (marked.startsWith(below) && !marked.startsWith(keys)) return true;
      }
      return false;
    }

    /** Whether a word reads a place below {@code at}. */
    private boolean markedBelow(final String at) {
      for (final var marked : marks.keySet()) if (marked.startsWith(at + ".")) return true;
      return false;
    }

    /**
     * Whether an {@code ignoring} names {@code property} of {@code owner} or of a class it extends.
     */
    private boolean excepts(final T owner, final String property) {
      for (final var each : excepted) {
        if (each.property().equals(property) && props.isAssignable(owner, props.rawType(each.owner()))) return true;
      }
      return false;
    }

    /**
     * The properties read every place they are reached, each with a word reading it; a property of
     * {@code source} its pair of one name reads is read by the property of {@code target} it fills,
     * as {@code Item.sku}.
     */
    List<IgnoringRules.Read<T>> readEverywhere(final T source, final T target) {
      final var read = new ArrayList<IgnoringRules.Read<T>>();
      for (final var entry : owners.entrySet()) {
        final var count = counts.get(entry.getKey());
        if (count[0] == 0 || count[1] < count[0]) continue;
        final var property = entry.getKey().substring(entry.getKey().indexOf('#') + 1);
        final var word = readBy.get(entry.getKey());
        final var own = PAIR_OF_ONE_NAME.equals(word) && props.isAssignable(props.rawType(source), entry.getValue());
        read.add(
          new IgnoringRules.Read<>(
            entry.getValue(),
            property,
            own ? props.simpleName(props.rawType(target)) + "." + property : word
          )
        );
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
      if (member == null || props.isPrimitive(member)) return List.of();
      if (props.isWildcard(member)) {
        final var bound = props.upperBound(member);
        return bound == null ? List.of() : held(bound, place);
      }
      if (props.isTypeVariable(member)) {
        notes.add(ChainWording.unseenVariable(place, props.typeName(member)));
        return List.of();
      }
      if (props.isArrayType(member)) return held(props.componentType(member), place);
      final var raw = props.rawType(member);
      if (!jdk(raw)) return List.of(member);
      if (props.isSubtypeOf(raw, PropertySystem.WellKnown.MAP)) {
        final var arguments = props.typeArgumentsAs(member, PropertySystem.WellKnown.MAP);
        if (arguments.size() != 2) {
          notes.add(ChainWording.unseenRaw(place, props.simpleName(raw)));
          return List.of();
        }
        final var keys = arguments.get(0) == null ? null : props.rawType(arguments.get(0));
        if (keys != null && !props.isPrimitive(keys) && !jdk(keys) && !props.isEnumType(keys)) {
          notes.add(ChainWording.unseenKeys(place, props.simpleName(keys)));
        }
        return held(arguments.get(1), place);
      }
      if (props.isSubtypeOf(raw, PropertySystem.WellKnown.MAP_ENTRY)) {
        final var arguments = props.typeArgumentsAs(member, PropertySystem.WellKnown.MAP_ENTRY);
        final var held = new ArrayList<T>();
        for (final var argument : arguments) held.addAll(held(argument, place));
        return held;
      }
      for (final var container : HOLDERS) {
        if (!props.isSubtypeOf(raw, container)) continue;
        final var arguments = props.typeArgumentsAs(member, container);
        if (arguments.size() == 1) return held(arguments.get(0), place);
        // A raw holder holds what nothing names.
        notes.add(ChainWording.unseenRaw(place, props.simpleName(raw)));
        return List.of();
      }
      // Any other class of the JDK holding one of the application's: what it holds is not seen.
      final var inside = application(member);
      if (inside != null) notes.add(ChainWording.unseenHolder(place, props.simpleName(raw), inside));
      return List.of();
    }

    /** The first class of the application {@code type} names in its arguments, or null. */
    private String application(final T type) {
      if (type == null || props.isPrimitive(type) || props.isTypeVariable(type)) return null;
      if (props.isWildcard(type)) return application(props.upperBound(type));
      if (props.isArrayType(type)) return application(props.componentType(type));
      final var raw = props.rawType(type);
      if (!jdk(raw) && !props.isEnumType(raw)) return props.simpleName(raw);
      for (final var argument : props.typeArguments(type)) {
        final var found = application(argument);
        if (found != null) return found;
      }
      return null;
    }

    /**
     * {@code member}, the type of a property of {@code raw}, with the type arguments {@code type}
     * gives.
     */
    private T resolved(final T member, final T type, final T raw) {
      final var parameters = props.typeParameters(raw);
      final var arguments = props.typeArguments(type);
      if (parameters.isEmpty() || parameters.size() != arguments.size()) return member;
      // A wildcard stands for its bound, as Box<? extends Ad> for Box<Ad>, and one with none for
      // its
      // parameter's bound, as Box<?> for Box<X extends Ad>.
      final var given = new ArrayList<T>(arguments.size());
      for (var i = 0; i < arguments.size(); i++) {
        final var argument = arguments.get(i);
        final var bounds = props.upperBounds(parameters.get(i));
        final var bound = props.isWildcard(argument) ? props.upperBound(argument) : null;
        given.add(
          bound != null ? bound : props.isWildcard(argument) && !bounds.isEmpty() ? bounds.getFirst() : argument
        );
      }
      return props.substitute(member, parameters, given);
    }
  }

  /**
   * The holders of one element whose element a mapStrict asks about, besides maps and their
   * entries.
   */
  private static final List<PropertySystem.WellKnown> HOLDERS = List.of(
    PropertySystem.WellKnown.COLLECTION,
    PropertySystem.WellKnown.OPTIONAL,
    PropertySystem.WellKnown.ITERABLE,
    PropertySystem.WellKnown.ITERATOR,
    PropertySystem.WellKnown.STREAM
  );

  /** The properties of {@code type}: a record's or bean's, or an interface's readers. */
  private List<Property<T>> propertiesOf(final T type) {
    final var listed = props.properties(type);
    return listed.isEmpty() && props.isInterfaceType(type) ? props.interfaceReaders(type) : listed;
  }

  /**
   * Whether {@code type} is a class of the JDK, whose properties a mapStrict does not ask about.
   */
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
    if (jdk(props.rawType(owner))) return null;
    for (final var each : propertiesOf(props.rawType(owner))) if (each.name().equals(property)) return each.member();
    return null;
  }

  /**
   * The simple name of the first class of the application {@code type} is or holds, in its type
   * arguments, an array's component or a wildcard's bound, at any depth; null where it holds none.
   */
  public String inside(final T type) {
    if (type == null || props.isPrimitive(type) || props.isTypeVariable(type)) return null;
    if (props.isWildcard(type)) return inside(props.upperBound(type));
    if (props.isArrayType(type)) return inside(props.componentType(type));
    final var raw = props.rawType(type);
    if (!jdk(raw) && !props.isEnumType(raw)) return props.simpleName(raw);
    for (final var argument : props.typeArguments(type)) {
      final var found = inside(argument);
      if (found != null) return found;
    }
    return null;
  }

  /**
   * The element {@code type} holds where it is a holder of one, a collection, an iterable, an
   * iterator, an {@code Optional} or a stream, or a map's value; null for any other.
   */
  public T elementOf(final T type) {
    if (type == null || props.isPrimitive(type) || props.isTypeVariable(type) || props.isWildcard(type)) return null;
    if (props.isArrayType(type)) return props.componentType(type);
    final var raw = props.rawType(type);
    if (props.isSubtypeOf(raw, PropertySystem.WellKnown.MAP)) {
      final var arguments = props.typeArgumentsAs(type, PropertySystem.WellKnown.MAP);
      return arguments.size() == 2 ? arguments.get(1) : null;
    }
    for (final var holder : HOLDERS) {
      if (!props.isSubtypeOf(raw, holder)) continue;
      final var arguments = props.typeArgumentsAs(type, holder);
      return arguments.size() == 1 ? arguments.get(0) : null;
    }
    return null;
  }

  /**
   * What the step {@code method}, taking nothing, gives of a value of {@code type}, a holder of the
   * JDK, where it hands on what the holder holds at the same place, as {@code List::getFirst},
   * {@code Optional::get} or {@code Map.Entry::getValue}; null for any other.
   */
  public T elementStep(final T type, final String method) {
    if (type == null || props.isPrimitive(type) || props.isTypeVariable(type) || props.isWildcard(type)) return null;
    final var raw = props.rawType(type);
    if (!jdk(raw)) return null;
    if (props.isSubtypeOf(raw, PropertySystem.WellKnown.MAP_ENTRY)) {
      final var arguments = props.typeArgumentsAs(type, PropertySystem.WellKnown.MAP_ENTRY);
      if (arguments.size() != 2) return null;
      return method.equals("getValue") ? arguments.get(1) : method.equals("getKey") ? arguments.get(0) : null;
    }
    return ELEMENT_STEPS.contains(method) ? elementOf(type) : null;
  }

  /**
   * The methods taking nothing that give a holder's element: the first, the last, the one present.
   */
  private static final Set<String> ELEMENT_STEPS = Set.of(
    "getFirst",
    "getLast",
    "get",
    "orElseThrow",
    "next",
    "peek",
    "peekFirst",
    "peekLast",
    "element",
    "first",
    "last"
  );

  /**
   * Whether the method {@code method} of {@code owner}, taking nothing, reads a property of it, and
   * which: a record component, or a getter {@code getX()} or {@code isX()}; else null.
   */
  public String propertyRead(final T owner, final String method) {
    // A class of the JDK has no properties a mapStrict asks about: its methods are understood or
    // not.
    if (jdk(props.rawType(owner))) return null;
    for (final var property : propertiesOf(props.rawType(owner))) {
      if (method.equals(property.reader()) || method.equals(property.name())) return property.name();
    }
    return null;
  }

  /**
   * The method of {@code owner} that reads the property {@code method} names, by the method's name
   * or the property's, as {@code getNumber} for a class's {@code number} and {@code number} for a
   * record's; else null.
   */
  public String readerOf(final T owner, final String method) {
    if (jdk(props.rawType(owner))) return null;
    for (final var property : propertiesOf(props.rawType(owner))) {
      if (method.equals(property.reader()) || method.equals(property.name())) return property.reader();
    }
    return null;
  }
}

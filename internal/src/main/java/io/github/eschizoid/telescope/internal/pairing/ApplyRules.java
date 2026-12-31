package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The rules of a mapper declared by {@code apply(Sent.class).to(Held.class)}, which changes an
 * object it is given, decided once for the runtime path and the processor.
 *
 * <p>The mapper is strict on both sides, at every depth it reaches through properties of one name.
 * Every held property a change can write is written, by a word at the mapper's own pair or by the
 * sent property of its name, or named in {@code protect}; and every sent property is read, by a
 * word or by the held property of its name, or named in {@code protect} or, sent and not read here
 * on purpose, in {@code ignoring} ({@link IgnoringRules}). A held property the persistence mapping
 * generates, an identifier with a generator or a version, is written by no change and needs no
 * {@code protect}, and neither does a back-reference nothing sends ({@link
 * EntityFacts#pointsBack}), which an owner's {@code each} fills; one sent at the mapper's own pair
 * is an ordinary reference, and one an updater named in that {@code each} would write is refused.
 * Every refusal is listed, not only the first.
 *
 * <p>A held property and its sent namesake of one type are copied; two classes with properties are
 * changed property by property, below the mapper's pair, under the same rules; two collections of
 * one type are written as values; a held reference to an entity is written from its identifier; and
 * any other two types are refused, with the word that converts them.
 *
 * @param <T> the world's type handle
 */
public final class ApplyRules<T> {

  /** What a world knows of a held class beyond its properties. */
  public interface Facts<T> extends EntityFacts<T> {
    /** Whether {@code owner} has a public setter for {@code property} taking its type. */
    boolean setter(T owner, String property);

    /** Whether {@code owner} has a constructor taking nothing that a change can call. */
    boolean buildable(T owner);

    /**
     * Whether values of {@code type} say whether they are the same: a primitive, or a class with an
     * {@code equals} of its own or of a class or interface it extends, not {@code Object}'s.
     */
    boolean ownEquals(T type);

    /** The accessor a message names {@code property} of {@code owner} by, as {@code getNote}. */
    String accessor(T owner, String property);

    /**
     * Whether {@code element} has a public setter for {@code property} that takes an {@code owner},
     * through which a back-reference is written.
     */
    boolean setterTakes(T element, String property, T owner);

    /** Whether {@code owner} has an adder for the elements of its collection {@code collection}. */
    boolean adder(T owner, String collection);

    /**
     * Whether {@code owner} has a remover for the elements of its collection {@code collection}.
     */
    boolean remover(T owner, String collection);
  }

  /** What a word of the chain does. */
  public enum Kind {
    /** {@code set(...).from(...)}. */
    FROM,
    /** {@code set(...).fromService(...)}. */
    USING,
    /** {@code set(...).to(value)}. */
    TO,
    /** {@code each(...)}. */
    EACH,
    /**
     * {@code set(...).from(step, UPDATER)}: the nested object held is changed by the updater, or
     * made by it where none is held.
     */
    UPDATER,
  }

  /**
   * One word of the chain: what it does, the held property it writes, and how it is written, as
   * {@code set(Order::getNote)}. A {@code from} names the sent property its first step reads, null
   * where its first step is a method of the sent class that is no property. An {@code each} names
   * the classes its mapper changes, whether that mapper has a {@code matching}, and the mapper as a
   * message names it; a {@code fromService} names in {@code mapper} the method it calls, as {@code
   * Catalog::price}. A {@code from} is {@code alone} where its one step reads {@code reads} and no
   * {@code orElse} follows it, and {@code aloneOrElse} where an {@code orElse} does: the held
   * property is then written as from a sent property of its own name, the default where nothing was
   * sent. An updater named for a nested object lists in {@code elementIncomplete} the refusals of
   * the properties a new object it made would get nowhere, which {@link Plan#incomplete()} holds.
   */
  public record Word<T>(
    Kind kind,
    String property,
    String written,
    String reads,
    T elementSent,
    T elementHeld,
    boolean elementKeyed,
    String mapper,
    Set<String> elementExcepted,
    boolean alone,
    boolean aloneOrElse,
    boolean once,
    List<String> elementIncomplete
  ) {
    public Word {
      elementExcepted = Set.copyOf(elementExcepted);
      elementIncomplete = List.copyOf(elementIncomplete);
    }

    /** A word naming no updater whose new objects could miss a property. */
    public Word(
      final Kind kind,
      final String property,
      final String written,
      final String reads,
      final T elementSent,
      final T elementHeld,
      final boolean elementKeyed,
      final String mapper,
      final Set<String> elementExcepted,
      final boolean alone,
      final boolean aloneOrElse,
      final boolean once
    ) {
      this(
        kind,
        property,
        written,
        reads,
        elementSent,
        elementHeld,
        elementKeyed,
        mapper,
        elementExcepted,
        alone,
        aloneOrElse,
        once,
        List.of()
      );
    }

    /**
     * A word written with {@code set}, which runs on every change, whose mapper excepts nothing.
     */
    public Word(
      final Kind kind,
      final String property,
      final String written,
      final String reads,
      final T elementSent,
      final T elementHeld,
      final boolean elementKeyed,
      final String mapper
    ) {
      this(
        kind,
        property,
        written,
        reads,
        elementSent,
        elementHeld,
        elementKeyed,
        mapper,
        Set.of(),
        false,
        false,
        false
      );
    }

    /** A word that is no {@code from} of one step alone. */
    public Word(
      final Kind kind,
      final String property,
      final String written,
      final String reads,
      final T elementSent,
      final T elementHeld,
      final boolean elementKeyed,
      final String mapper,
      final Set<String> elementExcepted
    ) {
      this(
        kind,
        property,
        written,
        reads,
        elementSent,
        elementHeld,
        elementKeyed,
        mapper,
        elementExcepted,
        false,
        false,
        false
      );
    }
  }

  /**
   * A {@code protect} argument: the held property, null where the accessor names no property, and
   * the accessor as written.
   */
  public record Protect(String property, String written) {}

  /**
   * The chain as written. {@code keyHeld} is null without {@code matching}. {@code excepts} are the
   * properties its {@code ignoring} names, of the sent class or a class it reaches, which are sent
   * and not read here on purpose.
   */
  public record Declared<T>(
    String field,
    T sent,
    T held,
    List<Word<T>> words,
    List<Protect> protects,
    String keyHeld,
    String keySent,
    List<IgnoringRules.Named<T>> excepts
  ) {
    public Declared {
      excepts = List.copyOf(excepts);
    }

    /** A chain with no {@code ignoring}. */
    public Declared(
      final String field,
      final T sent,
      final T held,
      final List<Word<T>> words,
      final List<Protect> protects,
      final String keyHeld,
      final String keySent
    ) {
      this(field, sent, held, words, protects, keyHeld, keySent, List.of());
    }
  }

  /** What writes one held property. */
  public sealed interface Step<T> permits Copy, Nested, Values, Entries, Refer, Worded, Each, EachValue, Defaulted {
    /** The held property written. */
    String property();
  }

  /**
   * The held property copied from its sent namesake. {@code primitive} where the held side holds no
   * null; {@code key} where it is the matching key, which only a new object is given; {@code
   * widen}, the held type's boxed simple name, where the sent number widens into it, else null;
   * {@code converts}, the sent type, where the value takes a built-in conversion of {@code map},
   * else null.
   */
  public record Copy<T>(
    String property,
    String sent,
    T type,
    boolean primitive,
    boolean key,
    String widen,
    T converts
  ) implements Step<T> {}

  /**
   * The held property, an object changed property by property from its sent namesake, by the plan
   * of {@code pair} among the plans {@link Plan#pairs()} holds, which a recursive type reaches
   * again.
   */
  public record Nested<T>(String property, String sent, String pair) implements Step<T> {}

  /**
   * The held property, a collection or a map, written as values from its sent namesake; {@code
   * converts}, the sent type, where the sent container takes a built-in conversion of {@code map}
   * first, its values included, else null.
   */
  public record Values<T>(String property, String sent, T type, T converts) implements Step<T> {}

  /**
   * The held property, a map of objects of {@code type}, written from its sent namesake key by key:
   * an object held under a key sent is changed property by property, by the plan of {@code pair}
   * among {@link Plan#pairs()}, and one under a new key is built whole.
   */
  public record Entries<T>(String property, String sent, T type, String pair) implements Step<T> {}

  /**
   * The held property, a reference to an entity, written from the identifier its namesake sends.
   */
  public record Refer<T>(
    String property,
    String sent,
    EntityFacts.Reference<T> reference,
    String carried
  ) implements Step<T> {}

  /**
   * The held property, of {@code type}, written by word {@code word} of the chain; where it is the
   * {@code key} a {@code matching} names, only on a new object, so a matched one keeps its key.
   */
  public record Worded<T>(String property, int word, T type, boolean key, boolean once) implements Step<T> {}

  /**
   * The held property, renamed by a {@code from} with an {@code orElse}: changed by {@code step}
   * where sent property {@code sent} gives a value, else written by the word, which gives the
   * default.
   */
  public record Defaulted<T>(Step<T> step, Worded<T> otherwise, String sent) implements Step<T> {
    @Override
    public String property() {
      return step.property();
    }
  }

  /**
   * The held collection, written by the {@code each} at {@code word} from its sent namesake; {@code
   * backReference}, the element's property a write points at the owner and clears on an element
   * taken out, where the elements have a setter for it, else null.
   */
  public record Each<T>(String property, String sent, int word, String backReference) implements Step<T> {}

  /**
   * The held map of objects, of {@code type}, written by the {@code each} at {@code word} from its
   * sent namesake key by key: the object held under a key sent is changed by the updater the word
   * names, and one under a new key made by it.
   */
  public record EachValue<T>(String property, String sent, T type, int word) implements Step<T> {}

  /**
   * What a change of {@code sent} into {@code held} does, property by property, and the key a
   * {@code matching} compares, both sides null without one, {@code zeroIsNone} where a side of it
   * is primitive, so 0 names no element. {@code pairs} holds the plan of every pair of nested
   * objects the change reaches, by {@link #pairKey}, shared by every plan of one mapper. {@code
   * incomplete} holds, for a mapper with no {@code matching}, the refusal of each property a new
   * {@code held} it made would get nowhere: the refusals of the mapper where another names it for a
   * nested object, which it then makes. {@code keyConverts} is the sent key's type where it
   * converts into the held key's by a built-in conversion of {@code map}, else null.
   */
  public record Plan<T>(
    T sent,
    T held,
    List<Step<T>> steps,
    String keyHeld,
    String keySent,
    boolean zeroIsNone,
    Map<String, Plan<T>> pairs,
    List<String> incomplete,
    T keyConverts
  ) {}

  /** The key of the plan of a pair of nested objects among {@link Plan#pairs()}. */
  public String pairKey(final T sent, final T held) {
    return props.typeName(props.erasure(sent)) + ">" + props.typeName(props.erasure(held));
  }

  /**
   * The plan, or every refusal, joined by line breaks; and the notes on what the plan does that the
   * build prints: an {@code each} over a collection whose updater has no {@code matching}, which
   * {@code update} refuses whenever an element is sent and {@code replace} writes anew. {@code
   * refusals} holds each refusal on its own, a mistake each, in the order {@code refusal} joins
   * them.
   */
  public record Checked<T>(Plan<T> plan, String refusal, List<String> notes, List<String> refusals) {
    public Checked {
      notes = List.copyOf(notes);
      refusals = List.copyOf(refusals);
    }

    /** A plan with notes, or a refusal. */
    public Checked(final Plan<T> plan, final String refusal, final List<String> notes) {
      this(plan, refusal, notes, refusal == null ? List.of() : List.of(refusal));
    }

    /** A plan with no notes, or a refusal. */
    public Checked(final Plan<T> plan, final String refusal) {
      this(plan, refusal, List.of());
    }

    /** Every refusal of {@code refusals}, each a mistake of its own. */
    static <T> Checked<T> refusing(final List<String> refusals) {
      return new Checked<>(null, String.join("\n\n", refusals), List.of(), refusals);
    }
  }

  private final PropertySystem<T> props;
  private final Facts<T> facts;
  // The built-in conversions of map, which a property a change writes takes as map takes them.
  private final ChainRules<T> chains;

  public ApplyRules(final PropertySystem<T> props, final Facts<T> facts) {
    this.props = props;
    this.facts = facts;
    this.chains = new ChainRules<>(props);
  }

  /** The plan of {@code declared}, or every refusal of it. */
  public Checked<T> check(final Declared<T> declared) {
    final var refusals = new ArrayList<String>();
    final var field = declared.field();
    final var sent = declared.sent();
    final var held = declared.held();
    final var sentName = props.simpleName(sent);
    final var heldName = props.simpleName(held);
    if (props.isRecordType(held)) return new Checked<>(null, ApplyWording.record(field, heldName, sentName));
    // A sealed class with instances of its own is a class like any other.
    if (props.isSealedType(held) && props.isAbstractType(held)) return new Checked<>(
      null,
      ApplyWording.sealed(field, heldName)
    );
    // An updater with a matching makes the elements sent with no key; one with none only changes
    // what is held, which an abstract class can be.
    if (declared.keyHeld() != null && props.isAbstractType(held)) return new Checked<>(
      null,
      ApplyWording.abstractHeld(field, heldName, heldName + "::" + facts.accessor(held, declared.keyHeld()))
    );
    final var heldProps = byName(held);
    final var sentProps = byName(sent);
    final var protectedHeld = new LinkedHashMap<String, String>();
    final var protectedSent = new HashSet<String>();
    final var same = props.sameType(props.erasure(sent), props.erasure(held));
    for (final var protect : declared.protects()) {
      if (protect.property() == null || !heldProps.containsKey(protect.property())) {
        refusals.add(ApplyWording.protectNotProperty(field, protect.written(), heldName));
        continue;
      }
      protectedHeld.put(protect.property(), protect.written());
      // A mapper of a class to itself reads and writes one property: protecting it covers both.
      if (same) protectedSent.add(protect.property());
    }
    final var written = new LinkedHashMap<String, Integer>();
    // What a word refused for writing the version, a protected property or a property another word
    // writes reads, which is not refused again as unread.
    final var versionReads = new HashSet<String>();
    // The protected properties a word also writes: one refusal says so, for the word and for what
    // is sent under its name.
    final var protectedWritten = new HashSet<String>();
    final var words = declared.words();
    for (var i = 0; i < words.size(); i++) {
      final var word = words.get(i);
      if (written.containsKey(word.property())) {
        refusals.add(ApplyWording.writtenTwice(field, word.written()));
        if (word.reads() != null) versionReads.add(word.reads());
        continue;
      }
      if (protectedHeld.containsKey(word.property())) {
        refusals.add(
          ApplyWording.protectedAndWritten(
            field,
            word.kind() == Kind.EACH && word.reads() == null ? "change" : word.once() ? "setOnce" : "set",
            word.property(),
            shown(word, sent),
            ".protect(" + protectedHeld.get(word.property()) + ")"
          )
        );
        protectedWritten.add(word.property());
        if (word.reads() != null) versionReads.add(word.reads());
        continue;
      }
      if (facts.version(held, word.property())) {
        refusals.add(ApplyWording.versionWritten(field, word.written(), heldName + "." + word.property()));
        if (word.reads() != null) versionReads.add(word.reads());
        continue;
      }
      written.put(word.property(), i);
    }
    final var excepted = new HashSet<String>();
    for (final var named : declared.excepts()) excepted.add(exceptKey(named.owner(), named.property()));
    final var read = new HashSet<String>(versionReads);
    String keySent = null;
    // A matching whose key is not sent either, refused where nothing else is: an updater that makes
    // a new object for every change is refused once, saying to take the matching out.
    String keyMissing = null;
    var keyMissingAt = -1;
    if (declared.keyHeld() != null) {
      keySent = declared.keySent() != null ? declared.keySent() : declared.keyHeld();
      final var heldKey = heldProps.get(declared.keyHeld());
      final var sentKey = sentProps.get(keySent);
      final var heldAccessor = heldName + "::" + facts.accessor(held, declared.keyHeld());
      if (sentKey == null) {
        keyMissing = heldAccessor;
        keyMissingAt = refusals.size();
      } else if (
        heldKey != null &&
        !comparable(heldKey.member(), sentKey.member()) &&
        !chains.convertsAsValue(sentKey.member(), heldKey.member(), declared.keyHeld())
      ) {
        refusals.add(
          ApplyWording.keysNeverEqual(
            field,
            heldAccessor,
            props.simpleName(props.boxed(props.erasure(heldKey.member()))),
            sentName + "." + keySent,
            props.simpleName(props.boxed(props.erasure(sentKey.member())))
          )
        );
      }
      read.add(keySent);
    }
    final var steps = new ArrayList<Step<T>>();
    final var notes = new ArrayList<String>();
    final var pairs = new LinkedHashMap<String, Plan<T>>();
    // What the chain says of its own pair holds wherever that pair comes up again below it, as in a
    // class that contains itself: the pair takes the mapper's own plan, held under its key.
    final var own = pairKey(sent, held);
    pairs.put(own, null);
    for (final var property : heldProps.values()) {
      final var name = property.name();
      final var accessor = heldName + "::" + facts.accessor(held, name);
      if (protectedHeld.containsKey(name)) continue;
      final var at = written.get(name);
      if (at != null) {
        final var word = words.get(at);
        if (word.kind() == Kind.EACH) {
          each(field, word, at, held, property, sent, sentProps, heldName, sentName, refusals, steps, read, notes);
          continue;
        }
        if (!facts.setter(held, name)) {
          refusals.add(
            ApplyWording.noSetter(
              field,
              heldName + "." + name,
              heldName,
              setter(name),
              chains.shown(property.declared()),
              null
            )
          );
          continue;
        }
        if (word.kind() == Kind.UPDATER) {
          updater(field, word, at, held, sent, property, sentProps, heldName, refusals, steps, read);
          continue;
        }
        // A set(...).from(...) reading one sent property alone changes the held object, collection
        // or map as that property would if it had the held one's name, and is refused where that
        // one is; a value is written by the word, and so is the default where nothing was sent. A
        // setOnce writes only an object the change makes, so it is a word like any other.
        if (
          word.kind() == Kind.FROM &&
          !word.once() &&
          (word.alone() || word.aloneOrElse()) &&
          word.reads() != null &&
          !name.equals(declared.keyHeld())
        ) {
          final var renamed = renamed(
            field,
            heldName,
            sentName,
            held,
            sent,
            property,
            sentProps.get(word.reads()),
            accessor,
            pairs,
            excepted
          );
          if (renamed != null) {
            read.add(word.reads());
            if (renamed.step() == null) refusals.addAll(renamed.refusals());
            else if (word.aloneOrElse()) steps.add(
              new Defaulted<>(renamed.step(), new Worded<>(name, at, property.member(), false, false), word.reads())
            );
            else steps.add(renamed.step());
            continue;
          }
        }
        // A setOnce sent again for a held element compares the value sent with the one held, which
        // a class with no equals of its own cannot answer.
        if (word.reads() != null) read.add(word.reads());
        if (word.once() && word.kind() == Kind.FROM && !facts.ownEquals(property.member())) {
          refusals.add(
            ApplyWording.noOwnEquals(
              field,
              word.written(),
              name,
              props.simpleName(props.erasure(property.member())),
              heldName
            )
          );
          continue;
        }
        steps.add(new Worded<>(name, at, property.member(), name.equals(declared.keyHeld()), word.once()));
        continue;
      }
      if (name.equals(declared.keyHeld())) {
        if (!facts.generated(held, name)) {
          final var sentKey = sentProps.get(keySent);
          if (sentKey != null && facts.setter(held, name)) steps.add(
            new Copy<>(
              name,
              keySent,
              property.member(),
              props.isPrimitive(property.member()),
              true,
              null,
              keyConverts(property.member(), sentKey.member())
            )
          );
        }
        continue;
      }
      // At the mapper's own pair a back-reference sent under its name is an ordinary reference,
      // unless ignoring names what is sent under its name: an owner's each fills it then.
      if (facts.generated(held, name)) continue;
      if (
        (!sentProps.containsKey(name) || excepted.contains(exceptKey(sent, name))) &&
        EntityFacts.pointsBack(props, facts, held, name)
      ) continue;
      pair(
        field,
        heldName,
        sentName,
        held,
        sent,
        property,
        sentProps,
        accessor,
        null,
        refusals,
        steps,
        read,
        pairs,
        excepted
      );
    }
    // An updater that can make an object says, for each property of it, where a new one gets it:
    // sent, a word, or named in protect; what the persistence mapping fills and the owner's
    // back-reference aside. One with a matching makes elements; one without makes an object only
    // where another names it, which refuses what this one gives nowhere.
    final var missing = new ArrayList<Property<T>>();
    for (final var property : heldProps.values()) {
      final var name = property.name();
      if (
        protectedHeld.containsKey(name) ||
        written.containsKey(name) ||
        sentProps.containsKey(name) ||
        name.equals(declared.keyHeld()) ||
        facts.generated(held, name) ||
        !facts.setter(held, name) ||
        EntityFacts.pointsBack(props, facts, held, name)
      ) continue;
      missing.add(property);
    }
    final var incomplete = new ArrayList<String>();
    if (!missing.isEmpty()) incomplete.add(
      ApplyWording.newGetsNone(
        field,
        heldName,
        names(missing),
        accessors(held, missing),
        facts.buildable(held),
        sentName,
        missing.size() == 1 ? chains.shown(missing.getFirst().declared()) : null,
        keyMissing != null && declared.keyHeld() != null ? keyMissing : null
      )
    );
    if (declared.keyHeld() != null) {
      if (keyMissing != null && incomplete.isEmpty()) refusals.add(
        keyMissingAt,
        ApplyWording.keyNotSent(field, keyMissing, keySent, sentName)
      );
      refusals.addAll(incomplete);
    }
    // A change makes an object of the own pair where it comes up below it, which the words of this
    // chain write: the properties they give it nowhere are refused, naming where it is made.
    final var below = reaching(own, steps, pairs);
    if (below != null && declared.keyHeld() == null) {
      final var unset = new ArrayList<Property<T>>();
      for (final var property : heldProps.values()) {
        final var name = property.name();
        if (
          protectedHeld.containsKey(name) ||
          written.containsKey(name) ||
          sentProps.containsKey(name) ||
          facts.generated(held, name) ||
          !facts.setter(held, name) ||
          EntityFacts.pointsBack(props, facts, held, name)
        ) continue;
        unset.add(property);
      }
      if (!unset.isEmpty()) refusals.add(
        ApplyWording.ownGetsNone(
          field,
          heldName,
          below,
          names(unset),
          accessors(held, unset),
          sentName,
          unset.size() == 1 ? chains.shown(unset.getFirst().declared()) : null,
          facts.buildable(held)
        )
      );
    }
    for (final var name : written.keySet()) {
      final var word = words.get(written.get(name));
      if (!heldProps.containsKey(name)) refusals.add(
        ChainWording.notAProperty(
          field,
          word.kind() == Kind.EACH ? "change" : "set",
          word.written().substring(word.written().indexOf("::") + 2),
          heldName,
          new ArrayList<>(heldProps.keySet()),
          props.isRecordType(held),
          word.kind() == Kind.EACH
            ? ".each(" + heldName + "::" + ChainWording.UNKNOWN + ", " + word.mapper() + ")"
            : ".set(" + heldName + "::" + ChainWording.UNKNOWN + ")"
        )
      );
    }
    // A protect guards its property: what is sent never names it.
    final var guarded = new HashSet<String>();
    for (final var entry : protectedHeld.entrySet()) {
      final var name = entry.getKey();
      if (same || !sentProps.containsKey(name) || excepted.contains(exceptKey(sent, name))) continue;
      guarded.add(name);
      if (protectedWritten.contains(name)) continue;
      refusals.add(
        ApplyWording.protectedSent(
          field,
          sentName + "." + name,
          entry.getValue(),
          sentName,
          sentName + "::" + facts.accessor(sent, name)
        )
      );
    }
    for (final var property : sentProps.values()) {
      final var name = property.name();
      if (guarded.contains(name)) continue;
      final var except = !read.contains(name) && excepted.contains(exceptKey(sent, name));
      if (props.isPrimitive(property.member()) && !name.equals(keySent) && !except) refusals.add(
        ApplyWording.primitiveSent(field, sentName + "." + name, props.simpleName(property.member()))
      );
      if (read.contains(name) || protectedSent.contains(name) || except) continue;
      final var accessor = sentName + "::" + name(sent, name);
      // A version is the service's to compare, so the only word for one sent is ignoring.
      if (heldProps.containsKey(name) && facts.version(held, name)) refusals.add(
        ApplyWording.versionSent(field, sentName + "." + name, accessor, heldName + "." + name)
      );
      else refusals.add(
        ApplyWording.unread(
          field,
          sentName + "." + name,
          accessor,
          accessor,
          sentName,
          chains.shown(property.declared()),
          heldName,
          heldProps.containsKey(name)
        )
      );
    }
    if (!refusals.isEmpty()) {
      final var named = new IgnoringRules<>(props).refusal(field, sent, declared.excepts(), List.of());
      if (named != null) refusals.add(named);
      return Checked.refusing(offered(refusals, sent, steps, pairs));
    }
    var zeroIsNone = false;
    T keyConverts = null;
    if (declared.keyHeld() != null) {
      final var heldKey = heldProps.get(declared.keyHeld());
      final var sentKey = sentProps.get(keySent);
      zeroIsNone = (heldKey != null && props.isPrimitive(heldKey.member())) || props.isPrimitive(sentKey.member());
      if (heldKey != null) keyConverts = keyConverts(heldKey.member(), sentKey.member());
    }
    final var plan = new Plan<>(
      sent,
      held,
      List.copyOf(steps),
      declared.keyHeld(),
      keySent,
      zeroIsNone,
      pairs,
      declared.keyHeld() == null ? List.copyOf(incomplete) : List.of(),
      keyConverts
    );
    if (below != null) pairs.put(own, plan);
    else pairs.remove(own);
    final var named = new IgnoringRules<>(props).refusal(field, sent, declared.excepts(), reads(plan, words));
    if (named != null) return new Checked<>(null, named);
    return new Checked<>(plan, null, notes);
  }

  /** The names of {@code properties}, in their order. */
  private static <T> List<String> names(final List<Property<T>> properties) {
    final var names = new ArrayList<String>(properties.size());
    for (final var property : properties) names.add(property.name());
    return names;
  }

  /** The accessors of {@code properties} of {@code owner}, as {@code Order::getNote}. */
  private List<String> accessors(final T owner, final List<Property<T>> properties) {
    final var accessors = new ArrayList<String>(properties.size());
    for (final var property : properties) {
      accessors.add(props.simpleName(owner) + "::" + facts.accessor(owner, property.name()));
    }
    return accessors;
  }

  /**
   * The held property through which a change reaches the pair {@code own} below it, at the mapper's
   * pair or a nested one, or null where none does.
   */
  private String reaching(final String own, final List<Step<T>> steps, final Map<String, Plan<T>> pairs) {
    final var all = new ArrayList<List<Step<T>>>();
    all.add(steps);
    for (final var plan : pairs.values()) if (plan != null) all.add(plan.steps());
    for (final var each : all) {
      for (final var step : each) {
        final var seen = step instanceof Defaulted<T> defaulted ? defaulted.step() : step;
        if (seen instanceof Nested<T> nested && nested.pair().equals(own)) return nested.property();
        if (seen instanceof Entries<T> entries && entries.pair().equals(own)) return entries.property();
      }
    }
    return null;
  }

  /** The key {@code ignoring} names a property of a class by, as the checks compare it. */
  private String exceptKey(final T owner, final String property) {
    return props.typeName(props.erasure(owner)) + "#" + property;
  }

  /**
   * Every sent property {@code plan} reads, at its own pair and every pair below it, with what
   * reads it as a refusal names it: the word, or the held property of its name.
   */
  private List<IgnoringRules.Read<T>> reads(final Plan<T> plan, final List<Word<T>> words) {
    final var reads = new ArrayList<IgnoringRules.Read<T>>();
    if (plan.keySent() != null) reads.add(new IgnoringRules.Read<>(plan.sent(), plan.keySent(), "matching(...)"));
    for (final var word : words) {
      if (word.reads() == null) continue;
      reads.add(new IgnoringRules.Read<>(plan.sent(), word.reads(), "set(" + word.written() + ")"));
    }
    final var plans = new ArrayList<Plan<T>>();
    plans.add(plan);
    for (final var nested : plan.pairs().values()) if (nested != null) plans.add(nested);
    for (final var each : plans) {
      final var heldName = props.simpleName(props.erasure(each.held()));
      for (final var step : each.steps()) {
        final var read = switch (step) {
          case Copy<T> copy -> copy.sent();
          case Nested<T> nested -> nested.sent();
          case Values<T> values -> values.sent();
          case Entries<T> entries -> entries.sent();
          case Refer<T> refer -> refer.sent();
          case Each<T> written -> written.sent();
          case EachValue<T> written -> written.sent();
          case Worded<T> __ -> null;
          case Defaulted<T> defaulted -> defaulted.sent();
        };
        if (read == null) continue;
        if (step instanceof Each<T> written) reads.add(
          new IgnoringRules.Read<>(each.sent(), read, "each(" + words.get(written.word()).written() + ", ...)")
        );
        else if (step instanceof EachValue<T> written) reads.add(
          new IgnoringRules.Read<>(each.sent(), read, "each(" + words.get(written.word()).written() + ", ...)")
        );
        else reads.add(new IgnoringRules.Read<>(each.sent(), read, heldName + "." + step.property(), true));
      }
    }
    return reads;
  }

  /**
   * The {@code matching} a refusal proposes for an element of class {@code element}: by its {@code
   * id}, where it has one, else null.
   */
  public String matchingLine(final T element) {
    for (final var property : props.properties(element)) {
      if (property.name().equals("id")) return (
        ".matching(" + props.simpleName(element) + "::" + facts.accessor(element, "id") + ")"
      );
    }
    return null;
  }

  /** How a refusal writes a sent accessor: a record's component, or a bean's getter. */
  private String name(final T owner, final String property) {
    return props.isRecordType(owner) ? property : facts.accessor(owner, property);
  }

  /**
   * A {@code set(...).from(step, UPDATER)} at {@code at}, writing nested object {@code property}
   * through the updater it names: one with no {@code matching}, of a class a change can build,
   * giving a new object every property.
   */
  private void updater(
    final String field,
    final Word<T> word,
    final int at,
    final T held,
    final T sent,
    final Property<T> property,
    final Map<String, Property<T>> sentProps,
    final String heldName,
    final List<String> refusals,
    final List<Step<T>> steps,
    final Set<String> read
  ) {
    final var name = property.name();
    final var wordText = "set(" + word.written() + ").from(..., " + word.mapper() + ")";
    if (word.reads() != null) read.add(word.reads());
    // The updater takes what the step gives and changes what the property holds, checked by name,
    // since the word's types no longer say it.
    final var sentProperty = word.reads() == null ? null : sentProps.get(word.reads());
    if (rawGeneric(word.elementHeld(), property.member())) {
      refusals.add(
        ApplyWording.rawUpdater(
          field,
          wordText,
          word.mapper(),
          props.simpleName(props.erasure(word.elementHeld())),
          heldName + "." + name,
          shownType(property.member())
        )
      );
      return;
    }
    if (
      !props.isAssignable(props.erasure(word.elementHeld()), props.erasure(property.member())) ||
      // An updater changes only an object of its class: one of a subclass cannot change what the
      // property may hold.
      !props.isAssignable(props.erasure(property.member()), props.erasure(word.elementHeld())) ||
      (sentProperty != null &&
        !props.isAssignable(props.erasure(sentProperty.member()), props.erasure(word.elementSent())))
    ) {
      refusals.add(
        ApplyWording.nestedMisfit(
          field,
          wordText,
          word.mapper(),
          props.simpleName(word.elementSent()),
          props.simpleName(word.elementHeld()),
          sentProperty == null ? null : props.simpleName(props.erasure(sentProperty.member())),
          props.simpleName(props.erasure(property.member()))
        )
      );
      return;
    }
    if (word.elementKeyed()) {
      refusals.add(
        ApplyWording.nestedKeyed(
          field,
          shown(word, sent),
          word.mapper(),
          heldName + "." + name,
          props.simpleName(props.erasure(property.member())),
          false
        )
      );
      return;
    }
    if (!facts.buildable(word.elementHeld())) {
      refusals.add(
        ApplyWording.notBuildable(
          field,
          heldName + "." + name,
          props.simpleName(word.elementHeld()),
          props.isAbstractType(word.elementHeld()),
          null
        )
      );
      return;
    }
    if (!word.elementIncomplete().isEmpty()) {
      refusals.addAll(word.elementIncomplete());
      return;
    }
    steps.add(new Worded<>(name, at, property.member(), false, word.once()));
  }

  /**
   * An {@code each} at {@code at}, writing map {@code property} of objects from its sent namesake
   * through the updater it names, key by key: one with no {@code matching}, since the key finds the
   * held object, of a class a change can build, giving a new object every property.
   */
  private void eachValue(
    final String field,
    final Word<T> word,
    final int at,
    final T sent,
    final Property<T> property,
    final Map<String, Property<T>> sentProps,
    final String heldName,
    final String sentName,
    final List<String> refusals,
    final List<Step<T>> steps,
    final Set<String> read
  ) {
    final var name = property.name();
    final var sentAs = word.reads() != null ? word.reads() : name;
    final var wordText = wordText(word);
    final var heldType = property.member();
    final var sentProperty = sentProps.get(sentAs);
    if (sentProperty == null) {
      final var heldArgs = props.typeArgumentsAs(heldType, PropertySystem.WellKnown.MAP);
      refusals.add(
        ApplyWording.eachUnsent(
          field,
          wordText,
          sentAs,
          sentName,
          "Map<" +
            (heldArgs.size() == 2 ? shownType(heldArgs.get(0)) : RefusalLayout.UNKNOWN) +
            ", " +
            props.simpleName(word.elementSent()) +
            ">"
        )
      );
      return;
    }
    read.add(sentAs);
    if (!container(sentProperty.member())) {
      refusals.add(
        ApplyWording.eachSentNoContainer(
          field,
          wordText,
          heldName + "." + name,
          sentName + "." + sentAs,
          props.simpleName(props.erasure(sentProperty.member())),
          props.simpleName(word.elementSent())
        )
      );
      return;
    }
    final var heldArgs = props.typeArgumentsAs(heldType, PropertySystem.WellKnown.MAP);
    final var sentArgs = map(sentProperty.member())
      ? props.typeArgumentsAs(sentProperty.member(), PropertySystem.WellKnown.MAP)
      : List.<T>of();
    final var fits =
      heldArgs.size() == 2 &&
      sentArgs.size() == 2 &&
      !props.isWildcard(heldArgs.get(1)) &&
      !props.isWildcard(sentArgs.get(1)) &&
      props.isAssignable(sentArgs.get(0), heldArgs.get(0)) &&
      props.isAssignable(word.elementHeld(), heldArgs.get(1)) &&
      props.isAssignable(heldArgs.get(1), word.elementHeld()) &&
      props.isAssignable(sentArgs.get(1), word.elementSent());
    if (!fits) {
      refusals.add(
        ApplyWording.eachMisfit(
          field,
          wordText,
          word.mapper(),
          props.simpleName(word.elementSent()),
          props.simpleName(word.elementHeld()),
          sentArgs.size() == 2
            ? props.simpleName(props.erasure(sentArgs.get(1)))
            : props.simpleName(sentProperty.member()),
          heldArgs.size() == 2 ? props.simpleName(props.erasure(heldArgs.get(1))) : props.simpleName(heldType)
        )
      );
      return;
    }
    if (word.elementKeyed()) {
      refusals.add(
        ApplyWording.nestedKeyed(
          field,
          shown(word, sent),
          word.mapper(),
          heldName + "." + name,
          props.simpleName(word.elementHeld()),
          true
        )
      );
      return;
    }
    if (!facts.buildable(word.elementHeld())) {
      refusals.add(
        ApplyWording.notBuildable(
          field,
          heldName + "." + name,
          props.simpleName(word.elementHeld()),
          props.isAbstractType(word.elementHeld()),
          null
        )
      );
      return;
    }
    if (!word.elementIncomplete().isEmpty()) {
      refusals.addAll(word.elementIncomplete());
      return;
    }
    steps.add(new EachValue<>(name, sentAs, heldType, at));
  }

  /**
   * Whether an updater of {@code updaterSent} named after a step giving {@code read}, writing a
   * held property of {@code held}, changes each element rather than one nested object: the step
   * gives, or the property holds, a collection or a map, and the updater does not take what is sent
   * whole. A sent value of another kind into a held collection is then refused as an {@code each}
   * of that collection refuses it.
   */
  public boolean updatesElements(final T read, final T held, final T updaterSent) {
    if (read == null || updaterSent == null) return false;
    if (props.isAssignable(props.erasure(read), props.erasure(updaterSent))) return false;
    return container(read) || (held != null && container(held));
  }

  /**
   * Whether an updater of the class {@code changes}, a generic class it names raw, writes what a
   * property declares as {@code held}, giving that class type arguments: the updater says nothing
   * of them, so what it writes may be of others.
   */
  private boolean rawGeneric(final T changes, final T held) {
    if (changes == null || held == null) return false;
    return !props.typeParameters(props.erasure(changes)).isEmpty() && !props.typeArguments(held).isEmpty();
  }

  /** {@code type} as a message shows it, by simple names, as {@code Base<Integer>}. */
  private String shownType(final T type) {
    final var arguments = props.typeArguments(type);
    if (arguments.isEmpty()) return props.simpleName(props.erasure(type));
    final var shown = new ArrayList<String>(arguments.size());
    for (final var argument : arguments) shown.add(props.isWildcard(argument) ? "?" : shownType(argument));
    return props.simpleName(props.erasure(type)) + "<" + String.join(", ", shown) + ">";
  }

  /** The kind of container {@code type} is, as a sentence names it: a list, a set or a map. */
  private String kind(final T type) {
    if (map(type)) return "map";
    if (props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.SET)) return "set";
    if (props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.LIST)) return "list";
    return "collection";
  }

  /** Whether {@code type} is a collection or a map. */
  private boolean container(final T type) {
    return map(type) || props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.COLLECTION);
  }

  /**
   * An {@code each} at {@code at}, writing collection {@code property} from its sent namesake, or
   * from the sent property a {@code from(step, UPDATER)} reads.
   */
  private void each(
    final String field,
    final Word<T> word,
    final int at,
    final T held,
    final Property<T> property,
    final T sent,
    final Map<String, Property<T>> sentProps,
    final String heldName,
    final String sentName,
    final List<String> refusals,
    final List<Step<T>> steps,
    final Set<String> read,
    final List<String> notes
  ) {
    final var name = property.name();
    final var sentAs = word.reads() != null ? word.reads() : name;
    final var wordText = wordText(word);
    final var heldType = property.member();
    // A word refused here reads what it names: the sent property is refused once, for the word.
    if (word.once() || word.aloneOrElse()) read.add(sentAs);
    if (word.once()) {
      refusals.add(
        ApplyWording.eachOnce(
          field,
          name,
          word.mapper(),
          kind(heldType),
          props.simpleName(word.elementHeld()),
          word.reads() == null || word.reads().equals(name)
            ? ".each(" + word.written() + ", " + word.mapper() + ")"
            : ".set(" +
              word.written() +
              ").from(" +
              sentName +
              "::" +
              name(sent, word.reads()) +
              ", " +
              word.mapper() +
              ")"
        )
      );
      return;
    }
    if (word.aloneOrElse()) {
      refusals.add(ApplyWording.eachOrElse(field, shown(word, sent).substring(1), kind(heldType)));
      return;
    }
    if (map(heldType)) {
      eachValue(field, word, at, sent, property, sentProps, heldName, sentName, refusals, steps, read);
      return;
    }
    if (!props.isSubtypeOf(props.rawType(heldType), PropertySystem.WellKnown.COLLECTION)) {
      refusals.add(ApplyWording.eachNoCollection(field, wordText, heldName + "." + name));
      return;
    }
    final var sentProperty = sentProps.get(sentAs);
    if (sentProperty == null) {
      refusals.add(
        ApplyWording.eachUnsent(
          field,
          wordText,
          sentAs,
          sentName,
          (props.isSubtypeOf(props.rawType(heldType), PropertySystem.WellKnown.SET) ? "Set<" : "List<") +
            props.simpleName(word.elementSent()) +
            ">"
        )
      );
      return;
    }
    read.add(sentAs);
    final var heldElement = element(heldType);
    final var sentElement = sentElement(sentProperty.member());
    if (!container(sentProperty.member())) {
      refusals.add(
        ApplyWording.eachSentNoContainer(
          field,
          wordText,
          heldName + "." + name,
          sentName + "." + sentAs,
          props.simpleName(props.erasure(sentProperty.member())),
          props.simpleName(word.elementSent())
        )
      );
      return;
    }
    if (
      heldElement == null ||
      sentElement == null ||
      !props.isAssignable(word.elementHeld(), heldElement) ||
      !props.isAssignable(props.erasure(heldElement), props.erasure(word.elementHeld())) ||
      !props.isAssignable(sentElement, word.elementSent())
    ) {
      refusals.add(
        ApplyWording.eachMisfit(
          field,
          wordText,
          word.mapper(),
          props.simpleName(word.elementSent()),
          props.simpleName(word.elementHeld()),
          sentElement == null ? props.simpleName(sentProperty.member()) : props.simpleName(props.erasure(sentElement)),
          heldElement == null ? props.simpleName(heldType) : props.simpleName(props.erasure(heldElement))
        )
      );
      return;
    }
    if (rawGeneric(word.elementHeld(), heldElement)) {
      refusals.add(
        ApplyWording.rawUpdater(
          field,
          wordText,
          word.mapper(),
          props.simpleName(props.erasure(word.elementHeld())),
          heldName + "." + name,
          shownType(heldType)
        )
      );
      return;
    }
    if (!nestable(word.elementHeld())) {
      refusals.add(
        ApplyWording.eachOfValues(
          field,
          wordText,
          props.simpleName(word.elementHeld()),
          heldName + "." + name,
          sentName + "." + sentAs,
          valuesFit(heldType, sentProperty.member())
        )
      );
      return;
    }
    if (!facts.buildable(word.elementHeld())) {
      refusals.add(
        ApplyWording.notBuildable(
          field,
          heldName + "." + name,
          props.simpleName(word.elementHeld()),
          props.isAbstractType(word.elementHeld()),
          null
        )
      );
      return;
    }
    // Reached through the collection, the back-reference is the owner's to fill: the element's
    // mapper may not write it from what was sent.
    final var back = EntityFacts.backReferenceSent(props, facts, held, name, word.elementSent());
    if (back != null && !word.elementExcepted().contains(back)) {
      final var sentClass = props.simpleName(word.elementSent());
      refusals.add(
        ChainWording.backReferenceSent(
          field,
          wordText,
          word.mapper(),
          heldName,
          props.simpleName(word.elementHeld()),
          back,
          sentClass,
          "ignoring(" + sentClass + "::" + name(word.elementSent(), back) + ")"
        )
      );
      return;
    }
    // The back-reference @OneToMany(mappedBy) names is set and cleared through the element's own
    // setter; without one, only the owner's adder and remover can set and clear it.
    final var mappedBy = facts.mappedBy(held, name);
    final var element = word.elementHeld();
    final var writable = mappedBy != null && facts.setterTakes(element, mappedBy, held);
    if (mappedBy != null && !writable && !(facts.adder(held, name) && facts.remover(held, name))) {
      final var elementName = props.simpleName(element);
      refusals.add(ApplyWording.backReferenceUnwritable(field, heldName, name, elementName, mappedBy));
      return;
    }
    // With no key to find a held element by, update refuses whatever elements are sent, and
    // replace writes every element anew: an updater for replace alone is right to have none.
    if (!word.elementKeyed()) notes.add(
      ApplyWording.eachUnmatchedNote(
        field,
        heldName + "." + name,
        word.mapper(),
        props.simpleName(element),
        props.simpleName(word.elementSent()),
        matchingLine(element)
      )
    );
    steps.add(new Each<>(name, sentAs, at, writable ? mappedBy : null));
  }

  /**
   * {@code word} as a refusal quotes it among the lines of the chain, led by its dot: what it reads
   * from {@code sent} by name, and {@code …} for a step or a value no word records.
   */
  private String shown(final Word<T> word, final T sent) {
    final var head = "." + (word.once() ? "setOnce" : "set") + "(" + word.written() + ")";
    final var read = word.reads() == null ? null : props.simpleName(sent) + "::" + name(sent, word.reads());
    return switch (word.kind()) {
      case EACH -> read == null
        ? ".each(" + word.written() + ", " + word.mapper() + ")"
        : head + ".from(" + read + ", " + word.mapper() + ")";
      case UPDATER -> head + ".from(" + (read == null ? RefusalLayout.UNKNOWN : read) + ", " + word.mapper() + ")";
      case FROM -> head +
      ".from(" +
      (read == null
        ? RefusalLayout.UNKNOWN
        : word.alone() || word.aloneOrElse()
          ? read
          : read + ", " + RefusalLayout.UNKNOWN) +
      ")" +
      (word.aloneOrElse() ? ".orElse(" + RefusalLayout.UNKNOWN + ")" : "");
      case USING -> head + ".fromService(" + word.mapper() + ")";
      case TO -> head + ".to(" + RefusalLayout.UNKNOWN + ")";
    };
  }

  /**
   * {@code word}, an {@code each} or a {@code from(step, UPDATER)} changing each element, as a
   * refusal shows it.
   */
  private static String wordText(final Word<?> word) {
    return word.reads() == null
      ? "each(" + word.written() + ", " + word.mapper() + ")"
      : "set(" + word.written() + ").from(..., " + word.mapper() + ")";
  }

  /**
   * What a {@code from} reading {@code sentProperty} alone does to held {@code property}: the step
   * a sent property of the held one's name would take, a nested object, a collection or a map, or a
   * reference, or the refusals that one would meet, in its words; null where it writes a value,
   * which the word then writes. A held record or a class of the JDK the change refuses by name is a
   * value too, handed across. The plans of nested pairs it makes are kept only where it gives a
   * step.
   */
  private Renamed<T> renamed(
    final String field,
    final String heldName,
    final String sentName,
    final T held,
    final T sent,
    final Property<T> property,
    final Property<T> sentProperty,
    final String top,
    final Map<String, Plan<T>> pairs,
    final Set<String> excepted
  ) {
    if (sentProperty == null) return null;
    final var refusals = new ArrayList<String>();
    final var steps = new ArrayList<Step<T>>();
    final var tried = new LinkedHashMap<>(pairs);
    final var name = property.name();
    pair(
      field,
      heldName,
      sentName,
      held,
      sent,
      property,
      Map.of(name, sentProperty),
      top,
      null,
      refusals,
      steps,
      new HashSet<>(),
      tried,
      excepted
    );
    if (!refusals.isEmpty()) {
      final var heldType = props.erasure(property.member());
      final var value = props.isRecordType(heldType) || props.typeName(heldType).startsWith("java.");
      return value ? null : new Renamed<>(null, List.copyOf(refusals));
    }
    if (steps.size() != 1) return null;
    final Step<T> step = switch (steps.getFirst()) {
      case Nested<T> nested -> nested;
      case Values<T> values -> values;
      case Entries<T> entries -> entries;
      case Refer<T> refer -> new Refer<>(name, sentProperty.name(), refer.reference(), refer.carried());
      default -> null;
    };
    if (step == null) return null;
    pairs.putAll(tried);
    return new Renamed<>(step, List.of());
  }

  /** What a renamed property does: its step, or the refusals it meets. */
  private record Renamed<T>(Step<T> step, List<String> refusals) {}

  /**
   * The step writing held {@code property} of {@code held} from its sent namesake on {@code sent},
   * or its refusal. {@code top} is the accessor of the held property at the mapper's own pair, null
   * below it, where no word reaches and so no {@code protect} can be proposed.
   */
  private void pair(
    final String field,
    final String heldPath,
    final String sentPath,
    final T held,
    final T sent,
    final Property<T> property,
    final Map<String, Property<T>> sentProps,
    final String top,
    final String handOver,
    final List<String> refusals,
    final List<Step<T>> steps,
    final Set<String> read,
    final Map<String, Plan<T>> pairs,
    final Set<String> excepted
  ) {
    final var name = property.name();
    final var path = heldPath + "." + name;
    final var sentProperty = sentProps.get(name);
    final var sentName = props.simpleName(sent);
    // What is sent says what may be written: a held property nothing sent names is not written.
    if (sentProperty == null) return;
    // The sent property read, which a renamed held property reads under another name.
    final var sentKey = sentProperty.name();
    read.add(sentKey);
    // At the mapper's own pair, a held property its sent namesake cannot write is left as it is by
    // taking the namesake out of what is sent.
    final var protect = top == null ? handOver : "take " + sentKey + " out of " + sentName;
    final var heldType = property.member();
    final var sentType = sentProperty.member();
    final var sentAt = sentPath + "." + sentKey;
    // The constant an updater of the objects this property holds would be declared as.
    final var constant = ApplyWording.constant(name);
    final var reference = facts.reference(held, name);
    if (reference != null && !props.isAssignable(sentType, reference.entity())) {
      refer(field, path, sentAt, held, sent, name, sentType, reference, protect, refusals, steps);
      return;
    }
    if (collection(heldType) || collection(sentType)) {
      final var entries = entries(heldType, sentType);
      if (entries != null) {
        final var heldValue = entries.get(0);
        final var sentValue = entries.get(1);
        if (!facts.buildable(heldValue)) {
          refusals.add(
            ApplyWording.notBuildable(
              field,
              path,
              props.simpleName(heldValue),
              props.isAbstractType(heldValue),
              protect
            )
          );
          return;
        }
        final var naming = "each(" + props.simpleName(held) + "::" + facts.accessor(held, name) + ", " + constant + ")";
        final var key = planPair(
          field,
          path,
          sentAt,
          heldValue,
          sentValue,
          handOver,
          naming,
          refusals,
          pairs,
          excepted
        );
        steps.add(new Entries<>(name, sentKey, heldType, key));
        return;
      }
      if (valuesFit(heldType, sentType)) {
        steps.add(new Values<>(name, sentKey, heldType, null));
        return;
      }
      // A container of values another container holds once converted, its values as map converts
      // them, a list against a set included.
      if (chains.convertsAsValue(sentType, heldType, name)) {
        steps.add(new Values<>(name, sentKey, heldType, sentType));
        return;
      }
      final var heldElement = element(heldType);
      final var sentElement = element(sentType);
      if (heldElement != null && sentElement != null) {
        refusals.add(
          ApplyWording.elementsDiffer(
            field,
            path,
            props.simpleName(props.erasure(heldElement)),
            sentAt,
            props.simpleName(props.erasure(sentElement)),
            top != null
              ? "Write .each(" +
                top +
                ", " +
                RefusalLayout.UNKNOWN +
                "), an updater of " +
                props.simpleName(props.erasure(sentElement)) +
                " into " +
                props.simpleName(props.erasure(heldElement)) +
                ", or " +
                protect
              : "Write " + RefusalLayout.UNKNOWN + ", the two of one class"
          )
        );
        return;
      }
      differ(field, path, held, sent, name, heldType, sentAt, sentType, protect, top, sentKey, refusals);
      return;
    }
    // A number or a boolean is copied only into its own type, boxed or not, or widened as
    // map(...).to(...) widens it: no unboxing followed by a widening a compiler alone allows.
    final var boxedSent = props.boxed(props.erasure(sentType));
    final var boxedHeld = props.boxed(props.erasure(heldType));
    final var scalar = props.isPrimitive(heldType) || props.isPrimitive(sentType) || widens(sentType, heldType) != null;
    if (scalar) {
      final var widen = props.sameType(boxedSent, boxedHeld) ? null : widens(sentType, heldType);
      if (widen == null && !props.sameType(boxedSent, boxedHeld)) {
        if (chains.convertsAsValue(sentType, heldType, name)) {
          converted(field, path, held, sent, property, sentKey, sentType, protect, refusals, steps, excepted);
          return;
        }
        differ(field, path, held, sent, name, heldType, sentAt, sentType, protect, top, sentKey, refusals);
        return;
      }
      if (!facts.setter(held, name)) {
        unwritable(field, path, held, sent, property, sentKey, protect, refusals, excepted);
        return;
      }
      steps.add(new Copy<>(name, sentKey, heldType, props.isPrimitive(heldType), false, widen, null));
      return;
    }
    if (props.isAssignable(sentType, heldType) && !nestable(heldType)) {
      if (!facts.setter(held, name)) {
        unwritable(field, path, held, sent, property, sentKey, protect, refusals, excepted);
        return;
      }
      steps.add(new Copy<>(name, sentKey, heldType, false, false, null, null));
      return;
    }
    // A value of another type, which map converts by name into a property of the held one's type:
    // text into an enum, a number or a boolean, an enum by its constants' names, a wider number, a
    // value into an Optional and out of one.
    if (!(nestable(heldType) && nestable(sentType)) && chains.convertsAsValue(sentType, heldType, name)) {
      converted(field, path, held, sent, property, sentKey, sentType, protect, refusals, steps, excepted);
      return;
    }
    if (nestable(heldType) && nestable(sentType)) {
      if (props.isRecordType(heldType)) {
        final var across =
          top != null && props.isAssignable(sentType, heldType)
            ? "Write set(" +
              top +
              ").from(" +
              sentName +
              "::" +
              name(sent, sentKey) +
              "), puts the " +
              props.simpleName(heldType) +
              " that was sent in its place, or " +
              protect
            : null;
        refusals.add(
          ApplyWording.nestedRecord(field, path, props.simpleName(heldType), across != null ? across : handOver)
        );
        return;
      }
      if (!facts.setter(held, name)) {
        unwritable(field, path, held, sent, property, sentKey, protect, refusals, excepted);
        return;
      }
      // Below the mapper's own pair no word reaches. A mutable object of the sender's becomes part
      // of the held graph only through a step that makes the held one.
      final var across =
        top != null
          ? "write set(" +
            top +
            ").from(" +
            sentName +
            "::" +
            name(sent, sentKey) +
            ", ...) with a step making " +
            ApplyWording.article(props.simpleName(heldType)) +
            " of " +
            ApplyWording.article(props.simpleName(props.erasure(sentType))) +
            ", or " +
            protect
          : handOver;
      if (!facts.buildable(heldType)) {
        refusals.add(
          ApplyWording.notBuildable(field, path, props.simpleName(heldType), props.isAbstractType(heldType), across)
        );
        return;
      }
      final var key = planPair(
        field,
        path,
        sentAt,
        heldType,
        sentType,
        top != null && props.isAssignable(sentType, heldType) ? across : handOver,
        "set(" +
          props.simpleName(held) +
          "::" +
          facts.accessor(held, name) +
          ").from(" +
          sentName +
          "::" +
          name(sent, sentKey) +
          ", " +
          constant +
          ")",
        refusals,
        pairs,
        excepted
      );
      steps.add(new Nested<>(name, sentKey, key));
      return;
    }
    differ(field, path, held, sent, name, heldType, sentAt, sentType, protect, top, sentKey, refusals);
  }

  /** The held property {@code name}, a value of another type map converts, written converted. */
  private void converted(
    final String field,
    final String path,
    final T held,
    final T sent,
    final Property<T> property,
    final String sentKey,
    final T sentType,
    final String protect,
    final List<String> refusals,
    final List<Step<T>> steps,
    final Set<String> excepted
  ) {
    final var name = property.name();
    final var heldType = property.member();
    if (!facts.setter(held, name)) {
      unwritable(field, path, held, sent, property, sentKey, protect, refusals, excepted);
      return;
    }
    steps.add(new Copy<>(name, sentKey, heldType, props.isPrimitive(heldType), false, null, sentType));
  }

  /**
   * The held {@code property} of {@code held}, which has no setter for it, written from its sent
   * namesake {@code sentKey} of {@code sent}: left alone where {@code ignoring} names the sent
   * property, which nothing then reads, and refused otherwise, offering that {@code ignoring}.
   */
  private void unwritable(
    final String field,
    final String path,
    final T held,
    final T sent,
    final Property<T> property,
    final String sentKey,
    final String protect,
    final List<String> refusals,
    final Set<String> excepted
  ) {
    final var key = exceptKey(sent, sentKey);
    if (excepted.contains(key)) return;
    final var shown = chains.shown(property.declared());
    final var owner = props.simpleName(held);
    final var setter = setter(property.name());
    final var named = props.simpleName(sent) + "::" + facts.accessor(sent, sentKey);
    refusals.add(
      OFFER +
        key +
        OFFER +
        ApplyWording.noSetter(field, path, owner, setter, shown, protect, named) +
        OFFER +
        ApplyWording.noSetter(field, path, owner, setter, shown, protect)
    );
  }

  /**
   * Leads a refusal offering {@code ignoring} for a sent property, then the sent property's key,
   * the refusal with the offer and the refusal without it, each after another: an {@code ignoring}
   * answers it only where nothing else reads that property.
   */
  private static final String OFFER = "\u0000";

  /**
   * {@code refusals} of the change of {@code sent}, each a refusal {@link #OFFER} leads offering
   * its {@code ignoring} only where no step of {@code steps}, or of a plan among {@code pairs},
   * reads the sent property it names: there the {@code ignoring} leaves the held property alone and
   * is refused nowhere else.
   */
  private List<String> offered(
    final List<String> refusals,
    final T sent,
    final List<Step<T>> steps,
    final Map<String, Plan<T>> pairs
  ) {
    final var reads = new HashSet<String>();
    for (final var step : steps) {
      final var read = sentOf(step);
      if (read != null) reads.add(exceptKey(sent, read));
    }
    for (final var plan : pairs.values()) {
      if (plan == null) continue;
      for (final var step : plan.steps()) {
        final var read = sentOf(step);
        if (read != null) reads.add(exceptKey(plan.sent(), read));
      }
    }
    final var out = new ArrayList<String>(refusals.size());
    for (final var refusal : refusals) {
      if (!refusal.startsWith(OFFER)) {
        out.add(refusal);
        continue;
      }
      final var parts = refusal.substring(OFFER.length()).split(OFFER, -1);
      out.add(reads.contains(parts[0]) ? parts[2] : parts[1]);
    }
    return out;
  }

  /** The sent property {@code step} reads, or null where it reads none by name. */
  private static <T> String sentOf(final Step<T> step) {
    return switch (step) {
      case Copy<T> copy -> copy.sent();
      case Nested<T> nested -> nested.sent();
      case Values<T> values -> values.sent();
      case Entries<T> entries -> entries.sent();
      case Refer<T> refer -> refer.sent();
      case Each<T> written -> written.sent();
      case EachValue<T> written -> written.sent();
      case Worded<T> __ -> null;
      case Defaulted<T> defaulted -> defaulted.sent();
    };
  }

  /**
   * The sent key's type where it converts into the held key's, else null where Java compares them.
   */
  private T keyConverts(final T held, final T sent) {
    return comparable(held, sent) ? null : sent;
  }

  /**
   * The key of the plan changing a {@code held} object from a {@code sent} one, property by
   * property, made the first time the pair is met; a pair met again, as a recursive type meets it,
   * takes the plan made the first time. A change makes a new {@code held} from a {@code sent} where
   * none is held, and no word reaches below the mapper's own pair, so each property of it that
   * nothing sent names, that the persistence mapping does not fill and that is no back-reference is
   * refused, with {@code naming}, the word naming an updater in its place.
   */
  private String planPair(
    final String field,
    final String path,
    final String sentAt,
    final T held,
    final T sent,
    final String handOver,
    final String naming,
    final List<String> refusals,
    final Map<String, Plan<T>> pairs,
    final Set<String> excepted
  ) {
    final var key = pairKey(sent, held);
    if (pairs.containsKey(key)) return key;
    pairs.put(key, null);
    final var nestedSteps = new ArrayList<Step<T>>();
    final var nestedRead = new HashSet<String>();
    final var nestedSent = byName(sent);
    for (final var nested : byName(held).values()) {
      if (facts.generated(held, nested.name())) continue;
      pair(
        field,
        path,
        sentAt,
        held,
        sent,
        nested,
        nestedSent,
        null,
        handOver,
        refusals,
        nestedSteps,
        nestedRead,
        pairs,
        excepted
      );
    }
    final var unset = new ArrayList<Property<T>>();
    for (final var nested : byName(held).values()) {
      final var name = nested.name();
      if (
        nestedSent.containsKey(name) ||
        facts.generated(held, name) ||
        !facts.setter(held, name) ||
        EntityFacts.pointsBack(props, facts, held, name)
      ) continue;
      unset.add(nested);
    }
    if (!unset.isEmpty()) refusals.add(
      ApplyWording.nestedGetsNone(
        field,
        props.simpleName(held),
        path.substring(path.indexOf('.') + 1),
        names(unset),
        accessors(held, unset),
        props.simpleName(sent),
        unset.size() == 1 ? chains.shown(unset.getFirst().declared()) : null,
        facts.buildable(held),
        naming,
        naming.substring(naming.indexOf('(') + 1, naming.indexOf("::"))
      )
    );
    for (final var sentOne : nestedSent.values()) {
      final var except = !nestedRead.contains(sentOne.name()) && excepted.contains(exceptKey(sent, sentOne.name()));
      if (props.isPrimitive(sentOne.member()) && !except) refusals.add(
        ApplyWording.primitiveSent(field, sentAt + "." + sentOne.name(), props.simpleName(sentOne.member()))
      );
      if (!nestedRead.contains(sentOne.name()) && !except) refusals.add(
        ApplyWording.unread(
          field,
          sentAt + "." + sentOne.name(),
          null,
          props.simpleName(sent) + "::" + name(sent, sentOne.name()),
          props.simpleName(sent),
          chains.shown(sentOne.declared()),
          props.simpleName(held),
          byName(held).containsKey(sentOne.name())
        )
      );
    }
    pairs.put(key, new Plan<>(sent, held, List.copyOf(nestedSteps), null, null, false, pairs, List.of(), null));
    return key;
  }

  /**
   * The value types, held and sent, of two maps whose values are objects a change writes property
   * by property and whose keys fit, else null.
   */
  private List<T> entries(final T held, final T sent) {
    if (!map(held) || !map(sent)) return null;
    final var heldArgs = props.typeArgumentsAs(held, PropertySystem.WellKnown.MAP);
    final var sentArgs = props.typeArgumentsAs(sent, PropertySystem.WellKnown.MAP);
    if (heldArgs.size() != 2 || sentArgs.size() != 2) return null;
    if (!props.isAssignable(sentArgs.get(0), heldArgs.get(0))) return null;
    final var heldValue = heldArgs.get(1);
    final var sentValue = sentArgs.get(1);
    if (props.isWildcard(heldValue) || props.isWildcard(sentValue)) return null;
    if (!nestable(heldValue) || !nestable(sentValue) || props.isRecordType(heldValue)) return null;
    return List.of(heldValue, sentValue);
  }

  private void differ(
    final String field,
    final String path,
    final T held,
    final T sent,
    final String name,
    final T heldType,
    final String sentAt,
    final T sentType,
    final String protect,
    final String top,
    final String sentKey,
    final List<String> refusals
  ) {
    // At the mapper's own pair a word reaches the property: the line map proposes for the pair.
    final var line =
      top == null
        ? null
        : chains.lineFor(
            "set(" + top + ").from(" + props.simpleName(sent) + "::" + name(sent, sentKey) + ")",
            sent,
            sentType,
            heldType,
            name
          );
    refusals.add(
      ApplyWording.typesDiffer(
        field,
        path,
        props.simpleName(props.erasure(heldType)),
        sentAt,
        props.simpleName(props.erasure(sentType)),
        protect == null
          ? null
          : line == null
            ? "Write " + RefusalLayout.UNKNOWN + ", the two of one type, or " + protect
            : line + ", or " + protect
      )
    );
  }

  /**
   * Whether a sent collection or map writes as values into the held one: of one type, or two
   * collections, or two maps, whose elements the held one can take.
   */
  private boolean valuesFit(final T held, final T sent) {
    if (props.sameType(held, sent) || (collection(held) && props.isAssignable(sent, held))) return true;
    final var heldElement = element(held);
    final var sentElement = element(sent);
    if (heldElement != null && sentElement != null) return props.isAssignable(sentElement, heldElement);
    if (map(held) && map(sent)) {
      final var heldArgs = props.typeArgumentsAs(held, PropertySystem.WellKnown.MAP);
      final var sentArgs = props.typeArgumentsAs(sent, PropertySystem.WellKnown.MAP);
      return (
        heldArgs.size() == 2 &&
        sentArgs.size() == 2 &&
        props.isAssignable(sentArgs.get(0), heldArgs.get(0)) &&
        props.isAssignable(sentArgs.get(1), heldArgs.get(1))
      );
    }
    return false;
  }

  private boolean map(final T type) {
    return props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.MAP);
  }

  /** The numbers each boxed number widens into, as {@code map(...).to(...)} widens them. */
  private static final Map<String, List<String>> WIDENS = Map.of(
    "Byte",
    List.of("Short", "Integer", "Long", "Float", "Double"),
    "Short",
    List.of("Integer", "Long", "Float", "Double"),
    "Integer",
    List.of("Long", "Float", "Double"),
    "Long",
    List.of("Float", "Double"),
    "Float",
    List.of("Double")
  );

  /**
   * The boxed simple name of {@code held} where a {@code sent} number widens into it, else null.
   */
  private String widens(final T sent, final T held) {
    final var from = props.boxed(props.erasure(sent));
    final var to = props.boxed(props.erasure(held));
    if (!props.packageName(from).equals("java.lang") || !props.packageName(to).equals("java.lang")) return null;
    final var into = WIDENS.get(props.simpleName(from));
    return into != null && into.contains(props.simpleName(to)) ? props.simpleName(to) : null;
  }

  /** A held reference to an entity, written from the identifier its sent namesake sends. */
  private void refer(
    final String field,
    final String path,
    final String sentAt,
    final T held,
    final T sent,
    final String name,
    final T sentType,
    final EntityFacts.Reference<T> reference,
    final String top,
    final List<String> refusals,
    final List<Step<T>> steps
  ) {
    final var entity = props.simpleName(reference.entity());
    final var sentName = props.simpleName(props.boxed(props.erasure(sentType)));
    final var identifierType =
      reference.identifierType() == null ? null : props.boxed(props.erasure(reference.identifierType()));
    final var refused = ApplyWording.referenceRefused(
      field,
      path,
      entity,
      sentAt,
      sentName,
      reference.identifier(),
      identifierType == null ? null : props.simpleName(identifierType),
      top
    );
    switch (EntityFacts.shape(props, sentType, reference)) {
      case SENT -> steps.add(new Refer<>(name, name, reference, null));
      case CARRIED -> steps.add(new Refer<>(name, name, reference, reference.identifier()));
      case REFUSED -> refusals.add(refused);
    }
  }

  /**
   * The properties of {@code type} in the alphabetical order of their names, which is the order a
   * change writes them in, and asks beans in, on both paths: one the runtime path knows with no
   * source, where a class's methods come in no order.
   */
  private Map<String, Property<T>> byName(final T type) {
    final var named = new TreeMap<String, Property<T>>();
    for (final var property : props.properties(type)) named.put(property.name(), property);
    return named;
  }

  /** Whether {@code type} is a collection or a map, which a change writes as values. */
  private boolean collection(final T type) {
    return (
      props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.COLLECTION) ||
      props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.MAP)
    );
  }

  /**
   * The element type of the sent collection {@code type}: as {@link #element}, a wildcard extending
   * a class read as that class, which every element sent is.
   */
  private T sentElement(final T type) {
    if (!props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.COLLECTION)) return null;
    final var arguments = props.typeArgumentsAs(type, PropertySystem.WellKnown.COLLECTION);
    if (arguments.size() != 1) return null;
    final var argument = arguments.getFirst();
    if (!props.isWildcard(argument)) return argument;
    final var upper = props.upperBound(argument);
    return upper == null || props.lowerBound(argument) != null ? null : upper;
  }

  /** The element of a collection type, or null. */
  private T element(final T type) {
    if (!props.isSubtypeOf(props.rawType(type), PropertySystem.WellKnown.COLLECTION)) return null;
    final var arguments = props.typeArgumentsAs(type, PropertySystem.WellKnown.COLLECTION);
    return arguments.size() == 1 && !props.isWildcard(arguments.getFirst()) ? arguments.getFirst() : null;
  }

  /**
   * Whether {@code type} is a class whose properties a change writes one by one: a record or bean
   * of the application, not a type of the platform, an enum, an interface or an array.
   */
  private boolean nestable(final T type) {
    if (!props.isClassType(type) || props.isPrimitive(type) || props.isArrayType(type)) return false;
    if (props.isEnumType(type) || props.isInterfaceType(type)) return false;
    final var pkg = props.packageName(type);
    if (pkg.startsWith("java.") || pkg.startsWith("javax.") || pkg.startsWith("jdk.")) return false;
    return !props.properties(type).isEmpty();
  }

  /** Whether a held key and a sent key of these types can ever be equal. */
  private boolean comparable(final T held, final T sent) {
    final var a = props.boxed(props.erasure(held));
    final var b = props.boxed(props.erasure(sent));
    return props.isAssignable(a, b) || props.isAssignable(b, a);
  }

  /** The setter of {@code property}, as a refusal names it. */
  private static String setter(final String property) {
    return "set" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
  }
}

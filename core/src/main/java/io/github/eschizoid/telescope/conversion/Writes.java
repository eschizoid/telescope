package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>Codegen-support seam — NOT public API.</b> The writes a change of an object makes, gathered
 * while the change is worked out and made together once nothing is left to refuse: every bean is
 * asked, every step run, every new element built and every refusal made before the first of them.
 * Held only for the length of one {@code update} or {@code replace}.
 *
 * <p>The one exception is a set telling its elements apart by the elements themselves: what it
 * makes of an element once written can only be seen by writing it, so the writes into its matched
 * elements are made while the change is worked out, before every other write, each remembering the
 * value it replaced. A refusal made after them, the set's own or any other, puts those values back
 * first, so nothing is written.
 */
public final class Writes {

  /** A write, made when it runs, giving what puts back the value it replaced. */
  @FunctionalInterface
  public interface Write {
    /** Makes the write, and gives what undoes it. */
    Runnable make();
  }

  // Each made the first time it is needed, so a change that adds no write, or enters no nested
  // object, allocates none of them.
  private List<Write> writes;
  private List<Runnable> made;
  private Map<Object, Boolean> entered;
  private Map<Object, Map<String, Object>> latest;

  // Whether these writes are made early, by makeNow, and so may be undone.
  private final boolean undoable;

  /** An empty list of writes. */
  public Writes() {
    this(false);
  }

  private Writes(final boolean undoable) {
    this.undoable = undoable;
  }

  /** An empty list of writes made early, by {@link #makeNow}, each of which may be undone. */
  static Writes undoable() {
    return new Writes(true);
  }

  /** Whether these writes are made early, by {@link #makeNow}, each of which may be undone. */
  boolean isUndoable() {
    return undoable;
  }

  /** Adds {@code write}, made after every write added before it. */
  public void add(final Write write) {
    if (writes == null) writes = new ArrayList<>();
    writes.add(write);
  }

  /**
   * Adds the write of {@code value} through {@code write}, made after every write added before it,
   * the value {@code read} gives now being the one put back: every getter is called before the
   * first write, so a getter that fails leaves nothing written.
   */
  public <V> void set(final Supplier<? extends V> read, final Consumer<? super V> write, final V value) {
    final V old = read.get();
    add(() -> {
      write.accept(value);
      return () -> write.accept(old);
    });
  }

  /**
   * Adds the write of {@code value} into {@code owner} through {@code setter}, made after every
   * write added before it, {@code old}, the value its getter gave once {@code value} was worked
   * out, being the one put back. Every getter is called before the first write, so a getter that
   * fails leaves nothing written. One object holds the write and its undoing.
   */
  public <O, V> void set(final O owner, final V value, final BiConsumer<? super O, ? super V> setter, final V old) {
    add(new Setting<>(owner, old, setter, value));
  }

  /** The write of {@code value} into {@code owner}, which undoes itself by writing {@code old}. */
  private record Setting<O, V>(
    O owner,
    V old,
    BiConsumer<? super O, ? super V> setter,
    V value
  ) implements Write, Runnable {
    @Override
    public Runnable make() {
      setter.accept(owner, value);
      return this;
    }

    @Override
    public void run() {
      setter.accept(owner, old);
    }
  }

  /**
   * The collection or map a write already added sets {@code property} of {@code owner} to, or
   * {@code held} where none does: an object two properties of one change reach keeps what each
   * writes, with no getter called once the writes start.
   */
  public Object latest(final Object owner, final String property, final Object held) {
    final var set = latest == null ? null : latest.get(owner);
    return set == null || !set.containsKey(property) ? held : set.get(property);
  }

  /** Remembers that a write added sets {@code property} of {@code owner} to {@code value}. */
  public void setsTo(final Object owner, final String property, final Object value) {
    if (latest == null) latest = new IdentityHashMap<>();
    latest.computeIfAbsent(owner, unused -> new HashMap<>()).put(property, value);
  }

  /** How many writes were added so far and not made. */
  public int size() {
    return writes == null ? 0 : writes.size();
  }

  /**
   * Makes now every write {@code early} holds, and remembers how to undo each of them, and every
   * write {@code early} made before, so {@link #undo} puts them back.
   */
  public void makeNow(final Writes early) {
    if (made == null) made = new ArrayList<>();
    if (early.made != null) {
      made.addAll(early.made);
      early.made.clear();
    }
    if (early.writes != null) {
      for (final var write : early.writes) made.add(write.make());
      early.writes.clear();
    }
  }

  /** Whether a write was made by {@link #makeNow}. */
  boolean madeAny() {
    return made != null && !made.isEmpty();
  }

  /** Puts back, last first, every value a write made by {@link #makeNow} replaced. */
  public void undo() {
    if (made == null) return;
    for (var i = made.size() - 1; i >= 0; i--) made.get(i).run();
    made.clear();
  }

  /**
   * Marks {@code sent}, a nested object, as being worked out, so an object that contains itself is
   * refused rather than followed without end; a reference sent inside it is named under {@code
   * field}. Each enter is followed by a {@link #leave}, however the nested object's change ends, as
   * the other properties of the change are worked out after a refusal.
   *
   * @throws RefusedValueException where {@code sent} is already being worked out, naming {@code
   *     field}, where the client sent it
   */
  public void enter(final Object sent, final String field) {
    if (entered == null) entered = new IdentityHashMap<>();
    if (entered.put(sent, Boolean.TRUE) != null) throw new RefusedValueException(
      field,
      ApplyWording.sentContainsItself()
    );
    final var references = ContainerCopy.referencesOpen();
    if (references != null) references.enterProperty(field);
  }

  /** Marks {@code sent} as worked out. */
  public void leave(final Object sent) {
    if (entered != null) entered.remove(sent);
    final var references = ContainerCopy.referencesOpen();
    if (references != null) references.leaveProperty();
  }

  /** Makes every write, in the order they were added. */
  public void run() {
    if (writes != null) {
      for (final var write : writes) write.make();
      writes.clear();
    }
    if (made != null) made.clear();
  }
}

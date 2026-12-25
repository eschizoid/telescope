package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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

  private final List<Write> writes = new ArrayList<>();
  private final List<Runnable> made = new ArrayList<>();
  private final Map<Object, Boolean> entered = new IdentityHashMap<>();
  private final Map<Object, Map<String, Object>> latest = new IdentityHashMap<>();

  /** An empty list of writes. */
  public Writes() {}

  /** Adds {@code write}, made after every write added before it. */
  public void add(final Write write) {
    writes.add(write);
  }

  /**
   * Adds the write of {@code value} through {@code write}, made after every write added before it,
   * the value {@code read} gives now being the one put back: every getter is called before the
   * first write, so a getter that fails leaves nothing written.
   */
  public <V> void set(final Supplier<? extends V> read, final Consumer<? super V> write, final V value) {
    final V old = read.get();
    writes.add(() -> {
      write.accept(value);
      return () -> write.accept(old);
    });
  }

  /**
   * The collection or map a write already added sets {@code property} of {@code owner} to, or
   * {@code held} where none does: an object two properties of one change reach keeps what each
   * writes, with no getter called once the writes start.
   */
  public Object latest(final Object owner, final String property, final Object held) {
    final var set = latest.get(owner);
    return set == null || !set.containsKey(property) ? held : set.get(property);
  }

  /** Remembers that a write added sets {@code property} of {@code owner} to {@code value}. */
  public void setsTo(final Object owner, final String property, final Object value) {
    latest.computeIfAbsent(owner, unused -> new HashMap<>()).put(property, value);
  }

  /** How many writes were added so far and not made. */
  public int size() {
    return writes.size();
  }

  /**
   * Makes now every write {@code early} holds, and remembers how to undo each of them, and every
   * write {@code early} made before, so {@link #undo} puts them back.
   */
  public void makeNow(final Writes early) {
    made.addAll(early.made);
    early.made.clear();
    for (final var write : early.writes) made.add(write.make());
    early.writes.clear();
  }

  /** Whether a write was made by {@link #makeNow}. */
  boolean madeAny() {
    return !made.isEmpty();
  }

  /** Puts back, last first, every value a write made by {@link #makeNow} replaced. */
  public void undo() {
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
    if (entered.put(sent, Boolean.TRUE) != null) throw new RefusedValueException(
      field,
      ApplyWording.sentContainsItself()
    );
    final var references = ContainerCopy.referencesOpen();
    if (references != null) references.enterProperty(field);
  }

  /** Marks {@code sent} as worked out. */
  public void leave(final Object sent) {
    entered.remove(sent);
    final var references = ContainerCopy.referencesOpen();
    if (references != null) references.leaveProperty();
  }

  /** Makes every write, in the order they were added. */
  public void run() {
    for (final var write : writes) write.make();
    writes.clear();
    made.clear();
  }
}

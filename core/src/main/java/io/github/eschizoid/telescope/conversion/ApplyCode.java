package io.github.eschizoid.telescope.conversion;

import java.util.List;

/**
 * <b>Codegen-support seam — NOT public API.</b> What a mapper declared by {@code
 * apply(Sent.class).to(Held.class)} runs: the code the processor generates for it, or the runtime
 * path's own reading of its words. {@link #prepare} works a change out whole, at every depth, and
 * makes every refusal, gathering the writes, which are made only once it returns.
 *
 * <p>{@code services} holds one value for each need {@link #needs()} lists, of each class once, in
 * the order the needs first name them.
 *
 * @param <P> what a change sends
 * @param <E> what it changes
 */
public interface ApplyCode<P, E> {
  /**
   * The field the code was generated for, as the binary name of its class, {@code #} and its name;
   * null for the runtime path.
   */
  String field();

  /** The kinds of the words the code was generated from, in order; empty for the runtime path. */
  List<String> words();

  /** The services the code calls, its own words' and those of the mappers it converts through. */
  List<ServiceNeeds.Need> needs();

  /**
   * A new {@code E} built whole from {@code sent}: every property a word or a namesake writes,
   * nulls included; a protected property, and one the persistence mapping generates, keeps what a
   * new {@code E} holds. Null for a null {@code sent}.
   */
  E forward(P sent, Object[] services);

  /**
   * Works out the change of {@code sent} into {@code held}, at every depth, and adds each write it
   * makes to {@code writes}, writing nothing itself: it reads what was sent, asks every bean, runs
   * every step and builds every new element now, and refuses a key no held element has, a key sent
   * twice, a null element, two held elements of one key, an {@code update} through a mapper with no
   * {@code matching}, a null for a primitive in a {@code replace}, a reference naming no entity and
   * a collection nothing can write into.
   *
   * @param update whether the change is an {@code update}, else a {@code replace}
   */
  void prepare(E held, P sent, boolean update, Object[] services, Writes writes);

  /**
   * Makes the change of {@code sent} into {@code held}, an {@code update} where {@code update},
   * else a {@code replace}: worked out whole by {@link #prepare}, and written only where nothing
   * was refused. Generated code whose change copies sent values only overrides it, working the
   * change out with nothing to gather and leaving any refusal to {@link #prepare}.
   */
  default void change(final E held, final P sent, final boolean update, final Object[] services) {
    Changes.change(writes -> prepare(held, sent, update, services, writes));
  }

  /** Whether the mapper has a {@code matching}, which {@link #key} and {@link #heldKey} read. */
  boolean keyed();

  /** The key {@code sent} names, or null where it names none: a new element. */
  Object key(P sent);

  /** The key {@code held} has. */
  Object heldKey(E held);

  /**
   * Whether {@code sent} sends nothing: each of its properties null, or an object that sends
   * nothing itself, at every depth.
   */
  boolean nothing(P sent);
}

package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.ApplyChain;
import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticReport;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Supplier;

/**
 * Changes an object you already have from what a change sends, built by {@link
 * Telescope#apply(Class)}:
 *
 * <pre>{@code
 * Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class).to(Order.class)
 *     .each(Order::getLines, ORDER_LINE)
 *     .protect(Order::getNumber, Order::getCustomer, Order::getVersion);
 *
 * ORDER_CHANGES.update(order, changes);   // only what was sent, at every depth
 * ORDER_CHANGES.replace(order, changes);  // everything; the list sent is the list
 * }</pre>
 *
 * <p>Both return the object they were given, never a copy, and make every refusal before the first
 * write. An updater is no {@code java.util.function.Function}, and no {@link TwoWayMapper}, {@link
 * Mapper} or {@link EditMapper}: it makes no new object of its own, and a mapper of {@link
 * Telescope#map(Class)} that names it in an {@code each} makes the new elements.
 *
 * <p>A collection gets its new contents in place where it is the JDK's own kind or one the
 * persistence provider manages, and its getter gives that same collection again; any other goes
 * through the setter. A {@code TreeSet}, or a set of elements with an {@code equals} of their own,
 * has its matched elements written first and is then asked what it makes of them: elements equal by
 * their key change freely, the set takes its elements again where an order or a hash moved, and
 * where two have become one, the old values are put back and the change refused. A setter that does
 * more than set its property is not undone by that. A getter that copies the elements themselves
 * would lose a change to a matched one, so it is refused.
 *
 * @param <P> what a change sends
 * @param <E> what it changes
 */
public abstract class Updater<P, E> {

  private final Class<P> sourceClass;
  private final Class<E> targetClass;
  private final ServiceNeeds services;
  private final Supplier<List<OpticNode>> trail;

  /**
   * <b>Module-internal seam — NOT public API.</b> The state of the updater a chain started by
   * {@code Telescope.apply(...)} is: {@link #needs()} and {@link #with} answer through {@code
   * services}, and {@link #explain()} reports what {@code trail} gives the first time it is asked.
   *
   * @throws IllegalArgumentException for any class but the chain's own
   */
  protected Updater(
    final Class<P> sourceClass,
    final Class<E> targetClass,
    final ServiceNeeds services,
    final Supplier<List<OpticNode>> trail
  ) {
    if (!(this instanceof ApplyChain<?, ?>)) throw new IllegalArgumentException(
      "Only a chain started by Telescope.apply(...) is an Updater"
    );
    this.sourceClass = sourceClass;
    this.targetClass = targetClass;
    this.services = services;
    this.trail = trail;
  }

  /**
   * Writes into {@code held} only what {@code sent} sends, at every depth, and returns {@code held}
   * itself. A null was not sent, and a {@code using} or a {@code to} is no value sent, so the
   * property it writes stays as it is. A matched element is updated, a sent element with no key is
   * added, built whole, a held element not sent stays, and an empty collection changes nothing.
   * Nothing is written for a null {@code sent}.
   *
   * @return {@code held} itself
   * @throws NullPointerException if {@code held} is null
   * @throws RefusedValueException for a sent key {@code held} holds no element of, a key sent
   *     twice, or a reference naming no entity, before anything is written
   */
  public abstract E update(E held, P sent);

  /**
   * Writes everything {@code sent} sends into {@code held}, a null included, and returns {@code
   * held} itself: a collection sent is the collection, held elements not sent are removed, and a
   * protected property keeps what {@code held} holds.
   *
   * @return {@code held} itself
   * @throws NullPointerException if {@code held} or {@code sent} is null
   * @throws RefusedValueException for a sent key {@code held} holds no element of, a key sent
   *     twice, a null sent for a primitive, or a reference naming no entity, before anything is
   *     written
   */
  public abstract E replace(E held, P sent);

  /** The services this updater's words call, their own and those of the updaters they name. */
  final ServiceNeeds serviceNeeds() {
    return services;
  }

  /**
   * The classes of the objects this updater's {@code using} words call, then those of each updater
   * an {@code each} names, each class once, which {@link #with} hands it. Empty for an updater
   * calling none.
   */
  public final List<Class<?>> needs() {
    return services.classes();
  }

  /**
   * A copy of this updater bound to {@code services}, one value for each class {@link #needs()}
   * lists. In an application on a telescope starter, the container injects the field's updater
   * already bound; {@code with} is for code with no container and for tests.
   *
   * @throws IllegalArgumentException naming what is wrong, for a null, a value no service accepts,
   *     two values for one service, or a service not given
   */
  @SuppressWarnings("unchecked")
  public final Updater<P, E> with(final Object... services) {
    return (Updater<P, E>) this.services.bind(this, services);
  }

  /**
   * What this updater does, as a queryable {@link OpticReport}: which path runs it, and each
   * service a word calls, its own and those of the updaters it names, once, bound or not.
   */
  public final OpticReport explain() {
    final var calls = new LinkedHashSet<OpticNode>();
    for (final var need : services.needs()) calls.add(need.node(services.isBound()));
    final var nodes = new ArrayList<>(trail.get());
    nodes.addAll(calls);
    return new OpticReport(nodes);
  }

  /** The class a change sends. */
  public final Class<P> sourceClass() {
    return sourceClass;
  }

  /** The class a change writes into. */
  public final Class<E> targetClass() {
    return targetClass;
  }
}

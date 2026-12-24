package io.github.eschizoid.telescope.jpa.edits;

import io.github.eschizoid.telescope.internal.Beans;
import jakarta.persistence.OptimisticLockException;

/**
 * The refusal of an edit made against a version of an entity that the entity no longer holds: the
 * source of an edit mapper sends a value under the name of the entity's {@code @Version}, and the
 * entity the edit writes into holds another, so it changed after the client read it. Thrown by
 * {@code into}, {@code patchInto} and {@code patch}, and by the write of an element merged by
 * identifier, before anything is written. {@link #getEntity()} is the entity written into.
 *
 * <p>A subclass of the persistence API's own exception, so code that handles an optimistic-locking
 * failure handles this one, and a handler for this class handles only telescope's refusal. A
 * conflict that reaches the database past this check, a concurrent update committed between the
 * check and the flush, is the persistence provider's own exception, not this one.
 */
public class StaleEditException extends OptimisticLockException {

  private static final long serialVersionUID = 1L;

  private final transient Object heldVersion;
  private final transient Object sentVersion;

  /**
   * Made by telescope-jpa when it refuses an edit; not meant to be thrown by hand.
   *
   * @param message what the refusal says, naming the entity, its identifier and both versions
   * @param entity the entity the edit writes into
   * @param heldVersion the version the entity holds
   * @param sentVersion the version the edit sends
   */
  public StaleEditException(
    final String message,
    final Object entity,
    final Object heldVersion,
    final Object sentVersion
  ) {
    super(message, null, entity);
    this.heldVersion = heldVersion;
    this.sentVersion = sentVersion;
  }

  /**
   * The refusal of a change made against version {@code sentVersion} of {@code entity}, which holds
   * {@code heldVersion}: what a service throws when the version its client read is not the one the
   * entity holds, which both telescope starters answer with {@code 409 Conflict}.
   *
   * <pre>{@code
   * if (order.getVersion() != version) throw new StaleEditException(order, order.getVersion(), version);
   * }</pre>
   *
   * @param entity the entity the change writes into
   * @param heldVersion the version the entity holds
   * @param sentVersion the version the client read
   */
  public StaleEditException(final Object entity, final Object heldVersion, final Object sentVersion) {
    this(message(entity, heldVersion, sentVersion), entity, heldVersion, sentVersion);
  }

  private static String message(final Object entity, final Object held, final Object sent) {
    return (
      (entity == null ? "The entity" : Beans.persistentClassOf(entity).getSimpleName()) +
      " has changed since its client read it: it holds version " +
      held +
      ", and the change was made against version " +
      sent +
      ". Read it again and resend the change."
    );
  }

  /**
   * The version the entity holds.
   *
   * @return the held version
   */
  public Object getHeldVersion() {
    return heldVersion;
  }

  /**
   * The version the edit sends, the one its client read.
   *
   * @return the sent version
   */
  public Object getSentVersion() {
    return sentVersion;
  }
}

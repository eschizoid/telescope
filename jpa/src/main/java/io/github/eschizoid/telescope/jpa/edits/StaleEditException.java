package io.github.eschizoid.telescope.jpa.edits;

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

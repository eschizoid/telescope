package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.jpa.edits.StaleEditException;

/**
 * Makes the refusal of a stale edit. A class of its own, so the container policy names no type of
 * the persistence API in its own code and loads where that API is absent; this one is touched only
 * once a version has been found, which takes the API.
 */
final class StaleEdits {

  private StaleEdits() {}

  /** The refusal of an edit sending {@code sent} into {@code entity}, which holds {@code held}. */
  static RuntimeException refusal(final Object entity, final Object held, final Object sent, final String message) {
    return new StaleEditException(message, entity, held, sent);
  }
}

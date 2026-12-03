package io.github.eschizoid.telescope.jpa.fixtures;

/** A {@link Pour} as a client sends it, carrying the version it read. */
public sealed interface PourSent permits PourSent.Wine {
  /** A wine as a client sends it. */
  record Wine(Long version, String name) implements PourSent {}
}

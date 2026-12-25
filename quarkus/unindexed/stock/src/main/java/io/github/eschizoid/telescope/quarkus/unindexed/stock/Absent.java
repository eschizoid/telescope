package io.github.eschizoid.telescope.quarkus.unindexed.stock;

/** A service no application declares a bean of. */
public class Absent {

  public String note(final Idle idle) {
    return idle.note();
  }
}

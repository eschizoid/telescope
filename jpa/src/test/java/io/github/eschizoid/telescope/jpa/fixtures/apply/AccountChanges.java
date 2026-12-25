package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** A change to an account: its name and its profile. */
public record AccountChanges(String name, ProfileChanges profile) {
  /** A change to an account's profile. */
  public record ProfileChanges(String bio) {}
}

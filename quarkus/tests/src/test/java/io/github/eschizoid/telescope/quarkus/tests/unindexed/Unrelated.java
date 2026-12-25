package io.github.eschizoid.telescope.quarkus.tests.unindexed;

import jakarta.inject.Singleton;

/** A bean of an application that asks for no mapper. */
@Singleton
public class Unrelated {

  public String name() {
    return "unrelated";
  }
}

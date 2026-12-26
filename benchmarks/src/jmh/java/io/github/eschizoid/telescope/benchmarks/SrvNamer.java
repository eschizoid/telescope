package io.github.eschizoid.telescope.benchmarks;

/** The bean {@link SrvMappers#SERVED} calls, computing what {@link SrvNames} does. */
public class SrvNamer {

  public String full(final SrvPerson person) {
    return person.first() + " " + person.last();
  }
}

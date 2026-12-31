package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The rule for the properties a persistence mapping generates, an identifier with a generator and a
 * version, at every pair a chain writes: no conversion writes one into its target, an element's
 * included, whatever the source sends under its name. A word naming one writes it. The source's
 * namesake is the key a merge by identifier matches a sent element to a held one by, read from the
 * source, so the property is accounted for with no word. The runtime mapper and the processor take
 * this one decision.
 */
public final class GeneratedProperties {

  private GeneratedProperties() {}

  /**
   * The properties of {@code generated}, those of a target its persistence mapping generates, that
   * a chain's conversion of the pair never writes: each one no word writes, as {@code writtenByRow}
   * answers.
   *
   * @param generated the target's generated properties
   * @param writtenByRow whether a word of the pair writes a property
   * @return the properties no conversion writes, in the order given
   */
  public static List<String> unwritten(final List<String> generated, final Predicate<String> writtenByRow) {
    final var unwritten = new ArrayList<String>(generated.size());
    for (final var name : generated) if (!writtenByRow.test(name)) unwritten.add(name);
    return unwritten;
  }
}

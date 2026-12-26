package io.github.eschizoid.telescope.internal.pairing;

import java.util.HashSet;
import java.util.List;

/**
 * How the constants of two enums line up by name: the source constants the target has no constant
 * of the same name for, in the source's declaration order. A mapper converts each source constant
 * to the target constant of the same name, so it needs {@link #missingOnTarget} empty.
 *
 * @param missingOnTarget source constants with no same-named target constant
 */
public record EnumCorrespondence(List<String> missingOnTarget) {
  public EnumCorrespondence {
    missingOnTarget = List.copyOf(missingOnTarget);
  }

  /** The correspondence between two enums, given their constant names in declaration order. */
  public static EnumCorrespondence of(final List<String> sourceConstants, final List<String> targetConstants) {
    final var target = new HashSet<>(targetConstants);
    return new EnumCorrespondence(
      sourceConstants
        .stream()
        .filter(name -> !target.contains(name))
        .toList()
    );
  }

  /** Whether every constant of the source has a constant of its name on the target. */
  public boolean converts() {
    return missingOnTarget.isEmpty();
  }
}

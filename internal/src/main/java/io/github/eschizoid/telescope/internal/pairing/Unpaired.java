package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Which properties of a pair a strict mapper refuses for having nothing to pair them with, decided
 * once for the runtime mapper, the bridge processor and the compile-time verifier.
 *
 * <p>A mapper that converts both ways rebuilds each side from the other, so at a pair whose
 * properties it decides it refuses a target property nothing fills and a source property nothing
 * reads. A target property is filled by a row that writes it, whether through an accessor, a path
 * starting at it, or a {@code constant} or {@code compute} row, and otherwise by the source
 * property of its name, when no row reads that one. A source property is read by a row that reads
 * it, whether through an accessor, a {@code drop} or a path starting at it, and otherwise by the
 * target property of its name, when no row writes that one. Which other rows the pair has changes
 * neither.
 *
 * <p>A property whose class has no member to write it, no setter, no builder member and no
 * constructor parameter, is a getter the class derives from its other state, such as a {@code
 * getFull()} joining two names. No direction of the mapper can write it, and nothing is lost when
 * nothing pairs with it, so it is not refused. One that a member does write is refused like any
 * other.
 *
 * <p>A path whose first property is not known may start at any property of its side, so where one
 * does, no property of that side is refused.
 */
public final class Unpaired {

  private Unpaired() {}

  /**
   * The refusals of the properties {@code match} leaves unpaired that nothing else fills or reads:
   * each target property, in the order {@code match} gives them, then each source property. {@code
   * sourceNames} are the source's properties, which decide whether a target property has a
   * namesake; {@code filled} the target properties path, {@code constant} and {@code compute} rows
   * write, or null when one of them starts at a property not known; {@code read} the source
   * properties path rows read, or null when one of them starts at a property not known. {@code
   * targetUnwritable} and {@code sourceUnwritable} answer, for a property of their side, whether
   * its class has no member to write it, and are asked only of a property that would be refused.
   * The names of the classes and of what each calls a property are as the messages show them.
   */
  public static List<String> refusals(
    final Sides sides,
    final List<String> sourceNames,
    final PairingRules.MatchResult match,
    final Set<String> filled,
    final Set<String> read,
    final Predicate<String> targetUnwritable,
    final Predicate<String> sourceUnwritable
  ) {
    return refusals(sides, sourceNames, match, filled, read, targetUnwritable, sourceUnwritable, false);
  }

  /**
   * The refusals of an edit mapper, which is strict on both sides as a mapper that converts both
   * ways is: as {@link #refusals}, with {@code filled} also holding the target properties no edit
   * writes, those a {@code keep} names, those whose persistence mapping generates them and the
   * back-reference a collection write sets, and each target property refused in words that offer
   * {@code keep}.
   */
  public static List<String> editRefusals(
    final Sides sides,
    final List<String> sourceNames,
    final PairingRules.MatchResult match,
    final Set<String> filled,
    final Set<String> read,
    final Predicate<String> targetUnwritable,
    final Predicate<String> sourceUnwritable
  ) {
    return refusals(sides, sourceNames, match, filled, read, targetUnwritable, sourceUnwritable, true);
  }

  /**
   * Whether a target property nothing pairs with by name is a getter its class derives from its
   * other state, which the mapper leaves out of every write. It is where an edit mapper writes the
   * pair, its own pair or one it converts below it ({@code editWrites}), or where a mapper that
   * converts both ways decides the pair's properties ({@code strictBothWays}); where no row writes
   * the property ({@code rowWritten} false); and where {@code targetUnwritable} answers that its
   * class has no setter, builder member or constructor parameter to write it. Nothing fills such a
   * property and nothing could, so {@code forward} takes no step for it, and {@code into}, {@code
   * patchInto}, {@code patch} and the in-place write of a merged element leave it as the target
   * derives it. {@code targetUnwritable} is asked only of a property the facts before it leave in
   * question.
   */
  public static boolean derivedLeftOut(
    final boolean editWrites,
    final boolean strictBothWays,
    final boolean rowWritten,
    final BooleanSupplier targetUnwritable
  ) {
    return (editWrites || strictBothWays) && !rowWritten && targetUnwritable.getAsBoolean();
  }

  private static List<String> refusals(
    final Sides sides,
    final List<String> sourceNames,
    final PairingRules.MatchResult match,
    final Set<String> filled,
    final Set<String> read,
    final Predicate<String> targetUnwritable,
    final Predicate<String> sourceUnwritable,
    final boolean edits
  ) {
    final var refusals = new ArrayList<String>();
    final var namesakes = new HashSet<>(sourceNames);
    if (filled != null) {
      for (final var name : match.unmatchedTargets()) {
        if (filled.contains(name) || targetUnwritable.test(name)) continue;
        if (edits) refusals.add(
          PairingMessages.editUnfilled(sides.source(), sides.target(), sides.tgtSlot(), name, namesakes.contains(name))
        );
        else refusals.add(
          namesakes.contains(name)
            ? PairingMessages.sameNameSourceRead(sides.source(), sides.target(), sides.tgtSlot(), sides.srcSlot(), name)
            : PairingMessages.noSameNameSource(sides.source(), sides.target(), sides.tgtSlot(), sides.srcSlot(), name)
        );
      }
    }
    if (read != null) {
      for (final var name : match.unmatchedSources()) {
        if (read.contains(name) || sourceUnwritable.test(name)) continue;
        refusals.add(
          PairingMessages.noSameNameTarget(sides.source(), sides.target(), sides.srcSlot(), sides.tgtSlot(), name)
        );
      }
    }
    return refusals;
  }

  /**
   * The pair a refusal names: its source and target classes, and the word each uses for a property,
   * {@code field} for a record and {@code property} for a bean.
   */
  public record Sides(String source, String target, String srcSlot, String tgtSlot) {}
}

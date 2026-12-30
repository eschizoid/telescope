package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.effects.Validated;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import java.util.ArrayList;
import java.util.List;

/**
 * What {@link Mapper#check} gives: the object made, or every value that could not be taken, each
 * with where it was sent.
 *
 * <pre>{@code
 * import io.github.eschizoid.telescope.conversion.Checked.*;
 *
 * switch (CUSTOMER.check(row)) {
 *   case Accepted(var customer) -> accepted.add(customer);
 *   case Refused(var problems) -> report.add(line, problems);
 * }
 * Order order = orders.save(toOrder.check(checkout).orElseThrow());
 * }</pre>
 *
 * @param <B> what the mapper makes
 */
public sealed interface Checked<B> {
  /**
   * Every value was taken, and {@code value} is what {@code map} makes of the same source.
   *
   * @param value the object made; null only for a null source
   * @param <B> what the mapper makes
   */
  record Accepted<B>(B value) implements Checked<B> {}

  /**
   * Some values could not be taken: {@code problems} holds each, in the order {@code map} meets
   * them, so the first is the one {@code map} refuses.
   *
   * @param problems each value refused; never empty
   * @param <B> what the mapper would have made
   */
  record Refused<B>(List<Problem> problems) implements Checked<B> {
    /** Copies the problems, and refuses an empty list. */
    public Refused {
      if (!(problems instanceof CheckedProblems)) problems = List.copyOf(problems);
      if (problems.isEmpty()) throw new IllegalArgumentException("a refusal holds at least one problem");
    }

    /**
     * The values refused, as {@code check} prints them: one in a sentence, as {@code
     * lines[1].quantity is not a number}; several as how many, then a row for each, its {@code
     * FIELD} and its {@code REASON}.
     */
    @Override
    public String toString() {
      final var places = new ArrayList<String>(problems.size());
      final var reasons = new ArrayList<String>(problems.size());
      for (final var problem : problems) {
        places.add(problem.field());
        reasons.add(problem.reason());
      }
      return CheckWording.unled(places, reasons);
    }
  }

  /**
   * The object made, or a {@link RefusedValueException} holding every problem, which both telescope
   * starters answer with {@code 422} and a list of {@code errors}. A failure that came after a
   * value was refused, which a word depending on that value may have caused, is no problem and does
   * not win: it is added to the refusal as a suppressed exception.
   *
   * @return the object made
   * @throws RefusedValueException holding every problem, where any value was refused
   */
  default B orElseThrow() {
    return switch (this) {
      case Accepted<B>(var value) -> value;
      case Refused<B>(var problems) -> {
        final var refused = new RefusedValueException(problems);
        if (problems instanceof CheckedProblems checked) for (final var failure : checked.failures()) {
          refused.addSuppressed(failure);
        }
        throw refused;
      }
    };
  }

  /**
   * The same answer as a {@link Validated}: {@code Valid} holding the object, or {@code Invalid}
   * holding every problem.
   *
   * @return the object made, or every problem
   */
  default Validated<Problem, B> toValidated() {
    return switch (this) {
      case Accepted<B>(var value) -> Validated.valid(value);
      case Refused<B>(var problems) -> Validated.invalid(problems);
    };
  }
}

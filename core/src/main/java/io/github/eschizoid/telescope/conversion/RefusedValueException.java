package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The refusal of a value an edit sends, naming where the edit sent it. Throw it from a row's
 * function, a service row included, when the value it is handed cannot be accepted, such as a SKU
 * the catalog does not hold:
 *
 * <pre>{@code
 * public BigDecimal price(LineDto line) {
 *   return products.bySku(line.sku()).map(Product::getPrice)
 *     .orElseThrow(() -> new RefusedValueException("sku", "no product with SKU " + line.sku()));
 * }
 * }</pre>
 *
 * <p>As the refusal travels out of an edit mapper, each level it passes through names where it is:
 * the property of the edit's source holding the value, and the position of an element in a list or
 * the key of a value in a map. A line refused as above, the first of a request's {@code lines},
 * reaches the caller with {@link #getField()} {@code lines[0].sku}. Telescope refuses a reference
 * sent by identifier that names no entity with it too, as {@code customer: no Customer has this
 * id}. A path names each property by its Java name, as the source class names it, which is not the
 * name Jackson writes where the two differ. A set and an {@code Optional} add no position.
 *
 * <p>One refusal may hold several values, as {@code Checked.orElseThrow()} throws it for every
 * value {@code Mapper.check} refused: {@link #problems()} lists each, and a refusal of one value is
 * a list of one.
 *
 * <p>An instance is never changed: each level throws a new refusal carrying the longer path, with
 * the one it was handed as its cause, so a refusal held and thrown again starts from the path it
 * was made with.
 *
 * <p>Both telescope starters answer it with {@code 422 Unprocessable Content} and a problem detail
 * whose {@code detail} is {@link #getMessage()}, whose property {@code errors} lists each problem
 * as its {@code field} and {@code reason}, and, for a refusal of one value, whose property {@code
 * field} is {@link #getField()}, unless the application handles it itself.
 */
public class RefusedValueException extends RuntimeException {

  @Serial
  private static final long serialVersionUID = 1L;

  // An array, which serializes, where a List field's declared type does not say it does.
  private final Problem[] problems;

  /**
   * The refusal of the value a row is handed as a whole, which the levels around it name.
   *
   * @param reason why the value is refused, in terms a client can act on
   */
  public RefusedValueException(final String reason) {
    this(null, reason);
  }

  /**
   * The refusal of {@code field} of the value a row is handed, such as {@code sku} of the line a
   * {@code compute} row reads.
   *
   * @param field the property refused, relative to the value the row is handed; a path such as
   *     {@code address.city} names a nested one; null names none
   * @param reason why the value is refused, in terms a client can act on
   */
  public RefusedValueException(final String field, final String reason) {
    this(List.of(new Problem(field, Objects.requireNonNull(reason, "reason"))), null);
  }

  /**
   * The refusal of every value {@code problems} names, as {@code Checked.orElseThrow()} throws it.
   *
   * @param problems each value refused, in the order they were met; at least one
   * @throws IllegalArgumentException for an empty list
   */
  public RefusedValueException(final List<Problem> problems) {
    this(problems, null);
  }

  private RefusedValueException(final List<Problem> problems, final RefusedValueException within) {
    super(null, within);
    this.problems = List.copyOf(problems).toArray(Problem[]::new);
    if (this.problems.length == 0) throw new IllegalArgumentException("a refusal holds at least one problem");
  }

  /** A refusal of the same values, inside the property {@code property} of the source. */
  RefusedValueException under(final String property) {
    final var moved = new ArrayList<Problem>(problems.length);
    for (final var problem : problems)
      moved.add(new Problem(problem.field() == null ? property : joined(property, problem.field()), problem.reason()));
    return carried(new RefusedValueException(moved, this));
  }

  /**
   * A refusal of the same values, inside the element at {@code position} of a list, or a map's key.
   */
  RefusedValueException at(final Object position) {
    final var segment = "[" + position + "]";
    final var moved = new ArrayList<Problem>(problems.length);
    for (final var problem : problems)
      moved.add(new Problem(problem.field() == null ? segment : segment + dotted(problem.field()), problem.reason()));
    return carried(new RefusedValueException(moved, this));
  }

  /** {@code moved}, made of this refusal, keeping the failures this one keeps. */
  private RefusedValueException carried(final RefusedValueException moved) {
    for (final var failure : getSuppressed()) moved.addSuppressed(failure);
    return moved;
  }

  /** {@code inner}, a path, inside the property {@code outer}. */
  static String joined(final String outer, final String inner) {
    return outer + dotted(inner);
  }

  private static String dotted(final String inner) {
    return inner.startsWith("[") ? inner : "." + inner;
  }

  /**
   * Every value refused, each with where it was sent and why, in the order they were met: one for
   * the refusal a row throws, every one {@code Mapper.check} found for the refusal {@code
   * Checked.orElseThrow()} throws.
   *
   * @return the problems; never empty
   */
  public List<Problem> problems() {
    return List.of(problems);
  }

  /**
   * Where the refused value was sent: the properties joined by a dot, and a position written after
   * what holds it, as {@code lines[0].sku}. Null where neither a level nor the thrower named one,
   * and where the refusal holds several values, which {@link #problems()} lists.
   *
   * @return the path, or null
   */
  public String getField() {
    return problems.length == 1 ? problems[0].field() : null;
  }

  /**
   * Why the value is refused, as the thrower gave it; for a refusal of several values, how many
   * there are, as {@code 3 values were refused}.
   *
   * @return the reason
   */
  public String getReason() {
    return problems.length == 1 ? problems[0].reason() : CheckWording.refusedCount(problems.length);
  }

  /**
   * {@link #getReason()}, after {@link #getField()} and a colon where there is one: {@code
   * lines[0].sku: no product with SKU BAG-99}; for a refusal of several values, how many, and the
   * places of the first {@value #NAMED}, as {@code 3 values were refused: address.floor,
   * lines[1].id, quantity}, so a log line says where without repeating what was sent.
   */
  @Override
  public String getMessage() {
    if (problems.length > 1) {
      final var places = new ArrayList<String>();
      for (final var problem : problems)
        if (problem.field() != null && places.size() <= NAMED) places.add(problem.field());
      if (places.isEmpty()) return getReason();
      final var more = places.size() > NAMED;
      return (getReason() + ": " + String.join(", ", more ? places.subList(0, NAMED) : places) + (more ? ", …" : ""));
    }
    final var field = getField();
    return field == null ? getReason() : field + ": " + getReason();
  }

  /** How many places the message of a refusal of several values names. */
  private static final int NAMED = 10;
}

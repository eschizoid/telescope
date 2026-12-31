package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The refusal of a value, naming where the source holds it: what a mapper maps from, or what a
 * change sends an updater. Throw it from the function of a {@code from} or {@code fromService} word
 * when the value it is handed cannot be accepted, such as a SKU the catalog does not hold:
 *
 * <pre>{@code
 * public BigDecimal price(LineDto line) {
 *   return products.bySku(line.sku()).map(Product::getPrice)
 *     .orElseThrow(() -> new RefusedValueException("sku", "no product with SKU " + line.sku()));
 * }
 * }</pre>
 *
 * <p>As the refusal travels out of a mapper or an updater, each level it passes through names where
 * it is: the property of the source holding the value, and the position of an element in a list or
 * the key of a value in a map. A line refused as above, the first of a request's {@code lines},
 * reaches the caller with {@link #getField()} {@code lines[0].sku}. Telescope refuses a reference
 * sent by identifier that names no entity with it too, as {@code customer is not the id of any
 * Customer}. A path names each property by its Java name, as the source class names it, which is
 * not the name Jackson writes where the two differ. A set and an {@code Optional} add no position.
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
 * whose {@code detail} is {@link #getDetail()}, whose property {@code errors} lists each problem as
 * its {@code field} and {@code reason}, and, for a refusal of one value, whose property {@code
 * field} is {@link #getField()}, unless the application handles it itself.
 */
public class RefusedValueException extends RuntimeException {

  @Serial
  private static final long serialVersionUID = 1L;

  // An array, which serializes, where a List field's declared type does not say it does.
  private final Problem[] problems;

  /**
   * What could not be done, as {@code OrderMappers.ORDER could not make an Order}, where the mapper
   * or updater the refusal travelled out of named it; null otherwise.
   */
  private final String lead;

  /**
   * The refusal of the value a word's function is handed as a whole, which the levels around it
   * name.
   *
   * @param reason why the value is refused, in terms a client can act on
   */
  public RefusedValueException(final String reason) {
    this(null, reason);
  }

  /**
   * The refusal of {@code field} of the value a word's function is handed, such as {@code sku} of
   * the line a {@code fromService} word hands {@code Catalog.price}.
   *
   * @param field the property refused, relative to the value the function is handed; a path such as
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
    this(problems, within, null);
  }

  private RefusedValueException(final List<Problem> problems, final RefusedValueException within, final String lead) {
    super(null, within);
    this.problems = List.copyOf(problems).toArray(Problem[]::new);
    this.lead = lead;
    if (this.problems.length == 0) throw new IllegalArgumentException("a refusal holds at least one problem");
  }

  /**
   * A refusal of the same values, led by {@code lead}, what the mapper or updater it travelled out
   * of could not do, in place of any lead an inner one gave it.
   */
  RefusedValueException led(final String lead) {
    return carried(new RefusedValueException(List.of(problems), this, lead));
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
   * the refusal a word's function throws, every one {@code Mapper.check} found for the refusal
   * {@code Checked.orElseThrow()} throws.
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
   * there are, as {@code 3 values are wrong}.
   *
   * @return the reason
   */
  public String getReason() {
    return problems.length == 1 ? problems[0].reason() : CheckWording.wrongCount(problems.length);
  }

  /**
   * The refusal in a sentence that names no mapper, as a 422's {@code detail} says it: {@code
   * lines[1].quantity is not a number} after a reason of telescope's own, {@code lines[1].sku was
   * refused, no product with SKU BAG-99} after one the thrower wrote; for a refusal of several
   * values, how many and the places of the first {@value #NAMED}, as {@code 3 values are wrong:
   * lines[1].quantity, lines[3].quantity, deliverOn}, so a log line says where without repeating
   * what was sent.
   *
   * @return the sentence
   */
  public String getDetail() {
    return CheckWording.detail(fields(), reasons(), NAMED);
  }

  /**
   * {@link #getDetail()}; where the refusal travelled out of a mapper or an updater, led by what it
   * could not do, as {@code OrderMappers.ORDER could not make an Order: lines[1].sku was refused,
   * no product with SKU BAG-99}, and for several values how many, then a row for each, its place
   * and its reason.
   */
  @Override
  public String getMessage() {
    return lead == null ? getDetail() : CheckWording.led(lead, fields(), reasons());
  }

  /** Where each value was sent, in order; null for one whose place no one named. */
  private List<String> fields() {
    final var fields = new ArrayList<String>(problems.length);
    for (final var problem : problems) fields.add(problem.field());
    return fields;
  }

  /** Why each value was refused, in order. */
  private List<String> reasons() {
    final var reasons = new ArrayList<String>(problems.length);
    for (final var problem : problems) reasons.add(problem.reason());
    return reasons;
  }

  /** How many places the message of a refusal of several values names. */
  private static final int NAMED = 10;
}

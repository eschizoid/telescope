package io.github.eschizoid.telescope.conversion;

import java.io.Serial;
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
 * sent by identifier that names no entity with it too, as {@code customer: no Customer with id 7}.
 * A path names each property by its Java name, as the source class names it, which is not the name
 * Jackson writes where the two differ. A set and an {@code Optional} add no position.
 *
 * <p>An instance is never changed: each level throws a new refusal carrying the longer path, with
 * the one it was handed as its cause, so a refusal held and thrown again starts from the path it
 * was made with.
 *
 * <p>Both telescope starters answer it with {@code 422 Unprocessable Content} and a problem detail
 * whose {@code detail} is {@link #getMessage()} and whose property {@code field} is {@link
 * #getField()}, unless the application handles it itself.
 */
public class RefusedValueException extends RuntimeException {

  @Serial
  private static final long serialVersionUID = 1L;

  private final String field;
  private final String reason;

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
    this(field, reason, null);
  }

  private RefusedValueException(final String field, final String reason, final RefusedValueException within) {
    super(null, within);
    this.field = field;
    this.reason = Objects.requireNonNull(reason, "reason");
  }

  /** A refusal of the same value, inside the property {@code property} of the source. */
  RefusedValueException under(final String property) {
    return new RefusedValueException(field == null ? property : joined(property, field), reason, this);
  }

  /**
   * A refusal of the same value, inside the element at {@code position} of a list, or a map's key.
   */
  RefusedValueException at(final Object position) {
    final var segment = "[" + position + "]";
    return new RefusedValueException(field == null ? segment : segment + dotted(field), reason, this);
  }

  private static String joined(final String outer, final String inner) {
    return outer + dotted(inner);
  }

  private static String dotted(final String inner) {
    return inner.startsWith("[") ? inner : "." + inner;
  }

  /**
   * Where the refused value was sent: the properties joined by a dot, and a position written after
   * what holds it, as {@code lines[0].sku}. Null where neither a level nor the thrower named one.
   *
   * @return the path, or null
   */
  public String getField() {
    return field;
  }

  /**
   * Why the value is refused, as the thrower gave it.
   *
   * @return the reason
   */
  public String getReason() {
    return reason;
  }

  /**
   * {@link #getReason()}, after {@link #getField()} and a colon where there is one: {@code
   * lines[0].sku: no product with SKU BAG-99}.
   */
  @Override
  public String getMessage() {
    return field == null ? reason : field + ": " + reason;
  }
}

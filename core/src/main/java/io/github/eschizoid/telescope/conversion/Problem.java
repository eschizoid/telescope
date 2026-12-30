package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import java.io.Serializable;
import java.util.Objects;

/**
 * One value {@code Mapper.check} refused: where it was sent, and why, in words a person can read.
 *
 * <p>{@code field} is the path of the source property holding the value, the properties joined by a
 * dot and the position of an element written after what holds it, as {@code items[1].sku}, the way
 * {@link RefusedValueException#getField()} writes it. It is null where the value refused is the
 * whole object a {@code fromService} bean was handed and the bean named no property.
 *
 * <p>{@code reason} says what the value is not, worded by the type the property wanted: {@code not
 * a date}, {@code not a number}, {@code not one of DE, ES, US}; or the reason a {@link
 * RefusedValueException} was thrown with. Telescope writes the value that was sent into neither, so
 * a problem is safe to log and to send back, whatever was typed into the field.
 *
 * @param field where the value was sent, or null where the bean that refused it named no property
 * @param reason why it was refused
 */
public record Problem(String field, String reason) implements Serializable {
  /** Refuses a null reason. */
  public Problem {
    Objects.requireNonNull(reason, "reason");
  }

  /**
   * The problem in a sentence: {@code items[1].quantity is not a number} after a reason of
   * telescope's own, {@code items[1].sku was refused, no product with SKU BAG-99} after one an
   * application wrote.
   */
  @Override
  public String toString() {
    return CheckWording.said(field, reason);
  }
}

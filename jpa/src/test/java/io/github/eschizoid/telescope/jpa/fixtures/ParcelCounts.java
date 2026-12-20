package io.github.eschizoid.telescope.jpa.fixtures;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The count of a parcel, refusing a quantity that holds nothing, and, while {@link #STOCK} holds
 * how many parcels are left, one past the last.
 */
public final class ParcelCounts {

  /** How many parcels are left to count, each taking one; unlimited while negative. */
  public static final AtomicInteger STOCK = new AtomicInteger(-1);

  private ParcelCounts() {}

  public static int of(final ParcelForm parcel) {
    if (parcel.quantity() < 1) throw new RefusedValueException("quantity", "a parcel holds at least one");
    if (STOCK.get() >= 0 && STOCK.getAndDecrement() <= 0) throw new RefusedValueException("quantity", "out of stock");
    return parcel.quantity();
  }
}

package io.github.eschizoid.telescope.consumer;

/** Finds the order the README's PATCH endpoint changes. */
public interface OrderRepository {
  Order findByNumber(String number);
}

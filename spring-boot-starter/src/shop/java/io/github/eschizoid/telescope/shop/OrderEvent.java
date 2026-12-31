package io.github.eschizoid.telescope.shop;

import java.time.Instant;

/** What happens to an order, each kind sent to a queue as one message. */
sealed interface OrderEvent permits OrderPlaced, OrderShipped, PaymentFailed {
  String orderId();

  Instant at();

  Actor actor();
}

package io.github.eschizoid.telescope.benchmarks;

import java.math.BigDecimal;

/**
 * The event {@link ByKindBenchmark} maps as events are usually written: each kind declared inside
 * its sealed interface, and so each payload.
 */
public sealed interface NestedKindEvent {
  String orderId();

  long at();

  record Placed(String orderId, long at, String currency, BigDecimal total) implements NestedKindEvent {}

  record Shipped(String orderId, long at, String carrier, String tracking) implements NestedKindEvent {}

  record Failed(String orderId, long at, String reason, int attempt) implements NestedKindEvent {}

  /** The payload of a {@link Message}, one case for each kind of event. */
  sealed interface Payload {
    record PlacedPayload(String currency, BigDecimal total) implements Payload {}

    record ShippedPayload(String carrier, String tracking) implements Payload {}

    record FailedPayload(String reason, int attempt) implements Payload {}
  }

  record Message(String key, long timestamp, Payload payload) {}
}

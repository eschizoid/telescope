package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chains {@link ByKindBenchmark} measures: {@code BY_KIND} hands each event to the mapper of
 * its kind with {@code from(PLACED, SHIPPED, FAILED)}, and {@code BY_LAMBDA} does the same with a
 * lambda whose {@code switch} calls each mapper.
 */
public interface KindMappers {
  // @formatter:off
  Mapper<KindPlaced, KindPlacedPayload> PLACED = map(KindPlaced.class).to(KindPlacedPayload.class);
  Mapper<KindShipped, KindShippedPayload> SHIPPED =
      map(KindShipped.class).to(KindShippedPayload.class);
  Mapper<KindFailed, KindFailedPayload> FAILED = map(KindFailed.class).to(KindFailedPayload.class);

  Mapper<KindEvent, KindMessage> BY_KIND =
      map(KindEvent.class)
          .to(KindMessage.class)
          .set(KindMessage::key)
          .from(KindEvent::orderId)
          .set(KindMessage::timestamp)
          .from(KindEvent::at)
          .set(KindMessage::payload)
          .from(PLACED, SHIPPED, FAILED);

  Mapper<KindEvent, KindMessage> BY_LAMBDA =
      map(KindEvent.class)
          .to(KindMessage.class)
          .set(KindMessage::key)
          .from(KindEvent::orderId)
          .set(KindMessage::timestamp)
          .from(KindEvent::at)
          .set(KindMessage::payload)
          .from(
              e ->
                  switch (e) {
                    case KindPlaced placed -> PLACED.map(placed);
                    case KindShipped shipped -> SHIPPED.map(shipped);
                    case KindFailed failed -> FAILED.map(failed);
                  });
  // @formatter:on
}

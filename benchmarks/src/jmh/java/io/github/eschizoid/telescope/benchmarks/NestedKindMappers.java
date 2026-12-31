package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.benchmarks.NestedKindEvent.Failed;
import io.github.eschizoid.telescope.benchmarks.NestedKindEvent.Message;
import io.github.eschizoid.telescope.benchmarks.NestedKindEvent.Payload.FailedPayload;
import io.github.eschizoid.telescope.benchmarks.NestedKindEvent.Payload.PlacedPayload;
import io.github.eschizoid.telescope.benchmarks.NestedKindEvent.Payload.ShippedPayload;
import io.github.eschizoid.telescope.benchmarks.NestedKindEvent.Placed;
import io.github.eschizoid.telescope.benchmarks.NestedKindEvent.Shipped;
import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The chain {@link ByKindBenchmark} measures over {@link NestedKindEvent}, whose kinds are declared
 * inside their sealed interface: {@code from(PLACED, SHIPPED, FAILED)}, generated as for kinds
 * declared each in a file of its own.
 */
public interface NestedKindMappers {
  Mapper<Placed, PlacedPayload> PLACED = map(Placed.class).to(PlacedPayload.class);
  Mapper<Shipped, ShippedPayload> SHIPPED = map(Shipped.class).to(ShippedPayload.class);
  Mapper<Failed, FailedPayload> FAILED = map(Failed.class).to(FailedPayload.class);

  Mapper<NestedKindEvent, Message> BY_KIND = map(NestedKindEvent.class)
    .to(Message.class)
    .set(Message::key)
    .from(NestedKindEvent::orderId)
    .set(Message::timestamp)
    .from(NestedKindEvent::at)
    .set(Message::payload)
    .from(PLACED, SHIPPED, FAILED);
}

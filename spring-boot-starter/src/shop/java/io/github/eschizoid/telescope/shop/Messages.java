package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.map;
import static io.github.eschizoid.telescope.Telescope.mapStrict;
import static java.util.Comparator.comparing;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** The guide's mappers of the events of an order, each kind into its own payload. */
interface Messages {
  Mapper<OrderPlaced, PlacedPayload> PLACED = map(OrderPlaced.class)
    .to(PlacedPayload.class)
    .set(PlacedPayload::total)
    .from(OrderPlaced::lines, Messages::total);
  Mapper<OrderShipped, ShippedPayload> SHIPPED = map(OrderShipped.class)
    .to(ShippedPayload.class)
    .set(ShippedPayload::physical)
    .from(OrderShipped::lines, Messages::physical);
  Mapper<PaymentFailed, FailedPayload> FAILED = map(PaymentFailed.class)
    .to(FailedPayload.class)
    .set(FailedPayload::retry)
    .from(e -> e.attempt() < 3);

  Mapper<OrderEvent, Message> MESSAGE = mapStrict(OrderEvent.class)
    .to(Message.class)
    .set(Message::key)
    .from(OrderEvent::orderId)
    .set(Message::timestamp)
    .from(OrderEvent::at, Instant::toEpochMilli)
    .set(Message::actorId)
    .from(OrderEvent::actor, Actor::id)
    .orElse("system")
    .set(Message::payload)
    .from(PLACED, SHIPPED, FAILED);

  static BigDecimal total(final List<EventLine> lines) {
    return lines
      .stream()
      .map(l -> l.price().multiply(BigDecimal.valueOf(l.quantity())))
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  static List<LineMessage> physical(final List<EventLine> lines) {
    return lines
      .stream()
      .filter(l -> !l.digital())
      .sorted(comparing(EventLine::sku))
      .map(l -> new LineMessage(l.sku(), l.quantity()))
      .toList();
  }
}

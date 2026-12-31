package io.github.eschizoid.telescope.shop;

import java.time.Instant;
import java.util.List;

record OrderShipped(
  String orderId,
  Instant at,
  Actor actor,
  String carrier,
  List<EventLine> lines
) implements OrderEvent {}

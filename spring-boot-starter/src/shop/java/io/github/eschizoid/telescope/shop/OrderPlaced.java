package io.github.eschizoid.telescope.shop;

import java.time.Instant;
import java.util.List;

record OrderPlaced(
  String orderId,
  Instant at,
  Actor actor,
  List<EventLine> lines,
  String currency
) implements OrderEvent {}

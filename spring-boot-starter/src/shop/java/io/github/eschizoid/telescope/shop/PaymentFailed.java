package io.github.eschizoid.telescope.shop;

import java.time.Instant;

record PaymentFailed(String orderId, Instant at, Actor actor, String reason, int attempt) implements OrderEvent {}

package io.github.eschizoid.telescope.shop;

record FailedPayload(String reason, int attempt, boolean retry) implements Payload {}

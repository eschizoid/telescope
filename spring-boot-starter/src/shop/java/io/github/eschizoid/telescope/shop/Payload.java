package io.github.eschizoid.telescope.shop;

sealed interface Payload permits PlacedPayload, ShippedPayload, FailedPayload {}

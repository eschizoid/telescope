package io.github.eschizoid.telescope.quarkus.tests.transactions;

/** A PATCH of an order's delivery, against the version its client read. */
public record DeliveryChange(Long version, String delivery) {}

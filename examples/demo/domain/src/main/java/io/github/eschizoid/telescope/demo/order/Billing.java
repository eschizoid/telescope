package io.github.eschizoid.telescope.demo.order;

/** What an invoice is made from: the order, the seller and the order's totals. */
public record Billing(Order order, Seller seller, Totals totals) {}

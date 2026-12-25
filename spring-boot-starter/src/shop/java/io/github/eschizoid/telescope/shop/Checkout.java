package io.github.eschizoid.telescope.shop;

import java.util.List;

/** What a customer sends to place an order: never a price or a margin. */
record Checkout(String number, Customer customer, Address shipTo, List<CartItem> items, Payment payment) {}

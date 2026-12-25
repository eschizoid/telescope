package io.github.eschizoid.telescope.shop.checking;

import java.util.List;

/** A checkout as a client sends it: the day to deliver on as text, and the lines. */
public record Checkout(String deliverOn, List<CartItem> items) {}

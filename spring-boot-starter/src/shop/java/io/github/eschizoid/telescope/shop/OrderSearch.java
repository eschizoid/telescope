package io.github.eschizoid.telescope.shop;

/** A search of the stored orders, and the page it found. */
record OrderSearch(String query, Page<Order> results) {}

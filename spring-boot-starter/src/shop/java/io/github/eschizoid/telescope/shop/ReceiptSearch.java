package io.github.eschizoid.telescope.shop;

/** What the customer sees of a search: a page of receipts. */
record ReceiptSearch(String query, Page<Receipt> results) {}

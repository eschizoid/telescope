package io.github.eschizoid.telescope.benchmarks;

import java.util.List;

/** What a customer sees of an order. */
public record CpReceipt(String number, String customerName, List<CpLineView> lines) {}

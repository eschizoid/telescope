package io.github.eschizoid.telescope.shop.explaining;

import java.util.List;

/** An order, with a note for the shop alone. */
public record Order(String number, Customer customer, String placedOn, List<Line> lines, String internalNote) {}

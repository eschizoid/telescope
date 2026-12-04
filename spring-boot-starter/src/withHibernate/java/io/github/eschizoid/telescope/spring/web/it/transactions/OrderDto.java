package io.github.eschizoid.telescope.spring.web.it.transactions;

import java.util.List;

/** What a client sees of an order: its lazy customer's name and its lazy lines, both read. */
public record OrderDto(String number, Long version, String customerName, String delivery, List<LineDto> lines) {}

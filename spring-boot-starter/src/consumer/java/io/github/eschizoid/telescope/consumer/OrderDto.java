package io.github.eschizoid.telescope.consumer;

import java.util.List;

/**
 * What a client sees of an order: the response type the README's PATCH endpoint names, carrying the
 * version a PATCH sends back.
 */
public record OrderDto(String number, Long version, String customerName, String delivery, List<LineDto> lines) {}

package io.github.eschizoid.telescope.consumer;

import java.util.List;

/** What a client sees of an order: the response type the README's PATCH endpoint names. */
public record OrderDto(String number, String customer, String delivery, List<LineDto> lines) {}

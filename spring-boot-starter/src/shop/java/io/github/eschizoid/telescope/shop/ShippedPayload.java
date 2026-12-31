package io.github.eschizoid.telescope.shop;

import java.util.List;

record ShippedPayload(String carrier, List<LineMessage> physical) implements Payload {}

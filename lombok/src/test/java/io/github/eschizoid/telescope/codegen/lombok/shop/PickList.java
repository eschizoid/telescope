package io.github.eschizoid.telescope.codegen.lombok.shop;

import java.util.List;

/** What the warehouse picks. */
record PickList(String number, String delivery, List<PickLine> items) {}

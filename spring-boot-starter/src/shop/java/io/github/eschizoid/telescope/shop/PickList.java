package io.github.eschizoid.telescope.shop;

import java.util.List;

/** What the warehouse gets of an order. */
record PickList(String number, List<Picked> items) {}

package io.github.eschizoid.telescope.codegen.lombok.shop;

/** An order as its customer sees it. */
record OrderView(String number, StatusView status) {}

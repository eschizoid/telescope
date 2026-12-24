package io.github.eschizoid.telescope.codegen.lombok.shop;

/** Where an order stands, as its customer sees it: an archived or deleted order is closed. */
enum StatusView {
  NEW,
  PAID,
  CLOSED,
}

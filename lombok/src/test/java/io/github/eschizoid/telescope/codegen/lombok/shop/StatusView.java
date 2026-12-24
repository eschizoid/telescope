package io.github.eschizoid.telescope.codegen.lombok.shop;

/**
 * Where an order stands, as its customer sees it: an archived or deleted order is closed, and one
 * with no status is unknown.
 */
enum StatusView {
  NEW,
  PAID,
  CLOSED,
  UNKNOWN,
}

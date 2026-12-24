package io.github.eschizoid.telescope.codegen.lombok.shop;

import lombok.Value;

/** A line of a cart, before the catalog prices it. */
@Value
class CartItem {

  String sku;
  String name;
  int quantity;
}

package io.github.eschizoid.telescope.demo.api;

/** An item a client orders, which the catalog prices by its SKU. */
public interface OrderedItem {
  String sku();
}

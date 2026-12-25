package io.github.eschizoid.telescope.demo.api;

import java.util.List;

/**
 * Converts version 2 items to the lines the service works with. Written by hand because both fields
 * of an item are renamed, and so is the list holding them.
 */
public final class ItemsV2 {

  private ItemsV2() {}

  public static List<NewLine> lines(final List<NewLineV2> items) {
    return items.stream().map(ItemsV2::forward).toList();
  }

  public static NewLine forward(final NewLineV2 item) {
    return new NewLine(item.product(), item.qty());
  }

  public static NewLineV2 backward(final NewLine line) {
    return new NewLineV2(line.sku(), line.quantity());
  }
}

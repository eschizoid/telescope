package io.github.eschizoid.telescope.benchmarks;

import java.util.ArrayList;
import java.util.List;

/** What {@link UpdateBenchmark} sends: the five properties of {@link UpNarrow}. */
record UpNarrowSent(String a, String b, String c, String d, String e) {}

/** What {@link UpdateBenchmark} sends: the twenty properties of {@link UpWide}. */
record UpWideSent(
  String f0,
  String f1,
  String f2,
  String f3,
  String f4,
  String f5,
  String f6,
  String f7,
  String f8,
  String f9,
  String f10,
  String f11,
  String f12,
  String f13,
  String f14,
  String f15,
  String f16,
  String f17,
  String f18,
  String f19
) {}

/** A line {@link UpdateCollectionBenchmark} sends, naming the held line by its {@code id}. */
record UpLineEdit(Long id, String sku, Integer quantity) {}

/** The lines {@link UpdateCollectionBenchmark} sends for an order. */
record UpLinesEdit(List<UpLineEdit> lines) {}

/** The tags {@link UpdateCollectionBenchmark} sends for an order, a list of values with no key. */
record UpTagsEdit(List<String> tags) {}

/** A line an {@link UpOrder} holds, found by its {@code id}. */
final class UpLine {

  private Long id;
  private String sku;
  private int quantity;

  public UpLine() {}

  public UpLine(final Long id, final String sku, final int quantity) {
    this.id = id;
    this.sku = sku;
    this.quantity = quantity;
  }

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getSku() {
    return sku;
  }

  public void setSku(final String sku) {
    this.sku = sku;
  }

  public int getQuantity() {
    return quantity;
  }

  public void setQuantity(final int quantity) {
    this.quantity = quantity;
  }
}

/** The order {@link UpdateCollectionBenchmark} holds and changes in place. */
final class UpOrder {

  private List<UpLine> lines = new ArrayList<>();
  private List<String> tags = new ArrayList<>();

  public List<UpLine> getLines() {
    return lines;
  }

  public void setLines(final List<UpLine> lines) {
    this.lines = lines;
  }

  public List<String> getTags() {
    return tags;
  }

  public void setTags(final List<String> tags) {
    this.tags = tags;
  }
}

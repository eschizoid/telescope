package io.github.eschizoid.telescope.shop;

/** What the shop does with a note the warehouse writes on a shipment. */
final class Notes {

  private Notes() {}

  static String unlessBlank(final String note) {
    return note.isBlank() ? null : note;
  }
}

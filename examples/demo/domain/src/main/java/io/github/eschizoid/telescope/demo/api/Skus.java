package io.github.eschizoid.telescope.demo.api;

import java.util.Locale;

/** How the service writes a SKU: no surrounding spaces, in upper case. */
public final class Skus {

  private Skus() {}

  /** A SKU as a partner typed it, written the way the service writes it. */
  public static String clean(final String sku) {
    return sku.strip().toUpperCase(Locale.ROOT);
  }
}

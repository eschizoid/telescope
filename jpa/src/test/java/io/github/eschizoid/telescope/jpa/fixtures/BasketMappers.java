package io.github.eschizoid.telescope.jpa.fixtures;

/**
 * The mappers that write a basket in place: one through a generated bridge, one built at run time
 * over the same shape. Each converts the lines and tags element by element through a nested pair,
 * and fills a basket through {@link Basket#addLine} and {@link Basket#addTag}, which no row names.
 */
public final class BasketMappers {

  private BasketMappers() {}

}

package io.github.eschizoid.telescope.jpa.fixtures;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * The mappers that write a basket in place: two through generated bridges, two built at run time
 * over the same shape. Each pair converts the lines and tags element by element through a nested
 * pair, and fills a basket through {@link Basket#addLine} and {@link Basket#addTag}, which no row
 * names.
 */
public final class BasketMappers {

  private BasketMappers() {}

  /** {@code FORM.into(basket, form)}, compiled by {@code telescope-codegen}. */
  @Bridge
  public static final Mapper<BasketForm, Basket> FORM = Telescope.mapperForward(BasketForm.class, Basket.class);

  /** {@code PATCH.patchInto(basket, form)}, compiled by {@code telescope-codegen}. */
  @Bridge
  public static final EditMapper<BasketPatch, Basket> PATCH = Telescope.edits(BasketPatch.class, Basket.class);

  /** {@code EDIT.into(basket, edit)}, built at run time. */
  public static final Mapper<BasketEdit, Basket> EDIT = Telescope.mapperForward(BasketEdit.class, Basket.class);

  /** {@code EDIT_PATCH.patchInto(basket, edit)}, built at run time. */
  public static final EditMapper<BasketEdit, Basket> EDIT_PATCH = Telescope.edits(BasketEdit.class, Basket.class);
}

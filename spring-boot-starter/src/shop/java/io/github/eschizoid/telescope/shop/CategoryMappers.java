package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** The guide's mapper of a type that holds itself. */
interface CategoryMappers {
  Mapper<Category, CategoryView> MENU = map(Category.class).to(CategoryView.class);
}

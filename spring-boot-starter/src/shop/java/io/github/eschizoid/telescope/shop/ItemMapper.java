package io.github.eschizoid.telescope.shop;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

/** The migration guide's MapStruct mapper of an item, which OrderMappers.ITEM replaces. */
@Mapper(componentModel = "spring")
abstract class ItemMapper {

  @Autowired
  Catalog catalog;

  @Mapping(target = "price", expression = "java(catalog.price(item))")
  abstract Item toItem(CartItem item);
}

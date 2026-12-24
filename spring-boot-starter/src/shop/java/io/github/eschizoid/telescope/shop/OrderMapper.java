package io.github.eschizoid.telescope.shop;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.springframework.beans.factory.annotation.Autowired;

/** The migration guide's MapStruct mapper of an order, which OrderMappers.ORDER replaces. */
@Mapper(componentModel = "spring", uses = ItemMapper.class)
abstract class OrderMapper {

  @Autowired
  Pricing pricing;

  @Mapping(target = "margin", expression = "java(pricing.margin(checkout))")
  abstract Order toOrder(Checkout checkout);
}

package io.github.eschizoid.telescope.shop;

import org.mapstruct.Condition;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

/**
 * The migration guide's MapStruct mapper of a shipping email, which ShippingMappers.EMAIL replaces.
 */
@Mapper(componentModel = "spring", uses = ReceiptMapper.class)
interface ShippingEmailMapper {
  @Mapping(target = "number", source = "order.number")
  @Mapping(target = "receipt", source = "order")
  @Mapping(target = "shippedOn", dateFormat = "dd/MM/yyyy")
  @Mapping(target = "postage", numberFormat = "£#,##0.00")
  @Mapping(target = "tracking", defaultValue = "not tracked")
  @Mapping(target = "note", conditionQualifiedByName = "written", defaultValue = "-")
  @Mapping(target = "sender", constant = "orders@shop.example")
  ShippingEmail toEmail(Shipment shipment);

  @Condition
  @Named("written")
  default boolean written(final String note) {
    return note != null && !note.isBlank();
  }
}

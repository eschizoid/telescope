package io.github.eschizoid.telescope.shop;

import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.SubclassExhaustiveStrategy;
import org.mapstruct.SubclassMapping;

/** The migration guide's MapStruct mapper of a receipt, which OrderMappers.RECEIPT replaces. */
@Mapper(componentModel = "spring")
interface ReceiptMapper {
  @Mapping(target = "customerName", source = "customer.name", defaultValue = "walk-in")
  @Mapping(target = "total", expression = "java(order.total())")
  Receipt toReceipt(Order order);

  @SubclassMapping(source = Card.class, target = CardView.class)
  @SubclassMapping(source = PayPal.class, target = PayPalView.class)
  @BeanMapping(subclassExhaustiveStrategy = SubclassExhaustiveStrategy.RUNTIME_EXCEPTION)
  PaymentView toView(Payment payment);
}

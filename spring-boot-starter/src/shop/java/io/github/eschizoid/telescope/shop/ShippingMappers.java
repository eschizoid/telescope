package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.time.format.DateTimeFormatter;

/** The guide's mappers for a shipment, chains with no annotation, as the README's are. */
interface ShippingMappers {
  DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  Mapper<Shipment, ShippingEmail> EMAIL = map(Shipment.class)
    .to(ShippingEmail.class)
    .set(ShippingEmail::number)
    .from(Shipment::order, Order::getNumber)
    .set(ShippingEmail::receipt)
    .from(Shipment::order, OrderMappers.RECEIPT)
    .set(ShippingEmail::shippedOn)
    .from(Shipment::shippedOn, DAY::format)
    .set(ShippingEmail::postage)
    .from(Shipment::postage, Money::show)
    .set(ShippingEmail::tracking)
    .from(Shipment::tracking)
    .orElse("not tracked")
    .set(ShippingEmail::note)
    .from(Shipment::note, Notes::unlessBlank)
    .orElse("-")
    .set(ShippingEmail::sender)
    .to("orders@shop.example");
}

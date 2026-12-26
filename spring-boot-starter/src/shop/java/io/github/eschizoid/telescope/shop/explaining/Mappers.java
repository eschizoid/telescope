package io.github.eschizoid.telescope.shop.explaining;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.time.LocalDate;

/** The mappers the guide of explain() asks what they do. */
public interface Mappers {
  Mapper<Line, LineView> LINE = map(Line.class).to(LineView.class);
  Mapper<Order, Receipt> RECEIPT = map(Order.class)
    .to(Receipt.class)
    .set(Receipt::customerName)
    .from(Order::customer, Customer::name)
    .orElse("walk-in")
    .set(Receipt::day)
    .from(Order::placedOn, LocalDate::parse)
    .set(Receipt::shop)
    .to("Pens & Co")
    .set(Receipt::label)
    .from(o -> o.number() + "/" + o.lines().size())
    .each(Receipt::lines, LINE);
}

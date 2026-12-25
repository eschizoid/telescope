package io.github.eschizoid.telescope.quarkus.tests.fixtures;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.Locale;

/** The mapper for {@code Order -> Summary}, which upper-cases the customer. */
public final class SummaryMappers {

  public static final Mapper<Order, Summary> SUMMARY = map(Order.class)
    .to(Summary.class)
    .set(Summary::customer)
    .from(Order::customer, SummaryMappers::shout);

  private SummaryMappers() {}

  /** The customer as the summary shows it. */
  public static String shout(final String customer) {
    return customer.toUpperCase(Locale.ROOT);
  }
}

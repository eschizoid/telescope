package io.github.eschizoid.telescope.quarkus.tests.fixtures;

import static io.github.eschizoid.telescope.Telescope.mapperForward;
import static io.github.eschizoid.telescope.mapping.Mapping.toOneWay;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.util.Locale;

/** The {@code @Bridge} field for {@code Order -> Summary}, which upper-cases the customer. */
public final class SummaryMappers {

  @Bridge
  public static final ForwardMapper<Order, Summary> SUMMARY = mapperForward(
    Order.class,
    Summary.class,
    toOneWay(Order::customer, Summary::customer, SummaryMappers::shout)
  );

  private SummaryMappers() {}

  /** The customer as the summary shows it. */
  public static String shout(final String customer) {
    return customer.toUpperCase(Locale.ROOT);
  }
}

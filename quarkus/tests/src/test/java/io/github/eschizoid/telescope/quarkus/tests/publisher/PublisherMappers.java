package io.github.eschizoid.telescope.quarkus.tests.publisher;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/** Two mappers to messages, two ordinary ones from the same source, and a second to a message. */
public final class PublisherMappers {

  public static final Mapper<OrderPlaced, OrderPlacedMessage> PLACED = map(OrderPlaced.class).to(
    OrderPlacedMessage.class
  );

  public static final Mapper<OrderShipped, OrderShippedMessage> SHIPPED = map(OrderShipped.class).to(
    OrderShippedMessage.class
  );

  public static final Mapper<OrderPlaced, PlacedReceipt> RECEIPT = map(OrderPlaced.class).to(PlacedReceipt.class);

  public static final Mapper<OrderPlaced, PickList> PICK = map(OrderPlaced.class).to(PickList.class);

  public static final Mapper<OrderPlaced, OrderShippedMessage> PLACED_AS_SHIPPED = map(OrderPlaced.class)
    .to(OrderShippedMessage.class)
    .set(OrderShippedMessage::carrier)
    .to(null);

  private static final String PROVIDER =
    "io.github.eschizoid.telescope.quarkus.tests.publisher.PublisherMappers_%sProvider";

  /** The providers of the two message mappers and the two ordinary ones. */
  public static final String[] PROVIDERS = {
    String.format(PROVIDER, "PLACED"),
    String.format(PROVIDER, "SHIPPED"),
    String.format(PROVIDER, "RECEIPT"),
    String.format(PROVIDER, "PICK"),
  };

  /** The provider of the second mapper from {@code OrderPlaced} to a message. */
  public static final String SECOND_MESSAGE = String.format(PROVIDER, "PLACED_AS_SHIPPED");

  private PublisherMappers() {}
}

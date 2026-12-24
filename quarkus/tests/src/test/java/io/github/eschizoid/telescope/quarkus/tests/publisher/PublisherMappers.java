package io.github.eschizoid.telescope.quarkus.tests.publisher;

import static io.github.eschizoid.telescope.Telescope.mapperForward;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.Mapper;

/** Two mappers to messages, two ordinary ones from the same source, and a second to a message. */
public final class PublisherMappers {

  @Bridge
  public static final Mapper<OrderPlaced, OrderPlacedMessage> PLACED = mapperForward(
    OrderPlaced.class,
    OrderPlacedMessage.class
  );

  @Bridge
  public static final Mapper<OrderShipped, OrderShippedMessage> SHIPPED = mapperForward(
    OrderShipped.class,
    OrderShippedMessage.class
  );

  @Bridge
  public static final Mapper<OrderPlaced, PlacedReceipt> RECEIPT = mapperForward(
    OrderPlaced.class,
    PlacedReceipt.class
  );

  @Bridge
  public static final Mapper<OrderPlaced, PickList> PICK = mapperForward(OrderPlaced.class, PickList.class);

  @Bridge
  public static final Mapper<OrderPlaced, OrderShippedMessage> PLACED_AS_SHIPPED = mapperForward(
    OrderPlaced.class,
    OrderShippedMessage.class
  );

  private static final String PROVIDER = "io.github.eschizoid.telescope.quarkus.tests.publisher.%sBridgeProvider";

  /** The providers of the two message mappers and the two ordinary ones. */
  public static final String[] PROVIDERS = {
    String.format(PROVIDER, "OrderPlacedToOrderPlacedMessage"),
    String.format(PROVIDER, "OrderShippedToOrderShippedMessage"),
    String.format(PROVIDER, "OrderPlacedToPlacedReceipt"),
    String.format(PROVIDER, "OrderPlacedToPickList"),
  };

  /** The provider of the second mapper from {@code OrderPlaced} to a message. */
  public static final String SECOND_MESSAGE = String.format(PROVIDER, "OrderPlacedToOrderShippedMessage");

  private PublisherMappers() {}
}

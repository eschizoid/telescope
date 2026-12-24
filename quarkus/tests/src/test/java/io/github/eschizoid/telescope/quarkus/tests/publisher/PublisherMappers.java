package io.github.eschizoid.telescope.quarkus.tests.publisher;

import static io.github.eschizoid.telescope.Telescope.mapperForward;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.ForwardMapper;

/** Two mappers to messages, two ordinary ones from the same source, and a second to a message. */
public final class PublisherMappers {

  @Bridge
  public static final ForwardMapper<OrderPlaced, OrderPlacedMessage> PLACED = mapperForward(
    OrderPlaced.class,
    OrderPlacedMessage.class
  );

  @Bridge
  public static final ForwardMapper<OrderShipped, OrderShippedMessage> SHIPPED = mapperForward(
    OrderShipped.class,
    OrderShippedMessage.class
  );

  @Bridge
  public static final ForwardMapper<OrderPlaced, PlacedReceipt> RECEIPT = mapperForward(
    OrderPlaced.class,
    PlacedReceipt.class
  );

  @Bridge
  public static final ForwardMapper<OrderPlaced, PickList> PICK = mapperForward(OrderPlaced.class, PickList.class);

  @Bridge
  public static final ForwardMapper<OrderPlaced, OrderShippedMessage> PLACED_AS_SHIPPED = mapperForward(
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

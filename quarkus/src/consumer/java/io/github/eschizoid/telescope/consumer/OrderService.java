package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * The entity guide's Quarkus service layer: the hop between the request types and the entity, in
 * the transaction of the resource that calls it.
 */
@ApplicationScoped
@RequiredArgsConstructor
public class OrderService {

  private final OrderRepository orders;
  private final Mapper<PlaceOrder, Order> place;
  private final Updater<OrderChanges, Order> changes;

  public Optional<Order> get(final String number) {
    return orders.findByNumber(number);
  }

  public List<Order> list(final int page) {
    return orders.findAll().page(page, 20).list();
  }

  public Order create(final PlaceOrder order) {
    final var placed = place.check(order).orElseThrow();
    orders.persist(placed);
    return placed;
  }

  public Optional<Order> change(final String number, final OrderChanges sent) {
    final var changed = orders
      .findByNumber(number)
      .map(order -> {
        if (!order.getVersion().equals(sent.version())) throw new StaleEditException(
          order,
          order.getVersion(),
          sent.version()
        );
        return changes.update(order, sent);
      });
    orders.flush();
    return changed;
  }
}

package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The entity guide's service layer: it owns the transaction and the hop between the request types
 * and the entity, through the mapper and the updater the starter injects as beans. It compares the
 * version the client read with the order's, which the updater leaves to it.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class OrderService {

  private final OrderRepository orders;
  private final Mapper<PlaceOrder, Order> place;
  private final Updater<OrderChanges, Order> changes;

  public Optional<Order> get(final String number) {
    return orders.findByNumber(number);
  }

  public Page<Order> list(final Pageable page) {
    return orders.findAll(page);
  }

  public Order create(final PlaceOrder order) {
    return orders.save(place.check(order).orElseThrow());
  }

  public Optional<Order> change(final String number, final OrderChanges sent) {
    return orders
      .findByNumber(number)
      .map(order -> {
        if (!order.getVersion().equals(sent.version())) throw new StaleEditException(
          order,
          order.getVersion(),
          sent.version()
        );
        return orders.saveAndFlush(changes.update(order, sent));
      });
  }
}

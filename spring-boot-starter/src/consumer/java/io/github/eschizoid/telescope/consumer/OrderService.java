package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.conversion.EditMapper;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The entity guide's service layer: it owns the transaction and the hop between the request types
 * and the entity, through the two edit mapper fields the starter injects as beans.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class OrderService {

  private final OrderRepository orders;
  private final EditMapper<PlaceOrder, Order> place;
  private final EditMapper<OrderChanges, Order> edits;

  public Optional<Order> get(final String number) {
    return orders.findByNumber(number);
  }

  public Page<Order> list(final Pageable page) {
    return orders.findAll(page);
  }

  public Order create(final PlaceOrder order) {
    return orders.save(place.forward(order));
  }

  public Optional<Order> change(final String number, final OrderChanges changes) {
    return orders.findByNumber(number).map(order -> orders.saveAndFlush(edits.patchInto(order, changes)));
  }
}

package io.github.eschizoid.telescope.consumer.byhand;

import static jakarta.persistence.LockModeType.PESSIMISTIC_FORCE_INCREMENT;

import io.github.eschizoid.telescope.consumer.Catalog;
import io.github.eschizoid.telescope.consumer.Customer;
import io.github.eschizoid.telescope.consumer.Order;
import io.github.eschizoid.telescope.consumer.OrderChanges;
import io.github.eschizoid.telescope.consumer.OrderLine;
import io.github.eschizoid.telescope.consumer.OrderRepository;
import io.github.eschizoid.telescope.consumer.PlaceOrder;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The entity guide's service written without telescope: it builds the order a POST sends, writes
 * what a PATCH sends into the order it reads, and prices each line, with no mapper.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class OrderService {

  private final OrderRepository orders;
  private final EntityManager entities;
  private final Catalog catalog;

  public Optional<Order> get(final String number) {
    return orders.findByNumber(number);
  }

  public Page<Order> list(final Pageable page) {
    return orders.findAll(page);
  }

  public Order create(final PlaceOrder request) {
    final var order = new Order();
    order.setNumber(request.number());
    order.setCustomer(entities.getReference(Customer.class, request.customer()));
    order.setDelivery(request.delivery());
    for (final var sent : request.lines()) {
      final var line = new OrderLine();
      line.setSku(sent.sku());
      line.setQuantity(sent.quantity());
      line.setUnitPrice(catalog.price(sent));
      line.setOrder(order);
      order.getLines().add(line);
    }
    return orders.save(order);
  }

  public Optional<Order> change(final String number, final OrderChanges changes) {
    return orders
      .findByNumber(number)
      .map(order -> {
        // without this, an edit made against an old read overwrites the newer one
        if (!order.getVersion().equals(changes.version())) throw new OptimisticLockException(
          "Order " + number + " has changed since you read it",
          null,
          order
        );
        // a field the client left out is null, and writing it erases the stored value
        if (changes.delivery() != null) order.setDelivery(changes.delivery());
        if (changes.lines() != null) {
          // without this, a PATCH writes into a line of another order, makes a line with no
          // quantity,
          // or moves a line to another product at the price of the old one
          for (var i = 0; i < changes.lines().size(); i++) {
            final var sent = changes.lines().get(i);
            if (sent.id() == null) {
              if (sent.quantity() == null) throw new RefusedValueException(
                "lines[" + i + "].quantity",
                "a new line needs a quantity"
              );
              continue;
            }
            final var held = order
              .getLines()
              .stream()
              .filter(l -> l.getId().equals(sent.id()))
              .findFirst();
            if (held.isEmpty()) throw new RefusedValueException(
              "lines[" + i + "].id",
              "Order.lines holds no OrderLine whose id is " + sent.id() + "; nothing was written"
            );
            if (sent.sku() != null && !sent.sku().equals(held.get().getSku())) throw new RefusedValueException(
              "lines[" + i + "].sku",
              "only a new element takes a sku"
            );
          }
          for (final var sent : changes.lines()) {
            if (sent.id() == null) {
              final var line = new OrderLine();
              line.setSku(sent.sku());
              line.setQuantity(sent.quantity());
              line.setUnitPrice(catalog.price(sent));
              line.setOrder(order); // without this, the line is stored with no order
              order.getLines().add(line);
              continue;
            }
            final var held = order
              .getLines()
              .stream()
              .filter(l -> l.getId().equals(sent.id()))
              .findFirst()
              .orElseThrow();
            if (sent.quantity() != null) held.setQuantity(sent.quantity());
          }
        }
        entities.flush(); // without this, the response carries the version from before the change
        // without this, a change to the lines alone leaves the version as it was
        final var linesAlone = changes.lines() != null && order.getVersion().equals(changes.version());
        if (linesAlone) entities.lock(order, PESSIMISTIC_FORCE_INCREMENT);
        return order;
      });
  }
}

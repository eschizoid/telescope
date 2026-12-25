package io.github.eschizoid.telescope.demo.spring;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.demo.api.OrderChanges;
import io.github.eschizoid.telescope.demo.api.PlaceOrder;
import io.github.eschizoid.telescope.demo.order.Catalog;
import io.github.eschizoid.telescope.demo.order.Order;
import io.github.eschizoid.telescope.demo.order.OrderDesk;
import io.github.eschizoid.telescope.demo.order.Orders;
import io.github.eschizoid.telescope.demo.order.SampleData;
import io.github.eschizoid.telescope.demo.order.Seller;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionTemplate;

/** The order service on Spring Boot, with its orders in an in-memory H2 database. */
@SpringBootApplication
@EntityScan(basePackageClasses = Order.class)
public class OrderServiceApplication {

  public static void main(final String[] args) {
    SpringApplication.run(OrderServiceApplication.class, args);
  }

  @Bean
  Clock clock() {
    return Clock.systemDefaultZone();
  }

  @Bean
  Seller seller(@Value("${demo.seller.name}") final String name, @Value("${demo.seller.vat-id}") final String vatId) {
    return new Seller(name, vatId);
  }

  /** The products the shop sells, which prices each line an order is placed or changed with. */
  @Bean
  Catalog catalog() {
    return new Catalog(Catalog.stock());
  }

  /**
   * The desk, handed the beans the starter registers for {@code OrderMappers.PLACE} and {@code
   * OrderMappers.CHANGES}, each bound to the catalog bean that prices their lines.
   */
  @Bean
  OrderDesk orderDesk(
    final Orders orders,
    final Seller seller,
    final Clock clock,
    final Mapper<PlaceOrder, Order> place,
    final Updater<OrderChanges, Order> changes
  ) {
    return new OrderDesk(orders, seller, clock, place, changes);
  }

  @Bean
  ApplicationRunner sampleData(final OrderDesk desk, final Orders orders, final TransactionTemplate transaction) {
    return args -> transaction.executeWithoutResult(status -> SampleData.load(desk, orders));
  }
}

package io.github.eschizoid.telescope.demo.spring;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.demo.order.Customer;
import io.github.eschizoid.telescope.demo.order.Delivery;
import io.github.eschizoid.telescope.demo.order.Order;
import io.github.eschizoid.telescope.demo.order.OrderLine;
import io.github.eschizoid.telescope.demo.order.OrderStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The dashboard request {@link DashboardTest} makes, run by the {@code testWithoutTelescopeJpa}
 * task alone, with telescope-jpa off the class path. The row mapper then copies each order's lazy
 * tags, and copying a lazy list loads it: one statement per row on top of the page's two. The
 * request did not ask for the tags, so the response leaves them out although they were loaded.
 *
 * <p>The application here holds the dashboard alone, with the orders written straight through the
 * entity manager: the order desk throws telescope-jpa's {@code StaleEditException}, so the order
 * service cannot load without the module.
 */
@SpringBootTest(
  classes = DashboardWithoutTelescopeJpaTest.Dashboard.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = DashboardPage.DATABASE
)
class DashboardWithoutTelescopeJpaTest {

  /** The dashboard, its repositories and the entities, and none of the order service's mappers. */
  @Configuration
  @EnableAutoConfiguration(
    excludeName = {
      "io.github.eschizoid.telescope.spring.TelescopeAutoConfiguration",
      "io.github.eschizoid.telescope.spring.web.TelescopeWebMvcAutoConfiguration",
    }
  )
  @EntityScan(basePackageClasses = Order.class)
  @EnableJpaRepositories(basePackageClasses = DashboardController.class)
  @Import(DashboardController.class)
  static class Dashboard {}

  @LocalServerPort
  private int port;

  @Autowired
  private EntityManagerFactory factory;

  @Autowired
  private EntityManager entities;

  @Autowired
  private TransactionTemplate transaction;

  /**
   * Two customers and, once per database, one placed order more than a page holds, each with a tag
   * and a line, as {@link DashboardPage#seed} leaves the database beside the sample orders.
   */
  @BeforeEach
  void seed() {
    transaction.executeWithoutResult(status -> {
      if (!entities.createQuery("select o from Order o", Order.class).getResultList().isEmpty()) return;
      final var ada = new Customer("Ada Lovelace", "ada@example.com");
      final var grace = new Customer("Grace Hopper", "grace@example.com");
      entities.persist(ada);
      entities.persist(grace);
      for (var i = 0; i <= DashboardPage.PLACED; i++) {
        final var order = new Order();
        order.setNumber("SO-" + (1001 + i));
        order.setCustomer(i % 2 == 0 ? ada : grace);
        order.setStatus(OrderStatus.PLACED);
        order.setDelivery(Delivery.STANDARD);
        order.setPlacedOn(LocalDate.of(2026, 11, 2));
        order.addTag("b2b");
        final var line = new OrderLine();
        line.setSku("MUG-01");
        line.setName("Mug");
        line.setQuantity(1);
        line.setUnitPrice(new BigDecimal("12.00"));
        line.setCostPrice(new BigDecimal("4.00"));
        order.addLine(line);
        entities.persist(order);
      }
    });
  }

  @Test
  @DisplayName("no container policy is registered")
  void theModuleIsOffTheClassPath() {
    assertThat(ServiceLoader.load(ContainerCopy.Policy.class).findFirst()).isEmpty();
  }

  @Test
  @DisplayName("a full page of rows costs one more statement per row, to load tags the response then leaves out")
  void aPageLoadsEveryOrdersTags() {
    final var served = DashboardPage.get(port, factory, "/orders/dashboard?status=PLACED");
    assertThat(served.statements())
      .as("the page's rows, its count and each row's tags")
      .isEqualTo(2L + DashboardPage.PLACED);
    assertThat(JsonPath.<List<String>>read(served.body(), "$.content[*].number")).hasSize(DashboardPage.PLACED);
    assertThat(served.body()).as("the tags were not asked for").doesNotContain("tags");
  }
}

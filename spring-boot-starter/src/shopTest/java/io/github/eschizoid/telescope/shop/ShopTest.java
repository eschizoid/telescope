package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.ResolvableType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * The README's shop as a Spring Boot application. Each chain is a field with no annotation, and the
 * starter registers it as a bean of the field's generic type, so the service takes three mappers of
 * one raw type, two of them from the same source, by their type arguments alone.
 */
@SpringBootTest(classes = ShopApplication.class)
@RecordApplicationEvents
class ShopTest {

  @Autowired
  private Checkouts checkouts;

  @Autowired
  private Orders orders;

  @Autowired
  private ApplicationEvents events;

  @Autowired
  private ApplicationContext context;

  private static Checkout checkout() {
    return new Checkout(
      "SO-1002",
      new Customer("Ada Lovelace", "ada@example.com"),
      new Address("12 St James's Square", "London"),
      List.of(new CartItem("BAG-04", 3), new CartItem("PEN-01", 2)),
      new Card("4242")
    );
  }

  @Test
  @DisplayName(
    "placing a checkout saves the order the catalog and pricing beans priced, publishes its pick list and answers" +
      " its receipt"
  )
  void placesAnOrder() {
    final var receipt = checkouts.place(checkout());

    assertThat(receipt).isEqualTo(
      new Receipt(
        "SO-1002",
        "Ada Lovelace",
        new AddressView("12 St James's Square", "London"),
        List.of(new ItemView("BAG-04", 3, new BigDecimal("10.00")), new ItemView("PEN-01", 2, new BigDecimal("1.50"))),
        new CardView("4242"),
        new BigDecimal("33.00")
      )
    );
    final var saved = orders.saved().getLast();
    assertThat(saved.getMargin()).isEqualByComparingTo("0.20");
    assertThat(saved.getPayment()).isEqualTo(new Card("4242"));
    assertThat(saved.getItems())
      .extracting(Item::getPrice)
      .containsExactly(new BigDecimal("10.00"), new BigDecimal("1.50"));
    assertThat(events.stream(PickList.class)).containsExactly(
      new PickList("SO-1002", List.of(new Picked("BAG-04", 3), new Picked("PEN-01", 2)))
    );
    assertThat(AopUtils.isAopProxy(checkouts)).as("the service's transaction is applied").isTrue();
  }

  @Test
  @DisplayName("a PayPal payment becomes a PayPalView with nothing written for it")
  void payPalBecomesItsView() {
    final var paid = new Checkout(
      "SO-1003",
      checkout().customer(),
      checkout().shipTo(),
      checkout().items(),
      new PayPal("ada@example.com")
    );

    assertThat(checkouts.place(paid).payment()).isEqualTo(new PayPalView("ada@example.com"));
  }

  @Test
  @DisplayName("an order with no customer gives a receipt for a walk-in customer")
  void noCustomerGivesAWalkIn() {
    final var anonymous = new Checkout("SO-1005", null, checkout().shipTo(), checkout().items(), new Card("4242"));

    final var receipt = checkouts.place(anonymous);

    assertThat(receipt.customerName()).isEqualTo("walk-in");
    assertThat(receipt.number()).isEqualTo("SO-1005");
  }

  @Test
  @DisplayName(
    "each chain is the bean of its field's generic type, named after the field, and one whose rows call a bean is" +
      " the field bound to it"
  )
  void eachChainIsABean() {
    assertThat(bean(Order.class, Receipt.class)).isSameAs(OrderMappers.RECEIPT);
    assertThat(bean(Order.class, PickList.class)).isSameAs(OrderMappers.PICK_LIST);
    assertThat(bean(Status.class, StatusView.class)).isSameAs(OrderMappers.STATUS);
    assertThat(bean(Checkout.class, Order.class)).isNotSameAs(OrderMappers.ORDER);
    assertThat(context.getBean("OrderMappers.RECEIPT")).isSameAs(OrderMappers.RECEIPT);
    assertThat(context.getBean("OrderMappers.ORDER")).isSameAs(bean(Checkout.class, Order.class));
  }

  @Test
  @DisplayName("the chains run the generated mappers, not the runtime path")
  void theChainsAreGenerated() {
    for (final var mapper : List.of(
      OrderMappers.RECEIPT,
      OrderMappers.PICK_LIST,
      OrderMappers.ITEM,
      OrderMappers.ORDER,
      OrderMappers.STATUS
    )) {
      assertThat(mapper.explain().declared())
        .as(mapper.toString())
        .map(OpticNode.Declared::runs)
        .contains(OpticNode.Runs.GENERATED);
    }
  }

  @Test
  @DisplayName("without a Pricing bean the application fails to start, naming the field, the row and the service")
  void aMissingBeanFailsStartup() {
    final var builder = new SpringApplicationBuilder(WithoutPricing.class).web(WebApplicationType.NONE);

    assertThatThrownBy(builder::run)
      .rootCause()
      .hasMessage(
        "The mapper OrderMappers.ORDER needs a bean of Pricing, for set(Order::getMargin).using(Pricing::margin)," +
          " and the application declares none. Declare a bean of " +
          Pricing.class.getName() +
          "."
      );
  }

  private Object bean(final Class<?> source, final Class<?> target) {
    return context.getBeanProvider(ResolvableType.forClassWithGenerics(Mapper.class, source, target)).getObject();
  }

  /** The shop with every bean but {@code Pricing}. */
  @Configuration(proxyBeanMethods = false)
  @EnableAutoConfiguration
  @Import(Checkouts.class)
  static class WithoutPricing {

    @Bean
    Catalog catalog() {
      return new Catalog();
    }

    @Bean
    Orders orders() {
      return new Orders();
    }
  }
}

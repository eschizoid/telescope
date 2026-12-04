package io.github.eschizoid.telescope.spring.web.it.transactions;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

/**
 * A request-scoped controller declaring a transaction: the scoped proxy the handler mapping holds
 * is not the bean the transaction advises, and the target created for each request is, so its
 * response is mapped inside the transaction and nothing is logged about the proxy.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
  classes = ScopedProxyIntegrationTest.App.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
class ScopedProxyIntegrationTest {

  @SpringBootConfiguration
  @EnableAutoConfiguration
  @Import(ScopedTransactions.class)
  static class App {}

  @LocalServerPort
  private int port;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private EntityManagerFactory factory;

  @Test
  @DisplayName("a request-scoped controller's response reads the lazy lines, and no warning names it")
  void aScopedControllerIsMappedInTheTransaction(final CapturedOutput output) {
    final var entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    transactions.executeWithoutResult(status -> {
      final var customer = new Customer();
      customer.setName("Ada Lovelace");
      entities.persist(customer);
      final var order = new Order();
      order.setNumber("SO-9");
      order.setCustomer(customer);
      final var line = new OrderLine();
      line.setSku("A");
      line.setQuantity(1);
      order.addLine(line);
      entities.persist(order);
    });
    final var answered = RestClient.create("http://localhost:" + port)
      .get()
      .uri("/scoped/orders/SO-9")
      .retrieve()
      .body(OrderDto.class);
    assertThat(answered.customerName()).isEqualTo("Ada Lovelace");
    assertThat(answered.lines()).containsExactly(new LineDto("A", 1));
    assertThat(output.getAll()).doesNotContain("ScopedTransactions#order declares a transaction");
  }
}

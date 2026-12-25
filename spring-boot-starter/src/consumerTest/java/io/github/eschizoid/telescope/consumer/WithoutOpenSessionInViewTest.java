package io.github.eschizoid.telescope.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

/**
 * The entity guide's service behind a controller that holds no transaction, with Open Session In
 * View turned off: each response is mapped after the service's transaction has ended, and a
 * response type that reads the lazy customer finds no session to load it from, after a write has
 * already committed. telescope-jpa's README states the requirement this shows, which the entity
 * guide's own controller meets by holding the transaction.
 */
@SpringBootTest(
  classes = ServiceTransactionApplication.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
@ExtendWith(OutputCaptureExtension.class)
class WithoutOpenSessionInViewTest {

  @LocalServerPort
  private int port;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private EntityManagerFactory factory;

  @BeforeEach
  void anOrderOfAdaLovelace() {
    HeroApplication.seed(transactions, SharedEntityManagerCreator.createSharedEntityManager(factory));
  }

  @Test
  @DisplayName("without Open Session In View, a response read after the service's transaction fails on a lazy field")
  void aLazyFieldCannotBeReadAfterTheServiceCommits(final CapturedOutput output) {
    final var failed = catchThrowableOfType(HttpServerErrorException.class, () ->
      RestClient.create("http://localhost:" + port).get().uri("/orders/SO-1001").retrieve().toBodilessEntity()
    );
    assertThat(failed.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(output).contains("org.hibernate.LazyInitializationException: Could not initialize proxy");
  }

  @Test
  @DisplayName(
    "without Open Session In View, a PATCH is committed, but the client gets 500, so it cannot tell the write succeeded"
  )
  void aPatchIsCommittedAndThenFails() {
    final var failed = catchThrowableOfType(HttpServerErrorException.class, () ->
      RestClient.create("http://localhost:" + port)
        .patch()
        .uri("/orders/SO-1001")
        .contentType(MediaType.APPLICATION_JSON)
        .body("{\"version\":0,\"delivery\":\"EXPRESS\"}")
        .retrieve()
        .toBodilessEntity()
    );
    assertThat(failed.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    final var entities = SharedEntityManagerCreator.createSharedEntityManager(factory);
    final var stored = transactions.execute(status ->
      entities
        .createQuery("select o.delivery from Order o where o.number = 'SO-1001'", Delivery.class)
        .getSingleResult()
    );
    assertThat(stored).isEqualTo(Delivery.EXPRESS);
  }
}

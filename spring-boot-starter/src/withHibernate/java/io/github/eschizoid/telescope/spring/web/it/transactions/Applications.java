package io.github.eschizoid.telescope.spring.web.it.transactions;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * The applications serving the transactional handlers, in this package so their entities are found.
 */
final class Applications {

  private Applications() {}

  /** Transaction management as Spring Boot configures it. */
  @SpringBootConfiguration
  @EnableAutoConfiguration
  @Import({ MethodTransactions.class, ClassTransactions.class })
  static class Standard {}

  /** Transaction management the application declares itself, its advisor ordered first. */
  @SpringBootConfiguration
  @EnableAutoConfiguration
  @EnableTransactionManagement(order = Ordered.HIGHEST_PRECEDENCE)
  @Import({ MethodTransactions.class, ClassTransactions.class })
  static class OrderedFirst {}
}

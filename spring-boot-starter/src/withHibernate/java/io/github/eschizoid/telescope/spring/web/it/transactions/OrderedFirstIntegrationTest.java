package io.github.eschizoid.telescope.spring.web.it.transactions;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

/** Handlers declaring their own transaction, under transaction management ordered first. */
@SpringBootTest(
  classes = Applications.OrderedFirst.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
class OrderedFirstIntegrationTest extends InTransactionContract {

  @Override
  String prefix() {
    return "/method";
  }
}

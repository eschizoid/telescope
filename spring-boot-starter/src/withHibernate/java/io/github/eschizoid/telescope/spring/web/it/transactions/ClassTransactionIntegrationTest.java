package io.github.eschizoid.telescope.spring.web.it.transactions;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

/** A handler whose class declares the transaction, under Spring Boot's transaction management. */
@SpringBootTest(
  classes = Applications.Standard.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
class ClassTransactionIntegrationTest extends InTransactionContract {

  @Override
  String prefix() {
    return "/class";
  }
}

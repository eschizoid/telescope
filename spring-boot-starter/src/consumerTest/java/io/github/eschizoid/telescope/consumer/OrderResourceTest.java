package io.github.eschizoid.telescope.consumer;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;

/**
 * The entity guide's resource as the consumer compiles it, with Open Session In View off: the
 * controller holds the transaction, and each response is mapped through {@code DTO} inside it.
 */
@SpringBootTest(
  classes = HeroApplication.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
class OrderResourceTest extends OrderResourceContract {

  @Override
  protected HttpStatus atTheSameMoment() {
    return HttpStatus.INTERNAL_SERVER_ERROR;
  }
}

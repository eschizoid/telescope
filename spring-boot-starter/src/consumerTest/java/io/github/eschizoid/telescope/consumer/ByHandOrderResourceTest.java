package io.github.eschizoid.telescope.consumer;

import io.github.eschizoid.telescope.consumer.byhand.ByHandApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;

/**
 * The entity guide's resource written by hand, with no telescope mapper and no telescope
 * auto-configuration, held to every answer the resource telescope maps gives, with Open Session In
 * View off as well.
 */
@SpringBootTest(
  classes = ByHandApplication.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.jpa.open-in-view=false"
)
class ByHandOrderResourceTest extends OrderResourceContract {

  @Override
  protected HttpStatus atTheSameMoment() {
    return HttpStatus.CONFLICT;
  }
}

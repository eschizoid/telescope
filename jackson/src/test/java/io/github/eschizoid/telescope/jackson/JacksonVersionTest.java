package io.github.eschizoid.telescope.jackson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Jackson the suite runs on is the one its task names: a task that runs the suite on an older
 * Jackson passes the version it resolved, so a classpath that kept the newer one fails here rather
 * than passing for the wrong release.
 */
class JacksonVersionTest {

  @Test
  @DisplayName("the suite runs on the Jackson core and databind release its task names")
  void runsOnTheNamedJackson() {
    final var expected = System.getProperty("telescope.jackson.expected-version");
    assumeTrue(expected != null, "the task runs on the Jackson the build compiles against");
    assertEquals(expected, new JsonFactory().version().toString());
    assertEquals(expected, JsonMapper.builder().build().version().toString());
  }
}

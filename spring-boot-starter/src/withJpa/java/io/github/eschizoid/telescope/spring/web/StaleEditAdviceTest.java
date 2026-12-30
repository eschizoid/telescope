package io.github.eschizoid.telescope.spring.web;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.eschizoid.telescope.spring.web.fixtures.stale.CounterController;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Pins that telescope's answer to a stale edit is the last one asked: an advice the application
 * declares for the refusal or for any class it extends answers instead.
 */
class StaleEditAdviceTest {

  @RestControllerAdvice
  static class OptimisticLockAdvice {

    @ExceptionHandler(OptimisticLockException.class)
    ResponseEntity<String> locked(final OptimisticLockException locked) {
      return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body("application's own");
    }
  }

  @RestControllerAdvice
  static class PersistenceAdvice {

    @ExceptionHandler(PersistenceException.class)
    ResponseEntity<String> failed(final PersistenceException failed) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("application's own");
    }
  }

  /** An advice for every exception, whose handler takes the refusal too. */
  @RestControllerAdvice
  static class EverythingAdvice {

    @ExceptionHandler(Exception.class)
    ResponseEntity<String> failed(final Exception failed) {
      return ResponseEntity.status(HttpStatus.I_AM_A_TEAPOT).body("application's own");
    }
  }

  /**
   * Registers {@link EverythingAdvice} after telescope's configuration, as a later module would.
   */
  @AutoConfiguration(after = TelescopeWebMvcAutoConfiguration.class)
  static class LateAdvice {

    @Bean
    EverythingAdvice everythingAdvice() {
      return new EverythingAdvice();
    }
  }

  private static final String STALE = "{\"version\":3,\"count\":5}";

  @Test
  void aStaleEditIsAConflictWhereTheApplicationAnswersNothing() {
    WebMvcTestSupport.runner()
      .withUserConfiguration(CounterController.class)
      .run(context ->
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(patch("/counters/1").contentType(MediaType.APPLICATION_JSON).content(STALE))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.detail").value(startsWith("this has changed since you read it")))
      );
  }

  @Test
  void aStaleEditAnotherLayerWrappedIsAConflictToo() {
    WebMvcTestSupport.runner()
      .withUserConfiguration(CounterController.class)
      .run(context ->
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(patch("/counters/1/translated").contentType(MediaType.APPLICATION_JSON).content(STALE))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.detail").value(startsWith("this has changed since you read it")))
      );
  }

  @Test
  void anAdviceRegisteredAfterTelescopesForEveryExceptionAnswersInstead() {
    WebMvcTestSupport.runner()
      .withConfiguration(AutoConfigurations.of(LateAdvice.class))
      .withUserConfiguration(CounterController.class)
      .run(context ->
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(patch("/counters/1").contentType(MediaType.APPLICATION_JSON).content(STALE))
          .andExpect(status().is(418))
          .andExpect(content().string("application's own"))
      );
  }

  @Test
  void anAdviceOfTheApplicationsForASupertypeAnswersInstead() {
    for (final var advice : new Class<?>[] { OptimisticLockAdvice.class, PersistenceAdvice.class }) {
      WebMvcTestSupport.runner()
        .withUserConfiguration(CounterController.class, advice)
        .run(context ->
          MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
            .build()
            .perform(patch("/counters/1").contentType(MediaType.APPLICATION_JSON).content(STALE))
            .andExpect(status().is(advice == OptimisticLockAdvice.class ? 412 : 503))
            .andExpect(content().string("application's own"))
        );
    }
  }

  @Test
  void aStaleChangeAServiceRefusesIsAConflict() {
    WebMvcTestSupport.runner()
      .withUserConfiguration(CounterController.class)
      .run(context ->
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(post("/counters/1/at/3"))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.detail").value(startsWith("this has changed since you read it")))
      );
  }

  @Test
  void aKeyTheUpdaterRefusesIsUnprocessable() {
    WebMvcTestSupport.runner()
      .withUserConfiguration(CounterController.class)
      .run(context ->
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(patch("/counters/1/count").contentType(MediaType.APPLICATION_JSON).content("{\"id\":7,\"count\":5}"))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.field").value("id"))
      );
  }
}

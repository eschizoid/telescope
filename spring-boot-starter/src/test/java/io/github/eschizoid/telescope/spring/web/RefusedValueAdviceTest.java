package io.github.eschizoid.telescope.spring.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.spring.web.fixtures.refused.BasketController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Pins that a value a row refuses answers 422 naming where the request sent it, and that the answer
 * is the last one asked: an advice the application declares for the refusal or for any class it
 * extends answers instead.
 */
class RefusedValueAdviceTest {

  @RestControllerAdvice
  static class RefusedAdvice {

    @ExceptionHandler(RefusedValueException.class)
    ResponseEntity<String> refused(final RefusedValueException refused) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("application's own");
    }
  }

  @RestControllerAdvice
  static class RuntimeAdvice {

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<String> failed(final RuntimeException failed) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("application's own");
    }
  }

  private static final String UNKNOWN_SKU =
    "{\"owner\":\"ada\",\"items\":[{\"sku\":\"TEA-1\",\"quantity\":1},{\"sku\":\"MUG-9\",\"quantity\":2}]}";

  @Test
  @DisplayName("a refused value answers 422 with the refusal as the detail and where it was sent as field")
  void aRefusedValueIsUnprocessable() {
    for (final var uri : new String[] { "/baskets", "/baskets/wrapped" }) {
      WebMvcTestSupport.runner()
        .withUserConfiguration(BasketController.class)
        .run(context ->
          MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
            .build()
            .perform(post(uri).contentType(MediaType.APPLICATION_JSON).content(UNKNOWN_SKU))
            .andExpect(status().is(422))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("items[1].sku was refused, no product with SKU MUG-9"))
            .andExpect(jsonPath("$.field").value("items[1].sku"))
            .andExpect(jsonPath("$.errors.length()").value(1))
            .andExpect(jsonPath("$.errors[0].field").value("items[1].sku"))
            .andExpect(jsonPath("$.errors[0].reason").value("no product with SKU MUG-9"))
            .andExpect(jsonPath("$.title").value("Unprocessable Content"))
        );
    }
  }

  @Test
  @DisplayName("a refusal of several values answers one 422 listing each as errors, with no field")
  void severalRefusedValuesAreUnprocessable() {
    WebMvcTestSupport.runner()
      .withUserConfiguration(BasketController.class)
      .run(context ->
        MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
          .build()
          .perform(post("/baskets/many").contentType(MediaType.APPLICATION_JSON).content(UNKNOWN_SKU))
          .andExpect(status().is(422))
          .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
          .andExpect(jsonPath("$.detail").value("2 values are wrong: items[1].sku, items[1].quantity"))
          .andExpect(jsonPath("$.field").doesNotExist())
          .andExpect(jsonPath("$.errors[0].field").value("items[1].sku"))
          .andExpect(jsonPath("$.errors[0].reason").value("no product with SKU MUG-9"))
          .andExpect(jsonPath("$.errors[1].field").value("items[1].quantity"))
          .andExpect(jsonPath("$.errors[1].reason").value("too many"))
      );
  }

  @Test
  @DisplayName("an advice of the application's for the refusal or a class it extends answers instead")
  void anAdviceOfTheApplicationsAnswersInstead() {
    for (final var advice : new Class<?>[] { RefusedAdvice.class, RuntimeAdvice.class }) {
      WebMvcTestSupport.runner()
        .withUserConfiguration(BasketController.class, advice)
        .run(context ->
          MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext())
            .build()
            .perform(post("/baskets").contentType(MediaType.APPLICATION_JSON).content(UNKNOWN_SKU))
            .andExpect(status().is(advice == RefusedAdvice.class ? 400 : 503))
            .andExpect(content().string("application's own"))
        );
    }
  }
}

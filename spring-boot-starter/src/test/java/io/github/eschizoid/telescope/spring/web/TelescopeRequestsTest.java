package io.github.eschizoid.telescope.spring.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

import io.github.eschizoid.telescope.spring.web.fixtures.request.CreateUserRequest;
import io.github.eschizoid.telescope.spring.web.fixtures.request.NewUser;
import io.github.eschizoid.telescope.spring.web.fixtures.request.NewUserView;
import io.github.eschizoid.telescope.spring.web.fixtures.request.plain.NewUserMappers;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Every request-body mapping is resolved at startup, and every refusal names the parameter. */
class TelescopeRequestsTest {

  private static final String ADA = "{\"displayName\":\"Ada\",\"emailAddress\":\"ADA@EXAMPLE.ORG\"}";

  @Configuration(proxyBeanMethods = false)
  @ComponentScan(basePackageClasses = NewUserMappers.class)
  static class PlainRequestMappers {}

  @RestController
  static class PlainController {

    @PostMapping("/plain")
    NewUser create(@TelescopeRequestBody(from = CreateUserRequest.class) final NewUser user) {
      return user;
    }
  }

  @RestController
  static class NoFromController {

    @PostMapping("/no-from")
    NewUser create(@TelescopeRequestBody final NewUser user) {
      return user;
    }
  }

  @RestController
  static class HolderWithFromController {

    @PostMapping("/holder-from")
    NewUser create(
      @TelescopeRequestBody(from = CreateUserRequest.class) final TelescopeRequest<CreateUserRequest, NewUser> request
    ) {
      return request.mapped();
    }
  }

  @RestController
  static class WildcardHolderController {

    @PostMapping("/wildcard")
    Object create(final TelescopeRequest<?, NewUser> request) {
      return request.mapped();
    }
  }

  @RestController
  static class OptionalController {

    @PostMapping("/optional")
    Object create(@TelescopeRequestBody(from = CreateUserRequest.class) final Optional<NewUser> user) {
      return user;
    }
  }

  @RestController
  static class MapController {

    @PostMapping("/map")
    Object create(@TelescopeRequestBody(from = CreateUserRequest.class) final Map<String, NewUser> users) {
      return users;
    }
  }

  @RestController
  static class BothAnnotationsController {

    @PostMapping("/both")
    NewUser create(@TelescopeRequestBody(from = CreateUserRequest.class) @RequestBody final NewUser user) {
      return user;
    }
  }

  // No component of NewUser is named like a component of CreateUserRequest.
  @RestController
  static class UnpairedController {

    @PostMapping("/unpaired")
    NewUser create(@TelescopeRequestBody(from = CreateUserRequest.class) final NewUser user) {
      return user;
    }
  }

  // NewUser pairs name with NewUserView and leaves email at its default.
  @RestController
  static class PartialController {

    @PostMapping("/partial")
    NewUser create(@TelescopeRequestBody(from = NewUserView.class) final NewUser user) {
      return user;
    }
  }

  @Test
  void noFromFailsStartup() {
    failsWith(NoFromController.class, "NoFromController#create(user): set from on @TelescopeRequestBody.");
  }

  @Test
  void fromOnAHolderFailsStartup() {
    failsWith(
      HolderWithFromController.class,
      "HolderWithFromController#create(request): from is not allowed on a TelescopeRequest parameter; its first type" +
        " argument is the wire type."
    );
  }

  @Test
  void holderWithoutConcreteTypeArgumentsFailsStartup() {
    failsWith(
      WildcardHolderController.class,
      "WildcardHolderController#create(request): TelescopeRequest needs two concrete type arguments"
    );
  }

  @Test
  void unsupportedParameterTypesFailStartup() {
    failsWith(
      OptionalController.class,
      "OptionalController#create(user): unsupported parameter type java.util.Optional<"
    );
    failsWith(MapController.class, "MapController#create(users): unsupported parameter type java.util.Map<");
  }

  @Test
  void requestBodyNextToTelescopeRequestBodyFailsStartup() {
    failsWith(
      BothAnnotationsController.class,
      "BothAnnotationsController#create(user): remove @RequestBody; @TelescopeRequestBody reads the body."
    );
  }

  @Test
  @DisplayName("a body with no mapper whose same-name mapping pairs no component fails startup, naming both sides")
  void bodyThatPairsNothingFailsStartup() {
    runner()
      .withUserConfiguration(UnpairedController.class)
      .run(context ->
        assertThat(context)
          .hasFailed()
          .getFailure()
          .hasStackTraceContaining(
            "UnpairedController#create(user): CreateUserRequest -> NewUser pairs nothing: no field of NewUser" +
              " (name, email) is named like a field of CreateUserRequest (displayName, emailAddress), so the" +
              " mapping would leave each at its default."
          )
      );
  }

  @Test
  @DisplayName("a body some of whose components pair by name boots and leaves the others at their default")
  void partialBodyBoots() {
    runner()
      .withUserConfiguration(PartialController.class)
      .run(context -> {
        final var mvc = MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext()).build();
        mvc
          .perform(post("/partial").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Ada\"}"))
          .andExpect(content().json("{\"name\":\"Ada\",\"email\":null}", true));
      });
  }

  private static WebApplicationContextRunner runner() {
    return WebMvcTestSupport.runner();
  }

  private static void failsWith(final Class<?> controller, final String message) {
    runner()
      .withUserConfiguration(PlainRequestMappers.class, controller)
      .run(context -> assertThat(context).hasFailed().getFailure().hasStackTraceContaining(message));
  }
}

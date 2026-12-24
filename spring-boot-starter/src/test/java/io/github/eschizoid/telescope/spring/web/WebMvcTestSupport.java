package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.spring.TelescopeAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** A servlet web context with Spring MVC and both telescope auto-configurations. */
final class WebMvcTestSupport {

  private WebMvcTestSupport() {}

  static WebApplicationContextRunner runner() {
    return new WebApplicationContextRunner()
      .withConfiguration(
        AutoConfigurations.of(TelescopeAutoConfiguration.class, TelescopeWebMvcAutoConfiguration.class)
      )
      .withUserConfiguration(Mvc.class);
  }

  @Configuration(proxyBeanMethods = false)
  @EnableWebMvc
  static class Mvc {}
}

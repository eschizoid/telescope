package io.github.eschizoid.telescope.consumer.byhand;

import io.github.eschizoid.telescope.consumer.Order;
import io.github.eschizoid.telescope.consumer.RacingCatalog;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * The entity guide's resource written by hand, as an application: the same entities, repository and
 * {@code Catalog} bean as the one telescope maps, with every telescope auto-configuration left out,
 * so nothing but the hand-written code converts a request or a response.
 */
@SpringBootConfiguration
@EnableAutoConfiguration(
  excludeName = {
    "io.github.eschizoid.telescope.spring.TelescopeAutoConfiguration",
    "io.github.eschizoid.telescope.spring.web.TelescopeWebMvcAutoConfiguration",
    "io.github.eschizoid.telescope.spring.jackson.TelescopeJacksonAutoConfiguration",
  }
)
@AutoConfigurationPackage(basePackageClasses = Order.class)
@Import({ OrderController.class, OrderService.class })
public class ByHandApplication {

  @Bean
  RacingCatalog catalog() {
    return new RacingCatalog();
  }
}

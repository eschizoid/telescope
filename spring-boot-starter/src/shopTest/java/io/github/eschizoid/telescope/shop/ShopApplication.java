package io.github.eschizoid.telescope.shop;

import io.github.eschizoid.telescope.shop.explaining.changes.Prices;
import java.time.Clock;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * The README's shop as an application: its service and its {@code Catalog} component, found by the
 * scan, and the other beans the mappers and the service call.
 */
@SpringBootApplication
class ShopApplication {

  @Bean
  Pricing pricing() {
    return new Pricing();
  }

  @Bean
  Orders orders() {
    return new Orders();
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  Prices prices() {
    return new Prices();
  }
}

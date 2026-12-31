package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.Telescope;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/**
 * Spring Boot autoconfiguration for telescope. Activates when {@link Telescope} is on the
 * classpath, which the starter guarantees. It registers a bean of every mapper field, of the
 * field's own type; a handler or a service injects the bean it needs, by its type or, where two
 * fields share a type, by the field's name.
 */
@AutoConfiguration
@ConditionalOnClass(Telescope.class)
public class TelescopeAutoConfiguration {

  /** Default constructor invoked by Spring's bean factory. */
  public TelescopeAutoConfiguration() {}

  /**
   * Registers a bean of each mapper field, of the field's own type and, where its words call a
   * service, bound to the context's beans, as {@link TelescopeMapperFields} describes. Static, so
   * it runs before the other beans' definitions are read.
   *
   * @return the registrar
   */
  @Bean
  public static TelescopeMapperFields telescopeMapperFields() {
    return new TelescopeMapperFields();
  }

  /**
   * With the {@code telescope.require-generated} system property set, initialises every class
   * holding a mapper field before any singleton is built, as {@link TelescopeRequireGenerated}
   * describes. Static, so it runs before the other beans are built.
   *
   * @return the post-processor
   */
  @Bean
  public static TelescopeRequireGenerated telescopeRequireGenerated() {
    return new TelescopeRequireGenerated();
  }
}

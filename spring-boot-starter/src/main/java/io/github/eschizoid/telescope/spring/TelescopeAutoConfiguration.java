package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.Telescope;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.ConfigurationPropertiesBinding;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Spring Boot autoconfiguration for telescope. Activates when {@link Telescope} is on the
 * classpath, which the starter guarantees. It registers a bean of every {@code @Bridge} field, of
 * the field's own type, and reads the {@code telescope.*} settings; a handler or a service injects
 * the bean it needs, by its type or, where two fields share a type, by the field's name.
 */
@AutoConfiguration
@ConditionalOnClass(Telescope.class)
@EnableConfigurationProperties(TelescopeProperties.class)
public class TelescopeAutoConfiguration {

  /** Default constructor invoked by Spring's bean factory. */
  public TelescopeAutoConfiguration() {}

  /**
   * Reads {@code telescope.default-write-strategy}, refusing {@code ADDERS} at startup with the
   * reason. Static, so the binder can use it before this configuration is built.
   *
   * @return the converter
   */
  @Bean
  @ConfigurationPropertiesBinding
  public static WriteStrategyConverter telescopeWriteStrategyConverter() {
    return new WriteStrategyConverter();
  }

  /**
   * Registers a bean of each {@code @Bridge} field, of the field's own type and, where its rows
   * call a service, bound to the context's beans, as {@link TelescopeBridgeFields} describes.
   * Static, so it runs before the other beans' definitions are read.
   *
   * @return the registrar
   */
  @Bean
  public static TelescopeBridgeFields telescopeBridgeFields() {
    return new TelescopeBridgeFields();
  }

  /**
   * With the {@code telescope.require-generated} system property set, initialises every class
   * holding a {@code @Bridge} field before any singleton is built, as {@link
   * TelescopeRequireGenerated} describes. Static, so it runs before the other beans are built.
   *
   * @return the post-processor
   */
  @Bean
  public static TelescopeRequireGenerated telescopeRequireGenerated() {
    return new TelescopeRequireGenerated();
  }
}

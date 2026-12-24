package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.mapping.WriteStrategy;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the telescope Spring Boot starter. Bound from the {@code
 * telescope.*} namespace in {@code application.yml} / {@code application.properties}.
 *
 * <pre>{@code
 * telescope:
 *   default-write-strategy: SETTERS
 * }</pre>
 *
 * <p>None of these properties are required — defaults match the behaviour you'd get from importing
 * telescope directly. {@code telescope.default-write-strategy} is reserved for a future bean
 * construction shortcut; mappers built explicitly via {@link
 * io.github.eschizoid.telescope.Telescope#mapper Telescope.mapper(...)} use their own {@code
 * writeBeans(...)} / {@code writeBean(...)} rows.
 */
@ConfigurationProperties(prefix = "telescope")
public class TelescopeProperties {

  /** Default constructor invoked by Spring's {@code @ConfigurationProperties} binder. */
  public TelescopeProperties() {}

  /**
   * Reserved default {@link WriteStrategy} for a future bean construction shortcut. Currently no
   * auto-configuration path consumes this setting. {@code ADDERS} is refused at startup, with the
   * reason.
   */
  private WriteStrategy defaultWriteStrategy;

  public WriteStrategy getDefaultWriteStrategy() {
    return defaultWriteStrategy;
  }

  public void setDefaultWriteStrategy(final WriteStrategy defaultWriteStrategy) {
    this.defaultWriteStrategy = defaultWriteStrategy;
  }
}

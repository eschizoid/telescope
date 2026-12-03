package io.github.eschizoid.telescope.quarkus.jackson.runtime;

import io.github.eschizoid.telescope.jackson.TelescopeModule;
import io.github.eschizoid.telescope.quarkus.jackson.TelescopeModuleCustomizer;
import io.quarkus.arc.All;
import io.quarkus.jackson.JsonMapperBuilderCustomizer;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adds telescope-jackson's module to the {@code JsonMapper} Quarkus builds. Where the application
 * declares {@code TelescopeModule} beans, whatever their qualifiers, each of them is added and the
 * customizers are not called. Otherwise one module is added, carrying the mappers the {@link
 * TelescopeModuleCustomizer} beans add, highest {@code @Priority} first, and no others.
 *
 * <p>The build registers this bean only when the application holds telescope-jackson and the
 * Quarkus Jackson extension, so the class carries no bean-defining annotation for discovery to find
 * without them.
 */
public class TelescopeJsonMapperCustomizer implements JsonMapperBuilderCustomizer {

  private final List<TelescopeModuleCustomizer> customizers;
  private final Instance<TelescopeModule> declared;

  /**
   * @param customizers the customizer beans, highest priority first
   * @param declared the {@code TelescopeModule} beans the application declares, of any qualifier
   */
  @Inject
  public TelescopeJsonMapperCustomizer(
    @All final List<TelescopeModuleCustomizer> customizers,
    @Any final Instance<TelescopeModule> declared
  ) {
    this.customizers = customizers;
    this.declared = declared;
  }

  @Override
  public void customize(final JsonMapper.Builder builder) {
    var added = false;
    for (final var module : declared) {
      builder.addModule(module);
      added = true;
    }
    if (added) return;
    final var module = TelescopeModule.builder();
    for (final var customizer : customizers) customizer.customize(module);
    builder.addModule(module.build());
  }
}

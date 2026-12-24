package io.github.eschizoid.telescope.quarkus;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import java.util.ArrayList;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * CDI producer for {@link TelescopeMapperRegistry}. Activates whenever the {@code telescope-
 * quarkus} extension is on the classpath — analogue of the Spring Boot starter's auto-config.
 *
 * <p>The {@code @Any Instance<Mapper<?, ?>>} parameter's handles give every {@link Mapper} bean
 * with its name, which the refusal of two mappers of one pair names: qualifiers do not filter it,
 * and ArC disambiguates the whole set of {@link Mapper} beans, dropping a {@code @DefaultBean}
 * mapper once any non-default one exists and keeping only the highest-priority alternatives once an
 * {@code @Alternative} is present. No extra wiring needed — declare a producer method or producer
 * field of type {@code Mapper<A, B>} and it shows up in the registry. {@code Mapper} is final with
 * no public constructor, so a producer is the only way to declare one.
 *
 * <p>This producer is not a default bean, so a second plain producer of {@code
 * TelescopeMapperRegistry} makes the injection ambiguous. A replacement registry needs a producer
 * annotated with {@code @Alternative} and {@code @Priority}, which CDI then chooses over this one.
 */
@ApplicationScoped
public class TelescopeProducer {

  // Read as a single property rather than through TelescopeConfig: injecting a configuration
  // mapping makes Quarkus refuse every other telescope.* property, the telescope.require-generated
  // system property among them, and the registry is in every application.
  private static final String FAIL_FAST = "telescope.registry.fail-fast";

  /** Default constructor invoked by Quarkus' CDI container. */
  public TelescopeProducer() {}

  /**
   * Build the {@link TelescopeMapperRegistry} from the {@link Mapper} beans ArC resolves, each read
   * through its handle, which also names the bean.
   */
  @Produces
  @ApplicationScoped
  public TelescopeMapperRegistry telescopeMapperRegistry(
    @Any final Instance<Mapper<?, ?>> mappers,
    @ConfigProperty(name = FAIL_FAST, defaultValue = "true") final boolean failFast
  ) {
    final var values = new ArrayList<Mapper<?, ?>>();
    final var names = new ArrayList<String>();
    for (final var handle : mappers.handles()) {
      final var bean = handle.getBean();
      values.add(handle.get());
      names.add(bean.getName() != null ? bean.getName() : bean.getBeanClass().getName());
    }
    return new TelescopeMapperRegistry(values, names, failFast);
  }

  /**
   * With {@code telescope.registry.fail-fast} on, builds the registry when the application starts,
   * so two {@link Mapper} beans for one pair fail the startup rather than the registry's first use.
   * The registry is injected as its client proxy, which builds nothing until a method is called.
   */
  void buildAtStartup(
    @Observes final StartupEvent started,
    final TelescopeMapperRegistry registry,
    @ConfigProperty(name = FAIL_FAST, defaultValue = "true") final boolean failFast
  ) {
    if (failFast) registry.size();
  }
}

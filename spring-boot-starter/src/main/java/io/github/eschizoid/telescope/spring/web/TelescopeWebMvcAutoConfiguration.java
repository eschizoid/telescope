package io.github.eschizoid.telescope.spring.web;

import io.github.eschizoid.telescope.spring.TelescopeAutoConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.accept.ContentNegotiationManager;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

/**
 * Answers, with a problem detail, the refusals telescope raises for what a request sent: a value a
 * row refuses with 422, a write breaking a unique constraint on one property with 409 and, with the
 * persistence API on the classpath, a stale edit with 409. Active in a servlet web application with
 * Spring MVC on the classpath.
 */
@AutoConfiguration(after = TelescopeAutoConfiguration.class)
@ConditionalOnWebApplication(type = Type.SERVLET)
@ConditionalOnClass(RequestMappingHandlerAdapter.class)
public class TelescopeWebMvcAutoConfiguration {

  /** Creates the configuration; Spring instantiates it. */
  public TelescopeWebMvcAutoConfiguration() {}

  // The bean methods and the nested configuration are public: on the module path Spring calls them
  // from its own modules, which reach public members of this exported package without an opens.

  /**
   * The resolver answering a refused value with 422, and a write refused for breaking a unique
   * constraint telescope-jpa places on one property with 409, writing its problem detail through
   * the converters and the content negotiation Spring MVC writes response bodies with.
   *
   * @param adapter the handler adapter whose message converters write the answer
   * @param negotiation the content negotiation of Spring MVC, where it has one
   * @return the resolver
   */
  @Bean
  public TelescopeRefusals telescopeRefusals(
    final ObjectProvider<RequestMappingHandlerAdapter> adapter,
    final ObjectProvider<ContentNegotiationManager> negotiation
  ) {
    final var resolver = new TelescopeRefusals();
    adapter.ifAvailable(found -> resolver.setMessageConverters(found.getMessageConverters()));
    negotiation.ifAvailable(resolver::setContentNegotiationManager);
    return resolver;
  }

  /** Answers an edit refused as stale with 409 when the persistence API is on the classpath. */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(
    name = {
      "jakarta.persistence.OptimisticLockException", "io.github.eschizoid.telescope.jpa.edits.StaleEditException",
    }
  )
  public static class StaleEdits {

    /** Creates the configuration; Spring instantiates it. */
    public StaleEdits() {}

    /**
     * The resolver answering a stale edit, writing its problem detail through the converters and
     * the content negotiation Spring MVC writes response bodies with.
     *
     * @param adapter the handler adapter whose message converters write the answer
     * @param negotiation the content negotiation of Spring MVC, where it has one
     * @return the resolver
     */
    @Bean
    public TelescopeStaleEdits telescopeStaleEdits(
      final ObjectProvider<RequestMappingHandlerAdapter> adapter,
      final ObjectProvider<ContentNegotiationManager> negotiation
    ) {
      final var resolver = new TelescopeStaleEdits();
      adapter.ifAvailable(found -> resolver.setMessageConverters(found.getMessageConverters()));
      negotiation.ifAvailable(resolver::setContentNegotiationManager);
      return resolver;
    }
  }
}

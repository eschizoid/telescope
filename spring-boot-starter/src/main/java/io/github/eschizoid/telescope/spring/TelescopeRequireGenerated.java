package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.util.ClassUtils;

/**
 * With the {@code telescope.require-generated} system property set on the JVM, refuses startup,
 * before any singleton is built, for every mapper and updater field of the application that has no
 * generated code, naming them all at once in the words their first {@code map} or {@code update}
 * would use. The application's fields are those of the classes under its auto-configuration
 * packages, and of the class each registered provider declares its field in; a library's field with
 * no generated code has no provider and no bean, and is refused at its first use. The classes the
 * processor recorded for the older form are initialised first. The classes are not registered for
 * reflection, so in a native image one can be passed over here. Without the property it does
 * nothing.
 */
public final class TelescopeRequireGenerated implements BeanFactoryPostProcessor, BeanClassLoaderAware {

  private ClassLoader loader = TelescopeRequireGenerated.class.getClassLoader();

  /** Default constructor invoked by Spring's bean factory. */
  public TelescopeRequireGenerated() {}

  @Override
  public void setBeanClassLoader(final ClassLoader classLoader) {
    this.loader = classLoader;
  }

  @Override
  public void postProcessBeanFactory(final ConfigurableListableBeanFactory beanFactory) throws BeansException {
    BridgeRegistry.initialiseRecorded(loader);
    if (!Boolean.getBoolean(BridgeRegistry.REQUIRE_GENERATED)) return;
    final var classes = new LinkedHashSet<>(BridgeRegistry.recordedClasses(loader));
    if (AutoConfigurationPackages.has(beanFactory)) {
      for (final var root : AutoConfigurationPackages.get(beanFactory)) classes.addAll(classesUnder(root));
    }
    Telescope.refuseUngenerated(classes, loader);
  }

  /** The binary names of the classes under the package {@code root}, read without loading them. */
  private Set<String> classesUnder(final String root) {
    final var found = new LinkedHashSet<String>();
    final var resolver = new PathMatchingResourcePatternResolver(loader);
    final var readers = new CachingMetadataReaderFactory(loader);
    final var pattern = "classpath*:" + ClassUtils.convertClassNameToResourcePath(root) + "/**/*.class";
    final Resource[] resources;
    try {
      resources = resolver.getResources(pattern);
    } catch (final IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
    for (final var resource : resources) {
      try {
        found.add(readers.getMetadataReader(resource).getClassMetadata().getClassName());
      } catch (final IOException unreadable) {
        // A class file that cannot be read holds no field this can work out.
      }
    }
    return found;
  }
}

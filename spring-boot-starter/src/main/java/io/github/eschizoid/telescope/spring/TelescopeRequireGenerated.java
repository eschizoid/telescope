package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;

/**
 * With the {@code telescope.require-generated} system property set on the JVM, initialises, before
 * any singleton is built, the classes the processor recorded and the class each registered provider
 * declares its field in, so a field there that would run on the runtime path fails startup naming
 * it, rather than the first request that reaches it. A class the processor never ran on is not
 * among them and is refused when it is first initialised, as is a plain mapper field without
 * {@code @Bridge} in any other class. The classes are not registered for reflection, so in a native
 * image one can be passed over here. Without the property it does nothing.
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
  }
}

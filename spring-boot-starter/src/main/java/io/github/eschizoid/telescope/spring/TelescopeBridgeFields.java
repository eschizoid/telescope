package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.Sources;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.pairing.EndpointMappers;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.aot.BeanRegistrationAotContribution;
import org.springframework.beans.factory.aot.BeanRegistrationAotProcessor;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.RegisteredBean;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.core.ResolvableType;

/**
 * Registers, for every {@code @Bridge} field, one singleton bean of the field's declared type,
 * {@code Updater<OrderChanges, Order>}, {@code Mapper<Order, OrderDto>} or {@code
 * TwoWayMapper<Order, OrderDto>}. Where the field's rows call a service, their own or through a
 * mapper they convert through, the bean holds the field's mapper bound to the one bean of each
 * service, and is built with the other singletons at startup; any other field's bean is the field's
 * own value, built only when something injects it. Where the context records its auto-configuration
 * packages, a field of a class outside them, as one of a library, is lazy whatever its rows: it is
 * built when a bean that injects it is, which for a singleton the context builds at startup is
 * startup, and never where nothing injects it, so a library's mapper the application does not use
 * costs nothing and asks for no service. The fields are the ones the {@code @Bridge} processor
 * recorded in its generated providers, which {@code ServiceLoader} finds; the field's value is read
 * from its provider, so nothing is scanned or read reflectively. A private field has no bean, since
 * no provider can read it.
 *
 * <p>Each bean is named as {@link #beanNames} names it, after the field as its class writes it,
 * {@code OrderMappers.EDITS}, or by its class's binary name, {@code shop.OrderMappers.EDITS}; the
 * binary name is always an alias. Either name is what a {@code @Qualifier} takes. It is an ordinary
 * bean of its type: another bean of that type, a second field's or the application's own, makes an
 * unqualified injection point ambiguous. A service with no bean, or with two beans and none
 * primary, fails the building of the field's bean naming the field, the row and the service: at
 * startup for a field of the application, and for a library's field where a bean built at startup
 * injects it, and at the first use where only a lazy injection point or an {@code ObjectProvider}
 * reaches a library's field.
 *
 * <p>Each definition calls a static factory method of this class with the field's binary name as a
 * string, never a class literal, so Spring AOT writes code for it whatever the access of the class
 * that declares the field; this registrar itself is left out of the AOT-processed context, whose
 * definitions already hold the beans.
 *
 * <p>It logs the beans it registers at {@code INFO} under this class's name, one line each with the
 * pair, a merge field's sources as {@code merged sources}, and the services the bean is bound to,
 * and nothing where the application has no field. An AOT-processed context, which leaves this
 * registrar out, logs nothing.
 */
public final class TelescopeBridgeFields
  implements BeanDefinitionRegistryPostProcessor, BeanClassLoaderAware, BeanRegistrationAotProcessor
{

  private static final Logger LOGGER = System.getLogger(TelescopeBridgeFields.class.getName());

  private ClassLoader loader = TelescopeBridgeFields.class.getClassLoader();

  /** Default constructor invoked by Spring's bean factory. */
  public TelescopeBridgeFields() {}

  @Override
  public void setBeanClassLoader(final ClassLoader classLoader) {
    this.loader = classLoader;
  }

  @Override
  public void postProcessBeanDefinitionRegistry(final BeanDefinitionRegistry registry) throws BeansException {
    final var lines = new StringBuilder();
    final var packages = applicationPackages(registry);
    for (final var named : beanNames(BridgeRegistry.fields(loader), registry).entrySet()) {
      final var provider = named.getKey();
      final var name = named.getValue();
      final var from =
        provider.sourceType() == Sources.class ? "merged sources" : provider.sourceType().getSimpleName();
      lines.append("\n  ").append(name).append(" (").append(from);
      lines.append(" → ").append(provider.targetType().getSimpleName()).append(')');
      for (final var service : provider.services()) lines.append(", bound to ").append(service.getSimpleName());
      final var definition = new RootBeanDefinition(TelescopeBridgeFields.class);
      definition.setTargetType(
        ResolvableType.forClassWithGenerics(provider.fieldType(), provider.sourceType(), provider.targetType())
      );
      final var arguments = definition.getConstructorArgumentValues();
      arguments.addIndexedArgumentValue(0, BridgeRegistry.fullBeanName(provider));
      definition.setAutowireMode(AutowireCapableBeanFactory.AUTOWIRE_CONSTRUCTOR);
      definition.setLazyInit(provider.services().isEmpty() || !inside(provider, packages));
      if (provider.services().isEmpty()) {
        definition.setFactoryMethodName("field");
      } else {
        definition.setFactoryMethodName("bound");
        arguments.addIndexedArgumentValue(1, name);
      }
      registry.registerBeanDefinition(name, definition);
      final var full = BridgeRegistry.fullBeanName(provider);
      if (!full.equals(name)) registry.registerAlias(name, full);
    }
    if (!lines.isEmpty()) LOGGER.log(Level.INFO, () -> "Mapper beans:" + lines);
  }

  /**
   * The name of each of {@code fields}' beans. Where {@code factory} records the application's
   * auto-configuration packages, the fields of classes in them or below are the application's own,
   * named among themselves by {@link BridgeRegistry#beanNames}: after the field as its class writes
   * it where no other of them gives that name, and by its class's binary name where one does. Any
   * other field, as one of a library, takes the name as its class writes it where neither a field
   * of the application nor another such field takes that name, and its binary name where one does,
   * so a library renames none of the application's beans. Where {@code factory} records none, every
   * field is named by {@link BridgeRegistry#beanNames}. Iterates in the order of {@code fields}.
   */
  static Map<BridgeProvider, String> beanNames(final List<BridgeProvider> fields, final Object factory) {
    final var packages = applicationPackages(factory);
    if (packages == null) return BridgeRegistry.beanNames(fields);
    final var own = new ArrayList<BridgeProvider>();
    final var others = new HashMap<String, Integer>();
    for (final var field : fields) {
      if (inside(field, packages)) own.add(field);
      else others.merge(BridgeRegistry.beanName(field), 1, Integer::sum);
    }
    final var named = BridgeRegistry.beanNames(own);
    final var taken = new HashSet<>(named.values());
    final var names = new LinkedHashMap<BridgeProvider, String>();
    for (final var field : fields) {
      final var simple = BridgeRegistry.beanName(field);
      names.put(
        field,
        named.containsKey(field)
          ? named.get(field)
          : others.get(simple) == 1 && !taken.contains(simple)
            ? simple
            : BridgeRegistry.fullBeanName(field)
      );
    }
    return names;
  }

  // The auto-configuration packages factory records, or null where it records none.
  private static List<String> applicationPackages(final Object factory) {
    if (!(factory instanceof BeanFactory beans) || !AutoConfigurationPackages.has(beans)) return null;
    return AutoConfigurationPackages.get(beans);
  }

  // Whether field's class is the application's own: in one of packages or below, or anywhere where
  // packages is null, since then nothing tells a library's field apart.
  private static boolean inside(final BridgeProvider field, final List<String> packages) {
    if (packages == null) return true;
    final var in = field.declaringType().getPackageName();
    return packages.stream().anyMatch(root -> in.equals(root) || in.startsWith(root + "."));
  }

  @Override
  public void postProcessBeanFactory(final ConfigurableListableBeanFactory beanFactory) throws BeansException {
    // Every definition is registered in postProcessBeanDefinitionRegistry.
  }

  /** Contributes nothing: the definitions this registrar registers are what AOT processes. */
  @Override
  public BeanRegistrationAotContribution processAheadOfTime(final RegisteredBean registeredBean) {
    return null;
  }

  /**
   * The value of the {@code @Bridge} field {@code field}, its class's binary name and the field's,
   * {@code shop.OrderMappers.DTO}, read through the provider the processor generated for it; the
   * bean of a field whose rows call no service. The class is loaded through {@code factory}'s bean
   * class loader.
   *
   * @throws IllegalStateException where no provider records the field, or, with {@code
   *     telescope.require-generated} set, where the field has no generated code
   */
  public static Object field(final String field, final ConfigurableListableBeanFactory factory) {
    final var value = providerOf(field, factory).field();
    BridgeRegistry.refuseIfUngenerated(value);
    return value;
  }

  /**
   * The mapper of the {@code @Bridge} field {@code field}, named as {@link #field} names it, bound
   * to the one bean of each of its services in {@code factory}; the bean, named {@code name}, of a
   * field whose rows call a service.
   *
   * @throws IllegalStateException where a service has no bean, or several with none primary, or,
   *     with {@code telescope.require-generated} set, where the field has no generated code
   */
  public static Object bound(final String field, final String name, final ConfigurableListableBeanFactory factory) {
    final var provider = providerOf(field, factory);
    final var mapper = provider.field();
    BridgeRegistry.refuseIfUngenerated(mapper);
    final var services = provider.services();
    final var values = new Object[services.size()];
    for (var i = 0; i < values.length; i++) {
      final var service = services.get(i);
      final var names = factory.getBeanNamesForType(service);
      // getIfUnique answers the primary bean among several, and null where there is none or no
      // primary one.
      final var bean = names.length == 0 ? null : factory.getBeanProvider(service).getIfUnique();
      if (bean == null) {
        final var need = ServiceNeeds.needOf(mapper, service);
        final var row = need == null ? null : need.row();
        final var in = need == null ? null : need.in();
        throw new IllegalStateException(
          mapper instanceof MapChain<?, ?>
            ? names.length == 0
              ? EndpointMappers.chainServiceBeanMissing(name, service.getName(), row, in, false)
              : EndpointMappers.chainServiceBeansAmbiguous(name, service.getName(), row, in, List.of(names))
            : names.length == 0
              ? EndpointMappers.serviceBeanMissing(name, service.getName(), row, in, false)
              : EndpointMappers.serviceBeansAmbiguous(name, service.getName(), row, in, List.of(names))
        );
      }
      values[i] = bean;
    }
    return ServiceNeeds.withServices(mapper, values);
  }

  private static BridgeProvider providerOf(final String field, final ConfigurableListableBeanFactory factory) {
    final var dot = field.lastIndexOf('.');
    final Class<?> declaring;
    try {
      declaring = Class.forName(field.substring(0, dot), false, factory.getBeanClassLoader());
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException("The class of the @Bridge field " + field + " cannot be loaded", e);
    }
    final var provider = BridgeRegistry.field(declaring, field.substring(dot + 1));
    if (provider == null) throw new IllegalStateException(
      "No @Bridge field provider records " + field + "; re-run the @Bridge processor"
    );
    return provider;
  }
}

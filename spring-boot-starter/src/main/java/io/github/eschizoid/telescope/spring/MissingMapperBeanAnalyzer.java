package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.conversion.Updater;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.analyzer.AbstractInjectionFailureAnalyzer;
import org.springframework.core.Ordered;

/**
 * Explains a startup that failed because no bean at all has the type a {@code TwoWayMapper<A, B>},
 * {@code Mapper<A, B>} or {@code EditMapper<A, B>} injection point asks for. The starter registers
 * a bean only for a mapper field marked {@code @Bridge} that telescope-codegen compiled, so a field
 * without the annotation, or a module whose build lost the processor, leaves the injection point
 * with nothing to take; and a {@code @Bridge} field of the pair declared as another of the three
 * types is a bean of that type, which the analysis names, every such field by its binary name.
 *
 * <p>Ordered first, it answers only for a missing bean of these types when the context holds no
 * bean of the injection point's type, its own or an ancestor's, and for any other failure answers
 * nothing, so Spring Boot still reports two beans of the type, or a bean whose qualifier does not
 * match, in its own words.
 */
public final class MissingMapperBeanAnalyzer
  extends AbstractInjectionFailureAnalyzer<NoSuchBeanDefinitionException>
  implements Ordered
{

  private static final Set<Class<?>> MAPPER_TYPES = Set.of(
    TwoWayMapper.class,
    Mapper.class,
    MapChain.class,
    EditMapper.class,
    Updater.class
  );

  private final BeanFactory beanFactory;

  /**
   * Built by Spring Boot's failure analysis with the bean factory of the context that failed.
   *
   * @param beanFactory the failed context's bean factory
   */
  public MissingMapperBeanAnalyzer(final BeanFactory beanFactory) {
    this.beanFactory = beanFactory;
  }

  @Override
  protected FailureAnalysis analyze(
    final Throwable rootFailure,
    final NoSuchBeanDefinitionException cause,
    final String description
  ) {
    if (cause.getClass() != NoSuchBeanDefinitionException.class) return null;
    if (!(beanFactory instanceof ListableBeanFactory beans)) return null;
    final var type = cause.getResolvableType();
    if (type == null || !MAPPER_TYPES.contains(type.resolve())) return null;
    final var source = type.getGeneric(0).resolve();
    final var target = type.getGeneric(1).resolve();
    if (source == null || target == null) return null;
    if (BeanFactoryUtils.beanNamesForTypeIncludingAncestors(beans, type, true, false).length != 0) return null;
    final var asked = mapperName(type.resolve(), source, target);
    final var pair = source.getSimpleName() + " → " + target.getSimpleName();
    final var missing =
      (description != null ? description : "A component") +
      " required a bean of type '" +
      type +
      "' that could not be found.\n\n";
    final var fields = fieldsOfThePair(type.resolve(), source, target);
    if (fields.size() == 1) {
      final var field = fields.keySet().iterator().next();
      final var held = mapperName(field.fieldType(), source, target);
      final var name = BridgeRegistry.fullBeanName(field);
      if (field.chain()) return new FailureAnalysis(
        missing + "The mapper " + name + " converts " + pair + ", and its bean is of type " + held + ".",
        "Inject " + held + ".",
        cause
      );
      return new FailureAnalysis(
        missing + "The @Bridge field " + name + " converts " + pair + ", and its bean is of type " + held + ".",
        "Inject " + held + ", or declare " + name + " as a " + asked + ".",
        cause
      );
    }
    if (fields.size() > 1) {
      final var each = new ArrayList<String>();
      final var held = new HashSet<Class<?>>();
      var shared = false;
      var chains = true;
      for (final var field : fields.entrySet()) {
        each.add(field.getValue() + " (" + mapperName(field.getKey().fieldType(), source, target) + ")");
        shared |= !held.add(field.getKey().fieldType());
        chains &= field.getKey().chain();
      }
      // A field of a chain is declared as its chain's own type, so only the injection can change.
      final var pick = shared
        ? "Inject the type of one of them with @Qualifier and its bean name, as @Qualifier(\"" +
          fields.values().iterator().next() +
          "\")"
        : "Inject the type of one of them";
      return new FailureAnalysis(
        missing +
          (chains ? "The mappers " : "The @Bridge fields ") +
          listed(each) +
          " convert " +
          pair +
          ", and none is a " +
          asked +
          ".",
        pick + (chains ? "." : ", or declare one of them as a " + asked + "."),
        cause
      );
    }
    if (type.resolve() == Mapper.class || type.resolve() == MapChain.class) return new FailureAnalysis(
      missing +
        "telescope registers a bean for each mapper telescope-codegen compiled, and none was registered for " +
        pair +
        ".",
      "Declare the mapper as a static final field initialised by map(" +
        source.getSimpleName() +
        ".class).to(" +
        target.getSimpleName() +
        ".class), or in the older form mark the field holding it with @Bridge, and put telescope-codegen on the" +
        " annotation processor path of the module that compiles it.",
      cause
    );
    if (type.resolve() == Updater.class) return new FailureAnalysis(
      missing +
        "telescope registers a bean for each updater telescope-codegen compiled, and none was registered for " +
        pair +
        ".",
      "Declare the updater as a static final field initialised by apply(" +
        source.getSimpleName() +
        ".class).to(" +
        target.getSimpleName() +
        ".class), and put telescope-codegen on the annotation processor path of the module that compiles it.",
      cause
    );
    return new FailureAnalysis(
      missing +
        "telescope registers a bean for each mapper field marked @Bridge that telescope-codegen compiled, and" +
        " none was registered for " +
        pair +
        ".",
      "Mark the static final field holding the " +
        asked +
        " with @Bridge, and put telescope-codegen on the annotation processor path of the module that compiles" +
        " it.",
      cause
    );
  }

  /**
   * The providers of the {@code @Bridge} fields converting {@code source} to {@code target} that
   * are declared as another mapper type than {@code asked}, by the binary name of the field, each
   * with the name the starter gives its bean.
   */
  private Map<BridgeProvider, String> fieldsOfThePair(
    final Class<?> asked,
    final Class<?> source,
    final Class<?> target
  ) {
    final var loader =
      beanFactory instanceof ConfigurableBeanFactory configurable
        ? configurable.getBeanClassLoader()
        : MissingMapperBeanAnalyzer.class.getClassLoader();
    final var beanNames = TelescopeBridgeFields.beanNames(BridgeRegistry.fields(loader), beanFactory);
    final var found = new ArrayList<BridgeProvider>();
    for (final var provider : beanNames.keySet()) {
      if (provider.sourceType() != source || provider.targetType() != target) continue;
      if (provider.fieldType() != asked) found.add(provider);
    }
    found.sort(Comparator.comparing(BridgeRegistry::fullBeanName));
    final var named = new LinkedHashMap<BridgeProvider, String>();
    for (final var provider : found) named.put(provider, beanNames.get(provider));
    return named;
  }

  /** {@code A}, {@code A and B}, or {@code A, B and C}. */
  private static String listed(final List<String> items) {
    if (items.size() < 3) return String.join(" and ", items);
    return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.getLast();
  }

  private static String mapperName(final Class<?> mapper, final Class<?> source, final Class<?> target) {
    return mapper.getSimpleName() + "<" + source.getSimpleName() + ", " + target.getSimpleName() + ">";
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE;
  }
}

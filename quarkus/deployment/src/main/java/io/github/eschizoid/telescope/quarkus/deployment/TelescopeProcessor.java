package io.github.eschizoid.telescope.quarkus.deployment;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.FromMapProvider;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.ProxyResolver;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRefusalMapper;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeStaleEditMapper;
import io.github.eschizoid.telescope.quarkus.runtime.TelescopeFieldCreator;
import io.github.eschizoid.telescope.quarkus.runtime.TelescopeRequireGenerated;
import io.quarkus.arc.All;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.deployment.BeanRegistrationPhaseBuildItem;
import io.quarkus.arc.deployment.BeanRegistrationPhaseBuildItem.BeanConfiguratorBuildItem;
import io.quarkus.arc.deployment.ObserverRegistrationPhaseBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.processor.BeanResolver;
import io.quarkus.arc.processor.InjectionPointInfo;
import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.Capabilities;
import io.quarkus.deployment.Capability;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.resteasy.reactive.spi.ExceptionMapperBuildItem;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Default;
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Priorities;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.ParameterizedType;
import org.jboss.jandex.Type;

/**
 * The build steps of the telescope Quarkus extension. They register telescope's service providers
 * and the method references they decode, so a native image runs the generated bridges; they
 * register a bean of each {@code @Bridge} field; and, with Quarkus REST, they register the mappers
 * answering telescope's refusals.
 */
class TelescopeProcessor {

  private static final String FEATURE = "telescope";

  private static final DotName MAPPER = DotName.createSimple(TwoWayMapper.class);
  private static final DotName DEFAULT = DotName.createSimple(Default.class);
  private static final DotName ANY = DotName.createSimple(Any.class);
  private static final DotName NAMED = DotName.createSimple(Named.class);
  private static final DotName ALL = DotName.createSimple(All.class);
  private static final DotName LIST = DotName.createSimple(List.class);
  private static final DotName INSTANCE_HANDLE = DotName.createSimple(InstanceHandle.class);
  private static final String REQUIRE_GENERATED_SERVICE = "io.github.eschizoid.telescope.quarkus.require-generated";
  // The types a mapper field holds, which the starter registers a field of as a bean.
  private static final Set<DotName> MAPPER_TYPES = Set.of(
    MAPPER,
    DotName.createSimple(Mapper.class),
    DotName.createSimple(MapChain.class),
    DotName.createSimple(Updater.class)
  );
  // The types a field holding a map(...) or apply(...) chain is declared as.
  private static final Set<DotName> CHAIN_TYPES = Set.of(
    DotName.createSimple(Mapper.class),
    DotName.createSimple(MapChain.class),
    DotName.createSimple(Updater.class)
  );
  // The service ArC fires the startup event in, which builds the startup beans.
  private static final String STARTUP_EVENT = "io.quarkus.arc.startup-event";
  // Every service telescope reads through ServiceLoader: the generated bridges @Bridge fields run
  // on, the generated @FromMap binders, and telescope-jpa's container policy and proxy resolver.
  // A Quarkus native image finds no provider the build does not register.
  private static final List<String> SERVICES = List.of(
    BridgeProvider.class.getName(),
    FromMapProvider.class.getName(),
    ContainerCopy.Policy.class.getName(),
    ProxyResolver.class.getName(),
    "io.github.eschizoid.telescope.internal.ProxyClasses"
  );
  // native-image reads every metadata file under META-INF/native-image on the class path, and
  // nothing else reads this one, so a JVM application carries it unread.
  private static final String LAMBDA_CAPTURING_TYPES =
    "META-INF/native-image/io.github.eschizoid/telescope-quarkus/serialization-config.json";
  // Named rather than loaded, because an application without the persistence API cannot load the
  // exception telescope-jpa refuses a stale edit with.
  private static final String OPTIMISTIC_LOCK = "jakarta.persistence.OptimisticLockException";
  private static final String PERSISTENCE_EXCEPTION = "jakarta.persistence.PersistenceException";
  private static final String STALE_EDIT = "io.github.eschizoid.telescope.jpa.edits.StaleEditException";

  @BuildStep
  FeatureBuildItem feature() {
    return new FeatureBuildItem(FEATURE);
  }

  @BuildStep
  void serviceProviders(
    final BuildProducer<ServiceProviderBuildItem> services,
    final BuildProducer<LambdaCapturingClassBuildItem> lambdas
  ) {
    for (final var service : SERVICES) {
      final var found = ServiceProviderBuildItem.allProvidersFromClassPath(service);
      if (found.providers().isEmpty()) continue;
      services.produce(found);
      // A @Bridge field's mapper checks that the bridge was generated from its rows by reading the
      // method references the rows hold, which needs the declaring class's lambdas serializable.
      if (service.equals(BridgeProvider.class.getName())) for (final var provider : found.providers()) {
        final var declaring = declaringType(provider);
        if (declaring != null) lambdas.produce(new LambdaCapturingClassBuildItem(declaring));
      }
    }
  }

  /**
   * Registers one singleton bean of a mapper or updater field's declared type for every field
   * telescope-codegen compiled into a class of the application's index, and for a field of any
   * other class, as one of a module that carries no index, where an injection point of the
   * application asks for its type by name, with no wildcard or type variable, directly, through
   * {@code Instance} or {@code Provider}, or as the element of an {@code @All List}, with no
   * qualifier but {@code @Named} and the bean's name. The provider a module lists in {@code
   * META-INF/services} is its word that its fields are to be found, so their classes need no index;
   * such a field nothing asks for has no bean, costs nothing at startup and looks up no service,
   * and a point asking for every mapper, as {@code @Any Instance<Mapper<?, ?>>}, finds the
   * application's own alone. The declared type of a field outside the index is read from its class
   * alone, which is not added to the index.
   *
   * <p>Each bean is {@code @Named} as {@link #beanNames} names it. The container builds each
   * through {@link TelescopeFieldCreator}, handed the field's class, the field's name and the
   * bean's. Where the field's rows call a service, the bean is the field's mapper bound to the
   * container's bean of each service, which are kept from removal, and it is built when the
   * application starts, so a missing service fails startup. Any other field's bean is the field's
   * own value, built when something first uses it, so a field nothing injects costs no more than
   * its bean's metadata. Reading what the providers record initialises no declaring class.
   */
  @BuildStep
  void fieldBeans(
    final CombinedIndexBuildItem index,
    final BeanRegistrationPhaseBuildItem registration,
    final BuildProducer<BeanConfiguratorBuildItem> configurators,
    final BuildProducer<UnremovableBeanBuildItem> unremovable
  ) {
    final var points = mapperPoints(registration.getInjectionPoints());
    final var resolver = registration.getBeanProcessor().getBeanDeployment().getBeanResolver();
    final var fields = BridgeRegistry.fields(Thread.currentThread().getContextClassLoader());
    for (final var named : beanNames(fields, index.getIndex()).entrySet()) {
      final var provider = named.getKey();
      final var name = named.getValue();
      final var raw = DotName.createSimple(provider.fieldType());
      final var indexed = index.getIndex().getClassByName(DotName.createSimple(provider.declaringType()));
      if (indexed == null && points.stream().noneMatch(point -> point.type().name().equals(raw))) continue;
      final var type = declaredType(provider, indexed != null ? indexed : ownClass(provider.declaringType()));
      if (indexed == null && !asked(points, resolver, type, name)) continue;
      for (final var service : provider.services()) {
        unremovable.produce(UnremovableBeanBuildItem.beanTypes(DotName.createSimple(service)));
      }
      final var bean = registration
        .getContext()
        .<Object>configure(raw)
        .types(type)
        .named(name)
        .scope(Singleton.class)
        .creator(TelescopeFieldCreator.class)
        .param(TelescopeFieldCreator.DECLARING, provider.declaringType())
        .param(TelescopeFieldCreator.FIELD, provider.fieldName())
        .param(TelescopeFieldCreator.NAME, name);
      if (!provider.services().isEmpty()) bean.startup();
      configurators.produce(new BeanConfiguratorBuildItem(bean));
    }
  }

  /**
   * The name of each of {@code fields}' beans: the fields of classes in {@code index} are named
   * among themselves by {@link BridgeRegistry#beanNames}, after the field as its class writes it,
   * {@code OrderMappers.EDITS}, where no other of them gives that name, and by its class's binary
   * name, {@code shop.OrderMappers.EDITS}, where one does. Any other field takes the name as its
   * class writes it where neither a field of the index nor another field outside it takes that
   * name, and its binary name where one does, so a module the application does not use renames none
   * of the application's beans. Iterates in the order of {@code fields}.
   */
  static Map<BridgeProvider, String> beanNames(final List<BridgeProvider> fields, final IndexView index) {
    final var indexed = new ArrayList<BridgeProvider>();
    final var outside = new HashMap<String, Integer>();
    for (final var field : fields) {
      if (index.getClassByName(DotName.createSimple(field.declaringType())) != null) indexed.add(field);
      else outside.merge(BridgeRegistry.beanName(field), 1, Integer::sum);
    }
    final var own = BridgeRegistry.beanNames(indexed);
    final var taken = new HashSet<>(own.values());
    final var names = new LinkedHashMap<BridgeProvider, String>();
    for (final var field : fields) {
      final var simple = BridgeRegistry.beanName(field);
      names.put(
        field,
        own.containsKey(field)
          ? own.get(field)
          : outside.get(simple) == 1 && !taken.contains(simple)
            ? simple
            : BridgeRegistry.fullBeanName(field)
      );
    }
    return names;
  }

  /** What an injection point asks for: a type and the qualifiers a bean of it must carry. */
  record Ask(Type type, Set<AnnotationInstance> qualifiers) {}

  // What each injection point asks for that names a mapper or updater type with its two type
  // arguments, wildcards and type variables in neither: directly, through Instance or Provider, or
  // as the element of an @All List, whose @All is no qualifier of the bean. A delegate point asks
  // for no bean.
  private static List<Ask> mapperPoints(final Collection<InjectionPointInfo> points) {
    final var found = new ArrayList<Ask>();
    for (final var point : points) {
      if (point.isDelegate()) continue;
      var type = point.getRequiredType();
      var qualifiers = point.getRequiredQualifiers();
      if (type.name().equals(LIST) && type.kind() == Type.Kind.PARAMETERIZED_TYPE && qualified(qualifiers, ALL)) {
        type = type.asParameterizedType().arguments().get(0);
        if (type.name().equals(INSTANCE_HANDLE) && type.kind() == Type.Kind.PARAMETERIZED_TYPE) {
          type = type.asParameterizedType().arguments().get(0);
        }
        final var rest = new HashSet<AnnotationInstance>();
        for (final var qualifier : qualifiers) if (!qualifier.name().equals(ALL)) rest.add(qualifier);
        qualifiers = rest;
      }
      if (type.kind() == Type.Kind.PARAMETERIZED_TYPE && MAPPER_TYPES.contains(type.name()) && named(type)) {
        found.add(new Ask(type, qualifiers));
      }
    }
    return found;
  }

  // Whether qualifiers holds one of the annotation named name.
  private static boolean qualified(final Set<AnnotationInstance> qualifiers, final DotName name) {
    for (final var qualifier : qualifiers) if (qualifier.name().equals(name)) return true;
    return false;
  }

  // Whether type names its classes throughout, with no wildcard and no type variable.
  private static boolean named(final Type type) {
    return switch (type.kind()) {
      case CLASS, PRIMITIVE -> true;
      case ARRAY -> named(type.asArrayType().constituent());
      case PARAMETERIZED_TYPE -> type.asParameterizedType().arguments().stream().allMatch(TelescopeProcessor::named);
      default -> false;
    };
  }

  /**
   * Whether one of {@code points} asks for a bean of {@code type} named {@code name}: the
   * container's rules make {@code type} assignable to the type it asks for, and it requires no
   * qualifier but {@code @Default}, {@code @Any} and {@code @Named} with that name.
   */
  static boolean asked(final List<Ask> points, final BeanResolver resolver, final Type type, final String name) {
    for (final var point : points) {
      if (!resolver.matches(point.type(), type)) continue;
      if (qualifiedFor(point.qualifiers(), name)) return true;
    }
    return false;
  }

  // Whether a bean named name, which carries @Named(name), @Default and @Any, has every one of
  // qualifiers.
  private static boolean qualifiedFor(final Set<AnnotationInstance> qualifiers, final String name) {
    for (final var qualifier : qualifiers) {
      if (qualifier.name().equals(DEFAULT) || qualifier.name().equals(ANY)) continue;
      final var value = qualifier.value();
      if (!qualifier.name().equals(NAMED) || value == null || !value.asString().equals(name)) return false;
    }
    return true;
  }

  // The name a point's @Named asks for where that is its one qualifier but @Default and @Any, else
  // null.
  private static String namedOnly(final Set<AnnotationInstance> qualifiers) {
    String name = null;
    for (final var qualifier : qualifiers) {
      if (qualifier.name().equals(DEFAULT) || qualifier.name().equals(ANY)) continue;
      if (!qualifier.name().equals(NAMED) || qualifier.value() == null) return null;
      name = qualifier.value().asString();
    }
    return name;
  }

  // The field's declared type as declaring records it, or the provider's raw type over its pair
  // where declaring is unknown or holds no such field.
  private static Type declaredType(final BridgeProvider provider, final ClassInfo declaring) {
    final var field = declaring == null ? null : declaring.field(provider.fieldName());
    if (field != null) return field.type();
    return ParameterizedType.create(
      DotName.createSimple(provider.fieldType()),
      new Type[] {
        ClassType.create(DotName.createSimple(provider.sourceType())),
        ClassType.create(DotName.createSimple(provider.targetType())),
      },
      null
    );
  }

  // A class the application's index leaves out, indexed alone from the bytes its own loader holds,
  // or null where they cannot be read.
  private static ClassInfo ownClass(final Class<?> declaring) {
    try {
      return Index.of(declaring).getClassByName(declaring);
    } catch (final IOException unreadable) {
      return null;
    }
  }

  /**
   * With the {@code telescope.require-generated} system property set on the JVM, refuses startup,
   * in a service that runs before the startup event builds the startup beans, for every mapper and
   * updater field of the application's index that has no generated code, as {@link
   * TelescopeRequireGenerated} describes, rather than at the first request that reaches one; it
   * first initialises the classes the processor recorded for the older form. A field of a module
   * the application does not index is refused where its bean is built. Without the property it does
   * nothing. The lambda's body runs in the application and captures nothing.
   */
  @BuildStep
  void requireGenerated(final ServiceRegistrar services) {
    services
      .forService(REQUIRE_GENERATED_SERVICE)
      .before(STARTUP_EVENT)
      .onStart(context -> TelescopeRequireGenerated.atStartup(Thread.currentThread().getContextClassLoader()));
  }

  /**
   * Lists, in {@link TelescopeRequireGenerated#CLASSES}, every class of the application's index
   * that declares a static field typed as a {@code Mapper} or an {@code Updater}, which the startup
   * service works out when the {@code telescope.require-generated} system property is set, and
   * registers them for reflection with their fields, since that service reads the fields. The
   * switch is set at launch, so the build cannot tell whether it is on and lists them always.
   */
  @BuildStep
  void mapperFieldClasses(
    final CombinedIndexBuildItem index,
    final BuildProducer<GeneratedResourceBuildItem> resources,
    final BuildProducer<ReflectiveClassBuildItem> reflective
  ) {
    final var names = new TreeSet<String>();
    for (final var type : index.getIndex().getKnownClasses()) {
      for (final var field : type.fields()) {
        if (Modifier.isStatic(field.flags()) && CHAIN_TYPES.contains(field.type().name())) {
          names.add(type.name().toString());
          break;
        }
      }
    }
    if (names.isEmpty()) return;
    resources.produce(
      new GeneratedResourceBuildItem(
        TelescopeRequireGenerated.CLASSES,
        String.join("\n", names).getBytes(StandardCharsets.UTF_8)
      )
    );
    reflective.produce(
      ReflectiveClassBuildItem.builder(names.toArray(String[]::new))
        .fields()
        .reason("read when telescope.require-generated is set")
        .build()
    );
  }

  /**
   * Registers for reflection, with their fields, the generated bridge holders of the application's
   * index, classes named {@code ...Bridge} with a {@code BRIDGE} field: {@code
   * Telescope.mapperForward} finds a pair's holder by its name and reads that field, which a native
   * image allows only for a registered class, and without it maps the pair by name.
   */
  @BuildStep
  void bridgeHolders(final CombinedIndexBuildItem index, final BuildProducer<ReflectiveClassBuildItem> reflective) {
    final var holders = new ArrayList<String>();
    for (final var type : index.getIndex().getKnownClasses())
      if (type.name().local().endsWith("Bridge") && type.field("BRIDGE") != null) holders.add(type.name().toString());
    if (!holders.isEmpty()) reflective.produce(
      ReflectiveClassBuildItem.builder(holders.toArray(String[]::new))
        .fields()
        .reason("generated bridge holder")
        .build()
    );
  }

  /**
   * Registers for reflection, the class alone and none of its members, each class the startup
   * service initialises by name when the {@code telescope.require-generated} system property is
   * set. The switch is set at launch, so the build cannot tell whether it is on and registers them
   * always.
   */
  @BuildStep
  void recordedClasses(final BuildProducer<ReflectiveClassBuildItem> reflective) {
    final var names = BridgeRegistry.recordedClasses(Thread.currentThread().getContextClassLoader());
    if (names.isEmpty()) return;
    reflective.produce(
      ReflectiveClassBuildItem.builder(names)
        .constructors(false)
        .methods(false)
        .fields(false)
        .reason("initialised by name when telescope.require-generated is set")
        .build()
    );
  }

  /**
   * Fails the build, in place of the container's own report, when an injection point asks for a
   * {@code TwoWayMapper}, {@code Mapper} or {@code Updater} of a pair and no bean has a type the
   * container's own rules make assignable to it, wildcards included, saying why: the extension
   * registers a bean only for a mapper or updater field that telescope-codegen compiled, of the
   * field's own type, so it names every such field of the pair declared as another of the mapper
   * types, by binary name. It runs once every bean, the synthetic field beans included, is
   * registered, and before the container resolves injection points, since it is among the producers
   * of a build item the container's validation consumes; that resolution fails on the first
   * unsatisfied point with no word of {@code @Bridge}. A point naming a bean with {@code @Named}
   * and no other qualifier, where the beans of its type, or the mapper fields of its pair and type
   * outside the index, have other names, is refused naming them. Any other point a bean of an
   * assignable type exists for is left to the container, whatever its qualifiers.
   */
  @BuildStep
  void missingMapperBeans(
    final CombinedIndexBuildItem index,
    final BeanDiscoveryFinishedBuildItem discovered,
    final ObserverRegistrationPhaseBuildItem registered,
    final BuildProducer<UnremovableBeanBuildItem> beforeValidation
  ) {
    final var resolver = discovered.getBeanResolver();
    final var missing = new ArrayList<String>();
    List<BridgeProvider> providers = null;
    Map<BridgeProvider, String> beanNames = null;
    for (final var point : discovered.getInjectionPoints()) {
      if (point.isDelegate() || point.isProgrammaticLookup()) continue;
      final var type = point.getRequiredType();
      if (type.kind() != Type.Kind.PARAMETERIZED_TYPE || !MAPPER_TYPES.contains(type.name())) continue;
      final var arguments = type.asParameterizedType().arguments();
      if (arguments.size() != 2) continue;
      final var typed = discovered
        .getBeans()
        .stream()
        .filter(bean ->
          bean
            .getTypes()
            .stream()
            .anyMatch(beanType -> resolver.matches(type, beanType))
        )
        .toList();
      final var wanted = namedOnly(point.getRequiredQualifiers());
      if (!typed.isEmpty() && (wanted == null || typed.stream().anyMatch(bean -> wanted.equals(bean.getName())))) {
        continue;
      }
      final var source = simpleName(arguments.get(0).name());
      final var target = simpleName(arguments.get(1).name());
      final var asked = simpleName(type.name()) + "<" + source + ", " + target + ">";
      if (providers == null) {
        providers = BridgeRegistry.fields(Thread.currentThread().getContextClassLoader());
        // The names fieldBeans gives the beans, over the same fields.
        beanNames = beanNames(providers, index.getIndex());
      }
      if (wanted != null) {
        final var others = new TreeSet<String>();
        for (final var bean : typed) if (bean.getName() != null) others.add(bean.getName());
        for (final var provider : providers) {
          if (
            provider.fieldType().getName().equals(type.name().toString()) &&
            provider.sourceType().getName().equals(arguments.get(0).name().toString()) &&
            provider.targetType().getName().equals(arguments.get(1).name().toString()) &&
            index.getIndex().getClassByName(DotName.createSimple(provider.declaringType())) == null
          ) others.add(beanNames.get(provider));
        }
        others.remove(wanted);
        if (!others.isEmpty()) {
          missing.add(
            "No bean of type " +
              asked +
              " named " +
              wanted +
              " for " +
              point.getTargetInfo() +
              (others.size() == 1
                ? ": the bean of that type is named " +
                  others.first() +
                  ". Inject it with @Named(\"" +
                  others.first() +
                  "\")."
                : ": the beans of that type are named " +
                  listed(new ArrayList<>(others)) +
                  ". Inject one of them with @Named and its name.")
          );
          continue;
        }
        if (!typed.isEmpty()) continue;
      }
      final var names = new ArrayList<String>();
      final var named = new ArrayList<String>();
      final var held = new ArrayList<String>();
      var shared = false;
      var chain = false;
      var chains = true;
      for (final var each : fieldsOfAnotherType(
        providers,
        type.name(),
        arguments.get(0).name(),
        arguments.get(1).name()
      )) {
        names.add(BridgeRegistry.fullBeanName(each));
        named.add(beanNames.get(each));
        chain = each.chain();
        chains &= each.chain();
        final var fieldType = each.fieldType().getSimpleName() + "<" + source + ", " + target + ">";
        shared |= held.contains(fieldType);
        held.add(fieldType);
      }
      if (names.size() == 1 && chain) {
        missing.add(
          "No bean of type " +
            asked +
            " for " +
            point.getTargetInfo() +
            ": the mapper " +
            names.getFirst() +
            " converts " +
            source +
            " → " +
            target +
            ", and its bean is of type " +
            held.getFirst() +
            ". Inject " +
            held.getFirst() +
            "."
        );
        continue;
      }
      if (names.size() == 1) {
        missing.add(
          "No bean of type " +
            asked +
            " for " +
            point.getTargetInfo() +
            ": the @Bridge field " +
            names.getFirst() +
            " converts " +
            source +
            " → " +
            target +
            ", and its bean is of type " +
            held.getFirst() +
            ". Inject " +
            held.getFirst() +
            ", or declare " +
            names.getFirst() +
            " as a " +
            asked +
            "."
        );
        continue;
      }
      if (names.size() > 1) {
        final var each = new ArrayList<String>();
        for (var i = 0; i < names.size(); i++) each.add(named.get(i) + " (" + held.get(i) + ")");
        // A field of a chain is declared as its chain's own type, so only the injection can change.
        final var pick = shared
          ? "Inject the type of one of them with @Named and its bean name, as @Named(\"" + named.getFirst() + "\")"
          : "Inject the type of one of them";
        missing.add(
          "No bean of type " +
            asked +
            " for " +
            point.getTargetInfo() +
            (chains ? ": the mappers " : ": the @Bridge fields ") +
            listed(each) +
            " convert " +
            source +
            " → " +
            target +
            ", and none is a " +
            asked +
            ". " +
            pick +
            (chains ? "." : ", or declare one of them as a " + asked + ".")
        );
        continue;
      }
      if (type.name().equals(DotName.createSimple(Updater.class))) {
        missing.add(
          "No bean of type " +
            asked +
            " for " +
            point.getTargetInfo() +
            ": telescope registers a bean for each updater telescope-codegen compiled, and none was registered for " +
            source +
            " → " +
            target +
            ". Declare the updater as a static final field initialised by apply(" +
            source +
            ".class).to(" +
            target +
            ".class), and put telescope-codegen on the annotation processor path of the module that compiles it."
        );
        continue;
      }
      final var forward =
        type.name().equals(DotName.createSimple(Mapper.class)) ||
        type.name().equals(DotName.createSimple(MapChain.class));
      if (forward) {
        missing.add(
          "No bean of type " +
            asked +
            " for " +
            point.getTargetInfo() +
            ": telescope registers a bean for each mapper telescope-codegen compiled, and none was registered for " +
            source +
            " → " +
            target +
            ". Declare the mapper as a static final field initialised by map(" +
            source +
            ".class).to(" +
            target +
            ".class), or in the older form mark the field holding it with @Bridge, and put telescope-codegen on" +
            " the annotation processor path of the module that compiles it."
        );
        continue;
      }
      missing.add(
        "No bean of type " +
          asked +
          " for " +
          point.getTargetInfo() +
          ": telescope registers a bean for each mapper field marked @Bridge that telescope-codegen compiled, and" +
          " none was registered for " +
          source +
          " → " +
          target +
          ". Mark the static final field holding it with @Bridge, and put telescope-codegen on the annotation" +
          " processor path of the module that compiles it."
      );
    }
    if (!missing.isEmpty()) throw new DeploymentException(String.join("\n", missing));
  }

  /**
   * The {@code @Bridge} fields among {@code providers} converting {@code source} to {@code target}
   * that are declared as another mapper type than {@code asked}, sorted by the binary name of the
   * field.
   */
  static List<BridgeProvider> fieldsOfAnotherType(
    final List<BridgeProvider> providers,
    final DotName asked,
    final DotName source,
    final DotName target
  ) {
    final var found = new ArrayList<BridgeProvider>();
    for (final var provider : providers) {
      if (!provider.sourceType().getName().equals(source.toString())) continue;
      if (!provider.targetType().getName().equals(target.toString())) continue;
      if (!provider.fieldType().getName().equals(asked.toString())) found.add(provider);
    }
    found.sort(Comparator.comparing(BridgeRegistry::fullBeanName));
    return found;
  }

  /** {@code A}, {@code A and B}, or {@code A, B and C}. */
  private static String listed(final List<String> items) {
    if (items.size() < 3) return String.join(" and ", items);
    return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.getLast();
  }

  /** The simple name of {@code name}, a nested class's own name without its enclosing class. */
  private static String simpleName(final DotName name) {
    final var local = name.withoutPackagePrefix();
    return local.substring(local.lastIndexOf('$') + 1);
  }

  // A stale edit telescope-jpa refuses is answered with 409 where the application has Quarkus REST
  // and the persistence API, and declares no mapper of its own that would answer it.
  @BuildStep
  void staleEdits(
    final Capabilities capabilities,
    final CombinedIndexBuildItem index,
    final BuildProducer<ExceptionMapperBuildItem> mappers
  ) {
    if (!capabilities.isPresent(Capability.REST)) return;
    if (!QuarkusClassLoader.isClassPresentAtRuntime(OPTIMISTIC_LOCK)) return;
    if (StaleEditMappers.declared(index.getIndex(), StaleEditMappers.COVERING)) return;
    mappers.produce(
      new ExceptionMapperBuildItem(TelescopeStaleEditMapper.class.getName(), STALE_EDIT, Priorities.USER, false)
    );
  }

  // A value telescope refuses, by a row's function or as a reference naming no entity, answers 422,
  // and a write Hibernate refuses for breaking a unique constraint telescope-jpa places on one
  // property answers 409, at every endpoint of an application with Quarkus REST. One mapper answers
  // both, finding the refusal among the causes of what reaches the resource, and throwing on
  // anything it cannot place. Quarkus REST takes the mapper of the closest type whatever its
  // priority, so the mapper is registered for each type only where the application declares no
  // mapper for it or any class it extends: the refusal itself, and the persistence API's base
  // exception, which Hibernate's refusal reaches a resource wrapped in, at a flush and at a commit
  // alike. A closer mapper the application declares, such as one for a subclass of the refusal,
  // answers in its place.
  @BuildStep
  void refusals(
    final Capabilities capabilities,
    final CombinedIndexBuildItem index,
    final BuildProducer<ExceptionMapperBuildItem> mappers
  ) {
    if (!capabilities.isPresent(Capability.REST)) return;
    final var answered = new ArrayList<String>();
    if (!StaleEditMappers.declared(index.getIndex(), StaleEditMappers.REFUSED_VALUE)) {
      answered.add(RefusedValueException.class.getName());
    }
    if (
      QuarkusClassLoader.isClassPresentAtRuntime(PERSISTENCE_EXCEPTION) &&
      !StaleEditMappers.declared(index.getIndex(), StaleEditMappers.PERSISTENCE)
    ) answered.add(PERSISTENCE_EXCEPTION);
    for (final var exception : answered) {
      mappers.produce(
        new ExceptionMapperBuildItem(TelescopeRefusalMapper.class.getName(), exception, Priorities.USER, false)
      );
    }
  }

  // A lambda written in a static initializer has no declaring method a lambda descriptor can name,
  // and a @Bridge field's rows are written in one, so each class is registered whole, as a lambda
  // capturing type, which registers the lambdas of every method and initializer it declares.
  // native-image reads a serialization file of this form only when it holds both a types and a
  // lambdaCapturingTypes array.
  @BuildStep
  void lambdaCapturingTypes(
    final List<LambdaCapturingClassBuildItem> classes,
    final BuildProducer<GeneratedResourceBuildItem> resources
  ) {
    if (classes.isEmpty()) return;
    final var names = new TreeSet<String>();
    for (final var type : classes) names.add(type.className());
    final var json = new StringBuilder("{\n  \"types\": [],\n  \"lambdaCapturingTypes\": [");
    var first = true;
    for (final var name : names) {
      json.append(first ? "\n" : ",\n").append("    { \"name\": \"").append(name).append("\" }");
      first = false;
    }
    json.append("\n  ]\n}\n");
    resources.produce(
      new GeneratedResourceBuildItem(LAMBDA_CAPTURING_TYPES, json.toString().getBytes(StandardCharsets.UTF_8))
    );
  }

  // The class whose @Bridge field declared the provider's bridge, or null for a bridge a class
  // declared. A generated provider is a plain class whose methods return class literals, so making
  // one at build time runs no application code; a hand-written provider's constructor does run
  // here, in the build. A provider that cannot be made registers no lambdas, and a native image
  // then refuses the first of its rows it reads, naming the class.
  private static String declaringType(final String provider) {
    try {
      final var made = Class.forName(provider, false, Thread.currentThread().getContextClassLoader())
        .getDeclaredConstructor()
        .newInstance();
      final var declaring = made instanceof BridgeProvider bridge ? bridge.declaringType() : null;
      return declaring == null ? null : declaring.getName();
    } catch (final ReflectiveOperationException | LinkageError unreadable) {
      return null;
    }
  }
}

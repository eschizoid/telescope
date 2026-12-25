package io.github.eschizoid.telescope.quarkus.deployment;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.FromMapProvider;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.ProxyResolver;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRefusalMapper;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeStaleEditMapper;
import io.github.eschizoid.telescope.quarkus.runtime.TelescopeFieldCreator;
import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.deployment.ObserverRegistrationPhaseBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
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
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Priorities;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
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
  private static final String REQUIRE_GENERATED_SERVICE = "io.github.eschizoid.telescope.quarkus.require-generated";
  // The types a mapper field holds, which the starter registers a field of as a bean.
  private static final Set<DotName> MAPPER_TYPES = Set.of(
    MAPPER,
    DotName.createSimple(Mapper.class),
    DotName.createSimple(MapChain.class),
    DotName.createSimple(EditMapper.class),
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
   * Registers, for every {@code @Bridge} field of a class in the application's index, one singleton
   * bean of the field's declared type, {@code @Named} after the field as its class writes it,
   * {@code OrderMappers.EDITS}, where no other such field gives that name, and by its class's
   * binary name, {@code shop.OrderMappers.EDITS}, where one does. The container builds each through
   * {@link TelescopeFieldCreator}, handed the field's class, the field's name and the bean's. Where
   * the field's rows call a service, the bean is the field's mapper bound to the container's bean
   * of each service, which are kept from removal, and it is built when the application starts, so a
   * missing service fails startup. Any other field's bean is the field's own value, built when
   * something first uses it, so a field nothing injects costs no more than its bean's metadata. The
   * fields are read from the providers the {@code @Bridge} processor generated; reading what they
   * record initialises no declaring class.
   */
  @BuildStep
  void fieldBeans(
    final CombinedIndexBuildItem index,
    final BuildProducer<SyntheticBeanBuildItem> synthetic,
    final BuildProducer<UnremovableBeanBuildItem> unremovable
  ) {
    // A field of a class outside the application's index belongs to no bean archive the application
    // builds, so it registers no bean.
    final var fields = new ArrayList<BridgeProvider>();
    for (final var provider : BridgeRegistry.fields(Thread.currentThread().getContextClassLoader()))
      if (index.getIndex().getClassByName(DotName.createSimple(provider.declaringType())) != null) fields.add(provider);
    for (final var named : BridgeRegistry.beanNames(fields).entrySet()) {
      final var provider = named.getKey();
      final var name = named.getValue();
      final var indexed = index.getIndex().getClassByName(DotName.createSimple(provider.declaringType()));
      final var raw = DotName.createSimple(provider.fieldType());
      final var field = indexed.field(provider.fieldName());
      final Type type =
        field != null
          ? field.type()
          : ParameterizedType.create(
              raw,
              new Type[] {
                ClassType.create(DotName.createSimple(provider.sourceType())),
                ClassType.create(DotName.createSimple(provider.targetType())),
              },
              null
            );
      for (final var service : provider.services()) {
        unremovable.produce(UnremovableBeanBuildItem.beanTypes(DotName.createSimple(service)));
      }
      final var bean = SyntheticBeanBuildItem.configure(raw)
        .types(type)
        .named(name)
        .scope(Singleton.class)
        .creator(TelescopeFieldCreator.class)
        .param(TelescopeFieldCreator.DECLARING, provider.declaringType())
        .param(TelescopeFieldCreator.FIELD, provider.fieldName())
        .param(TelescopeFieldCreator.NAME, name);
      if (!provider.services().isEmpty()) bean.startup();
      synthetic.produce(bean.done());
    }
  }

  /**
   * With the {@code telescope.require-generated} system property set on the JVM, initialises the
   * classes the processor recorded and the class each registered provider declares its field in, in
   * a service that runs before the startup event builds the startup beans, so a field there that
   * would run on the runtime path fails startup naming it, rather than the first request that
   * reaches it. A class the processor never ran on is not among them and is refused when it is
   * first initialised. Without the property it does nothing. The lambda's body runs in the
   * application and captures nothing.
   */
  @BuildStep
  void requireGenerated(final ServiceRegistrar services) {
    services
      .forService(REQUIRE_GENERATED_SERVICE)
      .before(STARTUP_EVENT)
      .onStart(context -> BridgeRegistry.initialiseRecorded(Thread.currentThread().getContextClassLoader()));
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
   * {@code TwoWayMapper}, {@code Mapper} or {@code EditMapper} of a pair and no bean has a type the
   * container's own rules make assignable to it, wildcards included, saying why: the extension
   * registers a bean only for a mapper or updater field that telescope-codegen compiled in a class
   * of the application's index, of the field's own type, so it names a field of the pair in a class
   * it does not index, and every such {@code @Bridge} field of the pair declared as another of the
   * three types, by binary name. It runs once every bean, the synthetic field beans included, is
   * registered, and before the container resolves injection points, since it is among the producers
   * of a build item the container's validation consumes; that resolution fails on the first
   * unsatisfied point with no word of {@code @Bridge}. A point a bean of an assignable type exists
   * for is left to the container, whatever its qualifiers.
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
      if (
        discovered
          .getBeans()
          .stream()
          .anyMatch(bean ->
            bean
              .getTypes()
              .stream()
              .anyMatch(beanType -> resolver.matches(type, beanType))
          )
      ) continue;
      final var source = simpleName(arguments.get(0).name());
      final var target = simpleName(arguments.get(1).name());
      final var asked = simpleName(type.name()) + "<" + source + ", " + target + ">";
      if (providers == null) {
        providers = BridgeRegistry.fields(Thread.currentThread().getContextClassLoader());
        // The names fieldBeans gives the beans, over the same fields.
        final var indexed = new ArrayList<BridgeProvider>();
        for (final var provider : providers) {
          if (index.getIndex().getClassByName(DotName.createSimple(provider.declaringType())) != null) {
            indexed.add(provider);
          }
        }
        beanNames = BridgeRegistry.beanNames(indexed);
      }
      final var names = new ArrayList<String>();
      final var named = new ArrayList<String>();
      final var held = new ArrayList<String>();
      var shared = false;
      var chain = false;
      for (final var each : fieldsOfAnotherType(
        providers,
        index.getIndex(),
        type.name(),
        arguments.get(0).name(),
        arguments.get(1).name()
      )) {
        names.add(BridgeRegistry.fullBeanName(each));
        named.add(beanNames.get(each));
        chain = each.chain();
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
        missing.add(
          "No bean of type " +
            asked +
            " for " +
            point.getTargetInfo() +
            ": the @Bridge fields " +
            listed(each) +
            " convert " +
            source +
            " → " +
            target +
            ", and none is a " +
            asked +
            ". " +
            (shared
              ? "Inject the type of one of them with @Named and its bean name, as @Named(\"" +
                named.getFirst() +
                "\"), or"
              : "Inject the type of one of them, or") +
            " declare one of them as a " +
            asked +
            "."
        );
        continue;
      }
      final var unindexed = unindexedFields(
        providers,
        index.getIndex(),
        arguments.get(0).name(),
        arguments.get(1).name()
      );
      if (!unindexed.isEmpty()) {
        missing.add(
          "No bean of type " +
            asked +
            " for " +
            point.getTargetInfo() +
            ": " +
            listed(unindexed) +
            (unindexed.size() == 1 ? " converts " : " convert ") +
            source +
            " → " +
            target +
            ", in a class the application does not index, and telescope registers a bean only for a field of a" +
            " class it indexes. Index the module holding it, as with quarkus.index-dependency, or give it a" +
            " META-INF/beans.xml."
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
   * The fields among {@code providers} converting {@code source} to {@code target} whose class is
   * outside {@code index}, by the binary name of the field: a field of such a class, as one of a
   * module that carries no index, registers no bean.
   */
  static List<String> unindexedFields(
    final List<BridgeProvider> providers,
    final IndexView index,
    final DotName source,
    final DotName target
  ) {
    final var unindexed = new ArrayList<String>();
    for (final var provider : providers) {
      if (
        provider.sourceType().getName().equals(source.toString()) &&
        provider.targetType().getName().equals(target.toString()) &&
        index.getClassByName(DotName.createSimple(provider.declaringType())) == null
      ) unindexed.add(BridgeRegistry.fullBeanName(provider));
    }
    unindexed.sort(null);
    return unindexed;
  }

  /**
   * The {@code @Bridge} fields among {@code providers} converting {@code source} to {@code target}
   * that are declared as another mapper type than {@code asked}, by the binary name of the field.
   * Only a field of a class in {@code index} counts, since only such a field is registered as a
   * bean.
   */
  static List<BridgeProvider> fieldsOfAnotherType(
    final List<BridgeProvider> providers,
    final IndexView index,
    final DotName asked,
    final DotName source,
    final DotName target
  ) {
    final var found = new ArrayList<BridgeProvider>();
    for (final var provider : providers) {
      if (!provider.sourceType().getName().equals(source.toString())) continue;
      if (!provider.targetType().getName().equals(target.toString())) continue;
      if (provider.fieldType().getName().equals(asked.toString())) continue;
      if (index.getClassByName(DotName.createSimple(provider.declaringType())) != null) found.add(provider);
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

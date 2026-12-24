package io.github.eschizoid.telescope.quarkus.deployment;

import io.github.eschizoid.telescope.MapChain;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.FromMapProvider;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.ProxyResolver;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.quarkus.TelescopeMapperRegistry;
import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.github.eschizoid.telescope.quarkus.rest.runtime.MappedEndpoint;
import io.github.eschizoid.telescope.quarkus.rest.runtime.MappedInTransaction;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRefusalMapper;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRequestBodyReader;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeResponseFilter;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeRestEndpoints;
import io.github.eschizoid.telescope.quarkus.rest.runtime.TelescopeStaleEditMapper;
import io.github.eschizoid.telescope.quarkus.runtime.TelescopeFieldCreator;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.AnnotationsTransformerBuildItem;
import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.deployment.ExcludedTypeBuildItem;
import io.quarkus.arc.deployment.ObserverRegistrationPhaseBuildItem;
import io.quarkus.arc.deployment.SyntheticBeanBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.processor.BuiltinScope;
import io.quarkus.arc.runtime.BeanContainer;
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
import io.quarkus.deployment.builditem.nativeimage.ReflectiveHierarchyBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.resteasy.reactive.spi.ContainerResponseFilterBuildItem;
import io.quarkus.resteasy.reactive.spi.ExceptionMapperBuildItem;
import io.quarkus.resteasy.reactive.spi.MessageBodyReaderBuildItem;
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.RuntimeType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jboss.jandex.AnnotationTransformation;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.ClassType;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.ParameterizedType;
import org.jboss.jandex.Type;

/**
 * The build steps of the telescope Quarkus extension. They register telescope's service providers
 * and the method references they decode, so a native image runs the generated bridges; they
 * register a bean of each {@code @Bridge} field; and they find every mapped request and response
 * body of Quarkus REST in the application's index, refuse a misconfigured one with the method
 * named, register the response filter and the body reader for them, register every type a body is
 * read or written as for reflection, and hand the bodies to the runtime, which resolves their
 * mappers at startup. In an application holding telescope-jackson and the Quarkus Jackson
 * extension, they also install telescope-jackson's module in the {@code JsonMapper} Quarkus builds.
 */
class TelescopeProcessor {

  private static final String FEATURE = "telescope";

  private static final DotName MAPPER = DotName.createSimple(Mapper.class);
  private static final String REQUIRE_GENERATED_SERVICE = "io.github.eschizoid.telescope.quarkus.require-generated";
  // The types a mapper field holds, which the starter registers a field of as a bean.
  private static final Set<DotName> MAPPER_TYPES = Set.of(
    MAPPER,
    DotName.createSimple(ForwardMapper.class),
    DotName.createSimple(MapChain.class),
    DotName.createSimple(EditMapper.class)
  );
  // Named rather than loaded, because the class links against Hibernate Validator, which an
  // application that validates nothing does not have.
  private static final String WIRE_VALIDATION = "io.github.eschizoid.telescope.quarkus.rest.runtime.WireValidation";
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
  private static final String MAPPING_INSIDE_TRANSACTION =
    "io.github.eschizoid.telescope.quarkus.rest.runtime.MappingInsideTransaction";
  private static final String ENTITY_MANAGER_FLUSH =
    "io.github.eschizoid.telescope.quarkus.rest.runtime.EntityManagerFlush";
  private static final String OPTIMISTIC_LOCK = "jakarta.persistence.OptimisticLockException";
  private static final String PERSISTENCE_EXCEPTION = "jakarta.persistence.PersistenceException";
  private static final String STALE_EDIT = "io.github.eschizoid.telescope.jpa.edits.StaleEditException";
  // Named rather than loaded, because an application without telescope-jackson or the Quarkus
  // Jackson extension cannot load them.
  private static final String TELESCOPE_MODULE = "io.github.eschizoid.telescope.jackson.TelescopeModule";
  private static final String JSON_MAPPER_CUSTOMIZER =
    "io.github.eschizoid.telescope.quarkus.jackson.runtime.TelescopeJsonMapperCustomizer";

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
      .before(TelescopeRestEndpoints.STARTUP_EVENT)
      .onStart(context -> BridgeRegistry.initialiseRecorded(Thread.currentThread().getContextClassLoader()));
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
   * {@code Mapper}, {@code ForwardMapper} or {@code EditMapper} of a pair and no bean has a type
   * the container's own rules make assignable to it, wildcards included, saying why: the extension
   * registers a bean only for a mapper field marked {@code @Bridge} that telescope-codegen compiled
   * in a class of the application's index, of the field's own type, so it names every such
   * {@code @Bridge} field of the pair declared as another of the three types, by binary name. It
   * runs once every bean, the synthetic field beans included, is registered, and before the
   * container resolves injection points, since it is among the producers of a build item the
   * container's validation consumes; that resolution fails on the first unsatisfied point with no
   * word of {@code @Bridge}. A point a bean of an assignable type exists for is left to the
   * container, whatever its qualifiers.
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
      final var forward =
        type.name().equals(DotName.createSimple(ForwardMapper.class)) ||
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

  @BuildStep
  MappedBodiesBuildItem bodies(final CombinedIndexBuildItem index, final Capabilities capabilities) {
    if (!capabilities.isPresent(Capability.REST)) return new MappedBodiesBuildItem(List.of());
    return new MappedBodiesBuildItem(
      MappedBodies.scan(index.getIndex(), capabilities.isPresent(Capability.HIBERNATE_VALIDATOR))
    );
  }

  // A class that declares an observer method is a bean wherever its index is read, and
  // TelescopeRestEndpoints observes the startup event, where it fails startup when no bodies were
  // handed over. An application with no mapped bodies hands none over, so the class is left out.
  @BuildStep
  void endpointsBean(final MappedBodiesBuildItem bodies, final BuildProducer<ExcludedTypeBuildItem> excluded) {
    if (bodies.bodies().isEmpty()) excluded.produce(new ExcludedTypeBuildItem(TelescopeRestEndpoints.class.getName()));
  }

  @BuildStep
  void register(
    final MappedBodiesBuildItem bodies,
    final CombinedIndexBuildItem index,
    final BuildProducer<AdditionalBeanBuildItem> beans,
    final BuildProducer<UnremovableBeanBuildItem> unremovable,
    final BuildProducer<ContainerResponseFilterBuildItem> filters,
    final BuildProducer<MessageBodyReaderBuildItem> readers,
    final BuildProducer<ReflectiveHierarchyBuildItem> reflection,
    final BuildProducer<ReflectiveClassBuildItem> holders
  ) {
    if (bodies.bodies().isEmpty()) return;
    final var classes = new ArrayList<String>();
    classes.add(TelescopeRestEndpoints.class.getName());
    if (bodies.hasResponses()) classes.add(TelescopeResponseFilter.class.getName());
    if (bodies.hasRequests()) classes.add(TelescopeRequestBodyReader.class.getName());
    if (bodies.bodies().stream().anyMatch(MappedBody::validated)) classes.add(WIRE_VALIDATION);
    beans.produce(
      AdditionalBeanBuildItem.builder()
        .addBeanClasses(classes)
        .setDefaultScope(BuiltinScope.SINGLETON.getName())
        .setUnremovable()
        .build()
    );
    // The registry is looked up at startup, never injected, so the container would otherwise remove
    // it as unused.
    unremovable.produce(UnremovableBeanBuildItem.beanTypes(DotName.createSimple(TelescopeMapperRegistry.class)));
    if (bodies.hasResponses()) filters.produce(
      new ContainerResponseFilterBuildItem.Builder(TelescopeResponseFilter.class.getName())
        .setNameBindingNames(Set.of(TelescopeResponse.class.getName()))
        .setRegisterAsBean(false)
        .build()
    );
    // Ahead of every reader of the default priority, so a mapped body is read here; every other
    // body is declined and reaches the reader Quarkus REST would have chosen.
    if (bodies.hasRequests()) readers.produce(
      new MessageBodyReaderBuildItem.Builder(TelescopeRequestBodyReader.class.getName(), Object.class.getName())
        .setBuiltin(false)
        .setPriority(Priorities.USER - 1000)
        .setRuntimeType(RuntimeType.SERVER)
        .build()
    );
    for (final var type : wireTypes(bodies.bodies()))
      reflection.produce(ReflectiveHierarchyBuildItem.builder(type).index(index.getIndex()).source(FEATURE).build());
    final var found = bridgeHolders(bodies.bodies());
    if (!found.isEmpty()) holders.produce(
      ReflectiveClassBuildItem.builder(found.toArray(String[]::new)).fields().build()
    );
  }

  // A mapped response is mapped inside the transaction of the method that returned it, by an
  // interceptor bound to every resource class that routes a mapped method; the interceptor maps
  // only the method the request is handled by. It needs the transaction manager and the resolved
  // mappings, so it is registered only where the application has transactions and mapped responses,
  // and the flush before mapping only where it has Hibernate ORM. An interceptor is a bean wherever
  // the extension's index is read, so elsewhere it is excluded.
  @BuildStep
  void mapInsideTransactions(
    final MappedBodiesBuildItem bodies,
    final Capabilities capabilities,
    final BuildProducer<AdditionalBeanBuildItem> beans,
    final BuildProducer<AnnotationsTransformerBuildItem> transformers,
    final BuildProducer<ExcludedTypeBuildItem> excluded
  ) {
    if (!bodies.hasResponses() || !capabilities.isPresent(Capability.TRANSACTIONS)) {
      excluded.produce(new ExcludedTypeBuildItem(MAPPING_INSIDE_TRANSACTION));
      return;
    }
    final var classes = new ArrayList<String>(List.of(MappedInTransaction.class.getName(), MAPPING_INSIDE_TRANSACTION));
    if (capabilities.isPresent(Capability.HIBERNATE_ORM)) classes.add(ENTITY_MANAGER_FLUSH);
    beans.produce(AdditionalBeanBuildItem.builder().addBeanClasses(classes).setUnremovable().build());
    final var routing = new TreeSet<String>();
    for (final var body : bodies.bodies())
      if (!body.request()) for (final var methodId : body.methodIds())
        routing.add(methodId.substring(0, methodId.indexOf('#')));
    transformers.produce(
      new AnnotationsTransformerBuildItem(
        AnnotationTransformation.forClasses()
          .whenClass(type -> routing.contains(type.name().toString()))
          .transform(context -> context.add(MappedInTransaction.class))
      )
    );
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

  // A service hands the bodies to the runtime, and the startup event resolves their mappers. A
  // service waits only for the services it requires, not for the build steps before it, so it may
  // run before the beans the container initialises at run time, such as Vert.x, exist; the startup
  // event waits for them, and a mapper may be bound to a service built from one. This service
  // requires the bean container and runs before the startup event, so the bodies are in place when
  // it fires, and the HTTP server takes no request until it has. The lambda's body runs in the
  // application, so it names only runtime classes, and what it captures is rebuilt there from
  // constants.
  @BuildStep
  void install(
    final MappedBodiesBuildItem bodies,
    final CombinedIndexBuildItem index,
    final BeanDiscoveryFinishedBuildItem discovery,
    final ServiceRegistrar services
  ) {
    if (bodies.bodies().isEmpty()) return;
    final var endpoints = new ArrayList<MappedEndpoint>();
    for (final var body : bodies.bodies())
      for (final var methodId : body.methodIds())
        endpoints.add(
          new MappedEndpoint(
            methodId,
            body.where(),
            MappedBodies.httpMethods(index.getIndex(), body.method()),
            MappedBodies.paths(index.getIndex(), routing(index, methodId), body.method()),
            routing(index, methodId).simpleName() + "#" + body.method().name(),
            body.parameter(),
            body.annotation(),
            body.request(),
            body.shape(),
            load(body.source()),
            load(body.target()),
            body.holder(),
            body.required(),
            body.validated(),
            body.validationPath()
          )
        );
    final var found = List.copyOf(endpoints);
    final var producers = mapperProducers(discovery);
    services
      .forService(TelescopeRestEndpoints.HAND_OVER)
      .before(TelescopeRestEndpoints.STARTUP_EVENT)
      .require(BeanContainer.class)
      .onStart((context, container) -> container.beanInstance(TelescopeRestEndpoints.class).found(found, producers));
  }

  // The producer of each Mapper bean with no name, as ProducerClass#member, by the bean's
  // identifier: the startup block names a Mapper bean of the application's own by it.
  private static Map<String, String> mapperProducers(final BeanDiscoveryFinishedBuildItem discovery) {
    final var producers = new TreeMap<String, String>();
    for (final var bean : discovery.getBeans()) {
      if (bean.getName() != null || !(bean.isProducerMethod() || bean.isProducerField())) continue;
      if (
        bean
          .getTypes()
          .stream()
          .noneMatch(type -> type.name().equals(MAPPER))
      ) continue;
      final var target = bean.getTarget().orElseThrow();
      producers.put(
        bean.getIdentifier(),
        bean.isProducerMethod()
          ? target.asMethod().declaringClass().simpleName() + "#" + target.asMethod().name()
          : target.asField().declaringClass().simpleName() + "#" + target.asField().name()
      );
    }
    return Map.copyOf(producers);
  }

  // The resource class a method id names, which routes the method.
  private static ClassInfo routing(final CombinedIndexBuildItem index, final String methodId) {
    return index.getIndex().getClassByName(methodId.substring(0, methodId.indexOf('#')));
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

  // telescope-jackson's module goes into the JsonMapper the Quarkus Jackson extension builds, in an
  // application that holds both; the customizer is not a discovered bean, since its class links
  // against them.
  @BuildStep
  void jacksonModule(final Capabilities capabilities, final BuildProducer<AdditionalBeanBuildItem> beans) {
    if (!capabilities.isPresent(Capability.JACKSON)) return;
    final var loader = Thread.currentThread().getContextClassLoader();
    if (loader.getResource(TELESCOPE_MODULE.replace('.', '/') + ".class") == null) return;
    beans.produce(
      AdditionalBeanBuildItem.builder()
        .addBeanClass(JSON_MAPPER_CUSTOMIZER)
        .setDefaultScope(BuiltinScope.SINGLETON.getName())
        .setUnremovable()
        .build()
    );
  }

  // The generated bridge holders of each pair a body maps. The forward
  // mapping finds a pair's holder by name, as <Source>To<Target>Bridge or <Source>Bridge beside the
  // source, and reads its BRIDGE field, which a native image allows only for a registered class.
  // Found, the generated bridge maps the pair; missed, the pair falls back to the reflective
  // mapping. A holder is looked up as a class file, because the module that holds it need not be
  // indexed.
  private static List<String> bridgeHolders(final List<MappedBody> bodies) {
    final var loader = Thread.currentThread().getContextClassLoader();
    final var names = new LinkedHashSet<String>();
    for (final var body : bodies) {
      if (body.source() == null || body.target() == null) continue;
      final var simple = body.target().substring(body.target().lastIndexOf('.') + 1);
      final var nested = simple.substring(simple.lastIndexOf('$') + 1);
      for (final var candidate : List.of(body.source() + "To" + nested + "Bridge", body.source() + "Bridge"))
        if (loader.getResource(candidate.replace('.', '/') + ".class") != null) names.add(candidate);
    }
    return List.copyOf(names);
  }

  // The types a body is read as or written as, which appear in no resource signature: the
  // response targets and request sources.
  private static Set<DotName> wireTypes(final List<MappedBody> bodies) {
    final var types = new LinkedHashSet<DotName>();
    for (final var body : bodies) {
      final var wire = body.request() ? body.source() : body.target();
      if (wire != null) types.add(DotName.createSimple(wire));
    }
    return types;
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

  private static Class<?> load(final String name) {
    if (name == null) return null;
    try {
      return Class.forName(name, false, Thread.currentThread().getContextClassLoader());
    } catch (final ClassNotFoundException e) {
      throw new IllegalStateException("cannot load " + name + ", which a mapped body names", e);
    }
  }
}

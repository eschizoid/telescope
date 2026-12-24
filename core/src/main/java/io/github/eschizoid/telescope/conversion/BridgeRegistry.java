package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Package-agnostic lookup of a {@code @Bridge}-generated converter by its {@code (source, target)}
 * pair, over the {@link BridgeProvider} {@link ServiceLoader} registry. Used by {@link
 * io.github.eschizoid.telescope.Telescope#mapperForward(Class, Class,
 * io.github.eschizoid.telescope.mapping.MapStep...)} as the discovery path for carrier-form
 * bridges, which the name-derived sibling probe can't reach (they live in the carrier's package,
 * not the source's), and by every runtime mapper to find the bridge a nested pair's carrier
 * declared.
 *
 * <p>Discovery is loud on malformed input, never silent: a provider whose {@code bridge()} is null,
 * or two providers claiming the same pair, throw {@link IllegalStateException} rather than
 * degrading to the lenient same-name fallback that would drop the bridge's renames. A pair with no
 * provider returns {@link Optional#empty()} — that is the legitimate "no bridge declared" case,
 * where the lenient default is intended.
 */
public final class BridgeRegistry {

  private BridgeRegistry() {}

  private static final Logger LOGGER = System.getLogger(BridgeRegistry.class.getName());

  /**
   * The system property that, set to {@code true} on the JVM, refuses every mapper field that would
   * run on the runtime path: a {@code static} field whose own initializer calls {@code
   * Telescope.mapper}, {@code mapperForward}, {@code edits} or {@code merge} and for which no
   * bridge generated from its rows is found, with or without {@code @Bridge}. The field's class
   * then fails to initialise with an {@link IllegalStateException} naming the field, the pair and
   * the fix. A mapper built in a method, or a field filled through a helper method, is not seen and
   * never refused. Inside a native image a field is refused only when the processor's record names
   * its pair and no provider is found for it.
   */
  public static final String REQUIRE_GENERATED = PairingMessages.REQUIRE_GENERATED;

  /**
   * Codegen-support seam: the binary names of the classes a container initialises at startup when
   * {@link #REQUIRE_GENERATED} is set: every class the processor listed in {@link
   * BridgeProvider#BRIDGE_FIELD_CLASSES} on {@code loader}, and the class each provider {@code
   * loader} lists declares its field in. A class the processor never ran on is in neither. Reading
   * them initialises no class.
   */
  public static Set<String> recordedClasses(final ClassLoader loader) {
    final var effective = loader != null ? loader : BridgeRegistry.class.getClassLoader();
    final var names = new LinkedHashSet<String>();
    try {
      for (final var list : Collections.list(effective.getResources(BridgeProvider.BRIDGE_FIELD_CLASSES))) {
        try (final var in = list.openStream()) {
          for (final var line : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList())
            if (!line.isBlank()) names.add(line.strip());
        }
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
    for (final var provider : providers(effective)) {
      final var declaring = provider.declaringType();
      if (declaring != null) names.add(declaring.getName());
    }
    return Collections.unmodifiableSet(names);
  }

  /**
   * Codegen-support seam: when {@link #REQUIRE_GENERATED} is set, initialises each of the {@link
   * #recordedClasses} of {@code loader}, so a container fails startup on a field there that would
   * run on the runtime path, rather than the first request that reaches it. A class the processor
   * never ran on is not among them and is refused when it is first initialised, as is a plain
   * mapper field without {@code @Bridge} in another class. When the property is not set, it does
   * nothing. A listed class {@code loader} cannot find says nothing of the others and is passed
   * over; a class whose initialisation already failed is not, and is answered as that failure was.
   *
   * @throws IllegalStateException telescope's refusal of the first field on the runtime path,
   *     naming it, with the error its class failed with as the cause, whether the class failed now
   *     or in an earlier initialisation
   * @throws ExceptionInInitializerError as a listed class's static initialiser failed, unchanged,
   *     when it failed for any other reason
   * @throws NoClassDefFoundError as the JVM throws it, unchanged, for a class whose earlier
   *     initialisation failed for any other reason
   */
  public static void initialiseRecorded(final ClassLoader loader) {
    if (!Boolean.getBoolean(REQUIRE_GENERATED)) return;
    final var effective = loader != null ? loader : BridgeRegistry.class.getClassLoader();
    for (final var name : recordedClasses(effective)) {
      try {
        Class.forName(name, true, effective);
      } catch (final ExceptionInInitializerError failed) {
        if (failed.getCause() instanceof IllegalStateException refused) refuseIfOurs(refused.getMessage(), failed);
        throw failed;
      } catch (final NoClassDefFoundError failed) {
        // A class whose initialisation already failed is not initialised again: the JVM throws
        // this instead, with the earlier failure recorded in its cause chain.
        final var earlier = earlierInitialisation(failed);
        if (earlier == null) continue;
        refuseIfOurs(recordedMessage(earlier), failed);
        throw failed;
      } catch (final ClassNotFoundException | LinkageError missing) {
        // A list from another compilation can name a class this loader does not hold.
      }
    }
  }

  /** Throws telescope's refusal when {@code message} is one, caused by {@code failed}. */
  private static void refuseIfOurs(final String message, final Error failed) {
    if (PairingMessages.isRequireGeneratedRefusal(message)) throw new IllegalStateException(message, failed);
  }

  /**
   * The {@link ExceptionInInitializerError} of an earlier initialisation in {@code failed}'s cause
   * chain, or null when it holds none and the class was not found.
   */
  private static ExceptionInInitializerError earlierInitialisation(final NoClassDefFoundError failed) {
    for (Throwable cause = failed.getCause(); cause != null; cause = cause.getCause()) {
      if (cause instanceof ExceptionInInitializerError earlier) return earlier;
    }
    return null;
  }

  /**
   * The message the static initialiser failed with, from {@code earlier}: its cause's when it keeps
   * one, else the JVM's record of it, {@code Exception <class>: <message> [in thread "<name>"]}.
   */
  private static String recordedMessage(final ExceptionInInitializerError earlier) {
    if (earlier.getCause() != null) return earlier.getCause().getMessage();
    final var recorded = earlier.getMessage();
    final var lead = "Exception " + IllegalStateException.class.getName() + ": ";
    if (recorded == null || !recorded.startsWith(lead)) return null;
    final var thread = recorded.lastIndexOf(" [in thread ");
    return recorded.substring(lead.length(), thread < 0 ? recorded.length() : thread);
  }

  /**
   * The providers registered for bridges that {@code @Bridge} fields of a class declare, by that
   * class, read once per class: a class's mapper fields are initialised together, so its first
   * factory call reads the registry for the rest.
   */
  private static final ClassValue<List<BridgeProvider>> DECLARED = new ClassValue<>() {
    @Override
    protected List<BridgeProvider> computeValue(final Class<?> declaring) {
      final var loader =
        declaring.getClassLoader() != null ? declaring.getClassLoader() : BridgeRegistry.class.getClassLoader();
      final var found = new ArrayList<BridgeProvider>();
      final var providers = ServiceLoader.load(BridgeProvider.class, loader).iterator();
      while (true) {
        final BridgeProvider provider;
        try {
          if (!providers.hasNext()) break;
          provider = providers.next();
        } catch (final ServiceConfigurationError broken) {
          // An entry naming a class that is missing or cannot be built says nothing of this
          // class's bridges, so it is reported and passed over, and every other provider is
          // still read.
          passedOver(broken);
          continue;
        }
        if (provider.declaringType() == declaring) found.add(provider);
      }
      return List.copyOf(found);
    }
  };

  /**
   * Reports a registration that cannot be loaded, which every read of the providers passes over.
   */
  private static void passedOver(final ServiceConfigurationError broken) {
    LOGGER.log(
      Level.WARNING,
      () ->
        "A BridgeProvider registration on the class path cannot be loaded, so it is passed over: " + broken.getMessage()
    );
  }

  /**
   * The provider of the bridge a {@code @Bridge} field of {@code declaring} declares for {@code
   * (source, target)}, or {@link Optional#empty()} when there is none, as when the processor did
   * not run on that class.
   */
  public static Optional<BridgeProvider> declaredBy(
    final Class<?> declaring,
    final Class<?> source,
    final Class<?> target
  ) {
    return declaredBy(declaring, source, target, false);
  }

  /**
   * As {@link #declaredBy(Class, Class, Class)}, among the bridges generated from chains where
   * {@code chain}, and among the others where not: the two never stand in for each other.
   */
  public static Optional<BridgeProvider> declaredBy(
    final Class<?> declaring,
    final Class<?> source,
    final Class<?> target,
    final boolean chain
  ) {
    for (final var provider : DECLARED.get(declaring)) {
      if (provider.chain() != chain) continue;
      if (provider.sourceType() == source && provider.targetType() == target) return Optional.of(provider);
    }
    return Optional.empty();
  }

  /**
   * Codegen-support seam: the mapper a factory call dispatched to {@code provider} returns. A
   * provider {@code ServiceLoader} registered for its declaring class is handed {@code built} and
   * the {@link BridgeGrant} that lets it build the class generated for the field; any other
   * provider is not called, and {@code built} is returned.
   */
  public static Mapper<?, ?> specialise(final BridgeProvider provider, final Mapper<?, ?> built) {
    return registered(provider) ? provider.mapper(built, BridgeGrant.INSTANCE) : built;
  }

  /** As {@link #specialise(BridgeProvider, Mapper)}, for a forward mapper. */
  public static ForwardMapper<?, ?> specialise(final BridgeProvider provider, final ForwardMapper<?, ?> built) {
    return registered(provider) ? provider.forwardMapper(built, BridgeGrant.INSTANCE) : built;
  }

  /** As {@link #specialise(BridgeProvider, Mapper)}, for an edit mapper. */
  public static EditMapper<?, ?> specialise(final BridgeProvider provider, final EditMapper<?, ?> built) {
    return registered(provider) ? provider.editMapper(built, BridgeGrant.INSTANCE) : built;
  }

  /** Whether {@code provider} is the instance this registry read for its declaring class. */
  private static boolean registered(final BridgeProvider provider) {
    final var declaring = provider.declaringType();
    if (declaring == null) return false;
    for (final var each : DECLARED.get(declaring)) if (each == provider) return true;
    return false;
  }

  /**
   * Codegen-support seam: the providers {@code loader} lists for the {@code @Bridge} fields a
   * container integration registers as beans, every field the processor compiled other than a
   * private one, which no provider can read. A registration that cannot be loaded says nothing of
   * these fields and is passed over. Reading them initialises no declaring class.
   */
  public static List<BridgeProvider> fields(final ClassLoader loader) {
    return fields(providers(loader));
  }

  /** As {@link #fields(ClassLoader)}, among {@code providers}, already read. */
  public static List<BridgeProvider> fields(final List<BridgeProvider> providers) {
    final var found = new ArrayList<BridgeProvider>();
    for (final var provider : providers)
      if (provider.fieldName() != null && provider.fieldType() != null) found.add(provider);
    return List.copyOf(found);
  }

  /**
   * Every provider {@code loader} lists, read once, for a caller that looks up many pairs. A
   * registration that cannot be loaded is reported and passed over. A null loader, which a
   * bootstrap class reports, reads through the loader of this class.
   */
  public static List<BridgeProvider> providers(final ClassLoader loader) {
    final var found = new ArrayList<BridgeProvider>();
    final var providers = ServiceLoader.load(
      BridgeProvider.class,
      loader != null ? loader : BridgeRegistry.class.getClassLoader()
    ).iterator();
    while (true) {
      final BridgeProvider provider;
      try {
        if (!providers.hasNext()) break;
        provider = providers.next();
      } catch (final ServiceConfigurationError broken) {
        passedOver(broken);
        continue;
      }
      found.add(provider);
    }
    return List.copyOf(found);
  }

  /** The field {@code provider} records as its class writes it, {@code OrderMappers.EDITS}. */
  public static String beanName(final BridgeProvider provider) {
    return provider.declaringType().getSimpleName() + "." + provider.fieldName();
  }

  /**
   * The field {@code provider} records by its class's binary name, {@code shop.OrderMappers.EDITS},
   * which no other field of the application shares.
   */
  public static String fullBeanName(final BridgeProvider provider) {
    return provider.declaringType().getName() + "." + provider.fieldName();
  }

  /**
   * Codegen-support seam: the name a container gives the bean of each of {@code fields}: {@link
   * #beanName} where no other of {@code fields} gives the same, and {@link #fullBeanName} where one
   * does, so two classes of one simple name in two packages each name their beans in full. Iterates
   * in the order of {@code fields}.
   */
  public static Map<BridgeProvider, String> beanNames(final List<BridgeProvider> fields) {
    final var counts = new HashMap<String, Integer>();
    for (final var field : fields) counts.merge(beanName(field), 1, Integer::sum);
    final var names = new LinkedHashMap<BridgeProvider, String>();
    for (final var field : fields)
      names.put(field, counts.get(beanName(field)) == 1 ? beanName(field) : fullBeanName(field));
    return names;
  }

  /**
   * Codegen-support seam: the provider of the {@code @Bridge} field {@code fieldName} of {@code
   * declaring}, read through the loader of {@code declaring}, or null where the processor recorded
   * none.
   */
  public static BridgeProvider field(final Class<?> declaring, final String fieldName) {
    for (final var provider : DECLARED.get(declaring)) if (fieldName.equals(provider.fieldName())) return provider;
    return null;
  }

  /**
   * The {@code bridge()} value of the unique {@link BridgeProvider} registered for {@code (source,
   * target)} on {@code loader}, or {@link Optional#empty()} when none is registered.
   *
   * @throws IllegalStateException if the matching provider's bridge constant is null, or if more
   *     than one provider claims the pair
   */
  public static Optional<Object> find(final Class<?> source, final Class<?> target, final ClassLoader loader) {
    return provider(source, target, loader).map(provider -> {
      final var bridge = provider.bridge();
      if (bridge == null) throw new IllegalStateException(
        "@Bridge provider " +
          provider.getClass().getName() +
          " for (" +
          source.getName() +
          ", " +
          target.getName() +
          ") has a null bridge constant. Re-run the @Bridge processor — the generated class is malformed."
      );
      return bridge;
    });
  }

  /**
   * The unique {@link BridgeProvider} registered for {@code (source, target)} on {@code loader}, or
   * {@link Optional#empty()} when none is registered.
   *
   * @throws IllegalStateException if more than one provider claims the pair
   */
  public static Optional<BridgeProvider> provider(
    final Class<?> source,
    final Class<?> target,
    final ClassLoader loader
  ) {
    return provider(source, target, providers(loader));
  }

  /**
   * As {@link #provider(Class, Class, ClassLoader)}, among {@code providers}, already read.
   *
   * @throws IllegalStateException if more than one provider claims the pair
   */
  public static Optional<BridgeProvider> provider(
    final Class<?> source,
    final Class<?> target,
    final List<BridgeProvider> providers
  ) {
    BridgeProvider match = null;
    for (final var provider : providers) {
      // A chain's bridge is its chain's alone, never the bridge of its pair.
      if (provider.chain()) continue;
      if (provider.sourceType() != source || provider.targetType() != target) continue;
      if (match != null) throw new IllegalStateException(
        "Ambiguous @Bridge providers for (" +
          source.getName() +
          ", " +
          target.getName() +
          ") — two carrier @Bridge declarations target the same pair. Remove one, or pass the bridge " +
          "explicitly via from(source).to(target).using(...)."
      );
      match = provider;
    }
    return Optional.ofNullable(match);
  }
}

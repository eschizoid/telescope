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
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * Package-agnostic lookup of the code generated for a mapper field, over the {@link MapperProvider}
 * {@link ServiceLoader} registry: by the class declaring the field, its name, or its pair. A
 * registration that cannot be loaded is reported and passed over, and every other provider is still
 * read.
 */
public final class MapperRegistry {

  private MapperRegistry() {}

  private static final Logger LOGGER = System.getLogger(MapperRegistry.class.getName());

  /**
   * The system property that, set to {@code true} on the JVM, refuses every mapper field that would
   * run on the runtime path: a {@code static} field holding a chain for which no generated code is
   * found. Its first use then fails with an {@link IllegalStateException} naming the field, the
   * pair and the fix. A mapper built in a method, or a field filled through a helper method, is not
   * seen and never refused. Inside a native image a field is refused only when the processor's
   * record names its pair and no provider is found for it.
   */
  public static final String REQUIRE_GENERATED = PairingMessages.REQUIRE_GENERATED;

  /**
   * Codegen-support seam: the binary names of the classes a container initialises at startup when
   * {@link #REQUIRE_GENERATED} is set: every class the processor listed in {@link
   * MapperProvider#MAPPER_FIELD_CLASSES} on {@code loader}, and the class each provider {@code
   * loader} lists declares its field in. A class the processor never ran on is in neither. Reading
   * them initialises no class.
   */
  public static Set<String> recordedClasses(final ClassLoader loader) {
    final var effective = loader != null ? loader : MapperRegistry.class.getClassLoader();
    final var names = new LinkedHashSet<String>();
    try {
      for (final var list : Collections.list(effective.getResources(MapperProvider.MAPPER_FIELD_CLASSES))) {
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
   * never ran on is not among them and is refused when it is first initialised. When the property
   * is not set, it does nothing. A listed class {@code loader} cannot find says nothing of the
   * others and is passed over; a class whose initialisation already failed is not, and is answered
   * as that failure was.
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
    final var effective = loader != null ? loader : MapperRegistry.class.getClassLoader();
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
   * The providers registered for the mapper fields of a class, by that class, read once per class:
   * a class's mapper fields are initialised together, so its first chain reads the registry for the
   * rest.
   */
  private static final ClassValue<List<MapperProvider>> DECLARED = new ClassValue<>() {
    @Override
    protected List<MapperProvider> computeValue(final Class<?> declaring) {
      final var loader =
        declaring.getClassLoader() != null ? declaring.getClassLoader() : MapperRegistry.class.getClassLoader();
      final var found = new ArrayList<MapperProvider>();
      final var providers = ServiceLoader.load(MapperProvider.class, loader).iterator();
      while (true) {
        final MapperProvider provider;
        try {
          if (!providers.hasNext()) break;
          provider = providers.next();
        } catch (final ServiceConfigurationError broken) {
          // An entry naming a class that is missing or cannot be built says nothing of this
          // class's generated classes, so it is reported and passed over, and every other
          // provider is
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
        "A MapperProvider registration on the class path cannot be loaded, so it is passed over: " + broken.getMessage()
    );
  }

  /**
   * The mapper a field's chain returns: what {@code provider} makes of {@code built} where {@code
   * ServiceLoader} registered it for the class declaring the field, and {@code built} otherwise.
   */
  public static Mapper<?, ?> specialise(final MapperProvider provider, final Mapper<?, ?> built) {
    return registered(provider) ? provider.forwardMapper(built, MapperGrant.INSTANCE) : built;
  }

  /** Whether {@code provider} is the instance this registry read for its declaring class. */
  private static boolean registered(final MapperProvider provider) {
    final var declaring = provider.declaringType();
    if (declaring == null) return false;
    for (final var each : DECLARED.get(declaring)) if (each == provider) return true;
    return false;
  }

  /**
   * Codegen-support seam: the providers {@code loader} lists for the mapper fields a container
   * integration registers as beans, every field the processor compiled other than a private one,
   * which no provider can read. A registration that cannot be loaded says nothing of these fields
   * and is passed over. Reading them initialises no declaring class.
   */
  public static List<MapperProvider> fields(final ClassLoader loader) {
    final var found = new ArrayList<MapperProvider>();
    for (final var provider : providers(loader))
      if (provider.fieldName() != null && provider.fieldType() != null) found.add(provider);
    return List.copyOf(found);
  }

  /**
   * Every provider {@code loader} lists. A registration that cannot be loaded is reported and
   * passed over. A null loader, which a bootstrap class reports, reads through the loader of this
   * class.
   */
  private static List<MapperProvider> providers(final ClassLoader loader) {
    final var found = new ArrayList<MapperProvider>();
    final var providers = ServiceLoader.load(
      MapperProvider.class,
      loader != null ? loader : MapperRegistry.class.getClassLoader()
    ).iterator();
    while (true) {
      final MapperProvider provider;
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
  public static String beanName(final MapperProvider provider) {
    return provider.declaringType().getSimpleName() + "." + provider.fieldName();
  }

  /**
   * The field {@code provider} records by its class's binary name, {@code shop.OrderMappers.EDITS},
   * which no other field of the application shares.
   */
  public static String fullBeanName(final MapperProvider provider) {
    return provider.declaringType().getName() + "." + provider.fieldName();
  }

  /**
   * Codegen-support seam: the name a container gives the bean of each of {@code fields}: {@link
   * #beanName} where no other of {@code fields} gives the same, and {@link #fullBeanName} where one
   * does, so two classes of one simple name in two packages each name their beans in full. Iterates
   * in the order of {@code fields}.
   */
  public static Map<MapperProvider, String> beanNames(final List<MapperProvider> fields) {
    final var counts = new HashMap<String, Integer>();
    for (final var field : fields) counts.merge(beanName(field), 1, Integer::sum);
    final var names = new LinkedHashMap<MapperProvider, String>();
    for (final var field : fields)
      names.put(field, counts.get(beanName(field)) == 1 ? beanName(field) : fullBeanName(field));
    return names;
  }

  /**
   * Codegen-support seam: the provider of the mapper field {@code fieldName} of {@code declaring},
   * read through the loader of {@code declaring}, or null where the processor recorded none.
   */
  public static MapperProvider field(final Class<?> declaring, final String fieldName) {
    for (final var provider : DECLARED.get(declaring)) if (fieldName.equals(provider.fieldName())) return provider;
    return null;
  }
}

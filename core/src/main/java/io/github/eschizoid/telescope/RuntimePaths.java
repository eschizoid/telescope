package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.BridgeRegistry;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.internal.NativeImage;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.reflect.Field;
import java.lang.reflect.MalformedParameterizedTypeException;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a mapper factory a static initialiser called says when it builds the runtime mapper, because
 * no bridge generated from its rows was found for the pair.
 *
 * <p>A mapper built in a method, a lambda or a test is never a field and never a bean, so it is the
 * runtime mapper on purpose and nothing is said of it. Neither is a field filled through a helper
 * method, {@code static final TwoWayMapper<A, B> M = make();}, since the factory's caller is then
 * the helper, not the static initialiser. A static initialiser that calls a factory in a field's
 * own initializer builds that field's mapper. When the field carries {@code @Bridge}, it asked for
 * generated code, so the factory warns once per class and pair, saying why it did not get it: the
 * processor did not compile the class, it did and {@code ServiceLoader} finds no provider for the
 * bridge, the bridge on the class path was generated from other rows, or the class was compiled
 * without the javac tree API. A field without {@code @Bridge} never asked, and is not warned on.
 *
 * <p>With the system property {@value BridgeRegistry#REQUIRE_GENERATED} set to {@code true} on the
 * JVM, every such field that would run on the runtime path, with or without {@code @Bridge}, is
 * refused with an {@link IllegalStateException} naming the field, the pair and the fix, which the
 * static initialiser fails with.
 *
 * <p>The fields of a class are read by reflection once, and only here, once a factory has already
 * missed. Inside a native image they are not read; what the processor recorded of the class's
 * {@code @Bridge} fields is read instead, from a resource the image carries, so there a field is
 * warned on and refused only when the record names its pair and no provider is found for it.
 */
final class RuntimePaths {

  private RuntimePaths() {}

  private static final Logger LOGGER = System.getLogger(Telescope.class.getName());

  /** The types a mapper factory returns, which a starter registers a field of as a bean. */
  private static final Set<Class<?>> MAPPER_TYPES = Set.of(
    TwoWayMapper.class,
    Mapper.class,
    MapChain.class,
    Updater.class
  );

  /** A static field of a mapper type for a pair, and whether it carries {@code @Bridge}. */
  record MapperField(String name, Class<?> source, Class<?> target, boolean bridged, boolean chainTyped) {}

  /**
   * A static field of a class declared as a mapper of a pair, as the processor sees a chain's
   * field: its name, the pair, its modifiers, and the chain it holds, or null where its class has
   * not set it yet.
   */
  record DeclaredChain(String name, Class<?> source, Class<?> target, int modifiers, MapChain<?, ?> chain) {}

  /**
   * A field the processor recorded generating a bridge for: its name, the binary names of its pair
   * and of the provider registering the bridge.
   */
  record Recorded(String field, String source, String target, String provider) {}

  /**
   * The static fields of a mapper type for a pair a class declares, read once per class; empty when
   * they cannot be read, as inside a native image.
   */
  private static final ClassValue<Optional<List<MapperField>>> FIELDS = new ClassValue<>() {
    @Override
    protected Optional<List<MapperField>> computeValue(final Class<?> type) {
      if (NativeImage.IN_IMAGE) return Optional.empty();
      try {
        final var found = new ArrayList<MapperField>();
        for (final var field : type.getDeclaredFields()) {
          if (!Modifier.isStatic(field.getModifiers())) continue;
          if (!(field.getGenericType() instanceof ParameterizedType declared)) continue;
          if (!MAPPER_TYPES.contains(declared.getRawType())) continue;
          final var arguments = declared.getActualTypeArguments();
          if (!(arguments[0] instanceof Class<?> source) || !(arguments[1] instanceof Class<?> target)) continue;
          found.add(
            new MapperField(
              field.getName(),
              source,
              target,
              field.isAnnotationPresent(Bridge.class),
              declared.getRawType() == Mapper.class || declared.getRawType() == MapChain.class
            )
          );
        }
        return Optional.of(List.copyOf(found));
      } catch (
        final SecurityException
        | LinkageError
        | TypeNotPresentException
        | MalformedParameterizedTypeException e
      ) {
        return Optional.empty();
      }
    }
  };

  /** What the processor recorded of a class's {@code @Bridge} fields, read once per class. */
  private static final ClassValue<List<Recorded>> RECORDED = new ClassValue<>() {
    @Override
    protected List<Recorded> computeValue(final Class<?> type) {
      final var loader = type.getClassLoader() != null ? type.getClassLoader() : RuntimePaths.class.getClassLoader();
      final var resource = loader.getResource(BridgeProvider.BRIDGE_FIELDS_PREFIX + type.getName());
      if (resource == null) return List.of();
      try (final var in = resource.openStream()) {
        final var found = new ArrayList<Recorded>();
        for (final var line : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
          final var parts = line.strip().split(" ");
          if (parts.length == 5 && parts[2].equals("->")) found.add(
            new Recorded(parts[0], parts[1], parts[3], parts[4])
          );
        }
        return List.copyOf(found);
      } catch (final IOException e) {
        return List.of();
      }
    }
  };

  /**
   * What to do where the processor generated {@code provider} for a mapper of {@code caller} and
   * ServiceLoader finds it not. A named module is found by its {@code provides} directives and not
   * by {@code META-INF/services}, and declares at most one for a service: where it has one, the
   * provider to add to it; where it has none, the one line its {@code module-info.java} lacks,
   * naming every provider of the module known, so following the fix for one mapper fixes every
   * other. Elsewhere, keep the services file.
   */
  private static String providerFix(final Class<?> caller, final String provider) {
    final var module = caller.getModule();
    final var service = BridgeProvider.class.getName();
    if (!module.isNamed()) {
      return (
        "Keep META-INF/services/" +
        service +
        " in the jar and in the native image, and in a named module declare " +
        provider +
        " in its provides directive."
      );
    }
    for (final var provides : module.getDescriptor().provides()) {
      if (!provides.service().equals(service)) continue;
      return (
        "Module " +
        module.getName() +
        " provides " +
        service +
        " without it, and a named module is found by its provides directives: add " +
        provider +
        " to the provides " +
        service +
        " line of its module-info.java"
      );
    }
    final var named = PROVIDERS_NAMED.computeIfAbsent(module, unused -> new LinkedHashSet<>());
    final var all = new LinkedHashSet<String>(registered(module));
    synchronized (named) {
      named.add(provider);
      all.addAll(named);
    }
    return (
      "Module " +
      module.getName() +
      " declares no provider for it, and a named module is found by its provides directives: add to its" +
      " module-info.java one line naming every provider the module holds, provides " +
      service +
      " with " +
      String.join(", ", all) +
      ";"
    );
  }

  /**
   * The providers named so far in a fix for a named module that declares none, by module, each fix
   * naming every one of them.
   */
  private static final Map<Module, Set<String>> PROVIDERS_NAMED = Collections.synchronizedMap(new WeakHashMap<>());

  /**
   * The providers {@code module}'s {@code META-INF/services} file lists for the generated mappers,
   * which the processor writes with every provider it generates, or none where the module holds no
   * such file. The file is no package's, so a named module does not encapsulate it.
   */
  private static List<String> registered(final Module module) {
    try (final var in = module.getResourceAsStream("META-INF/services/" + BridgeProvider.class.getName())) {
      if (in == null) return List.of();
      final var found = new ArrayList<String>();
      for (final var line : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
        final var comment = line.indexOf('#');
        final var name = (comment < 0 ? line : line.substring(0, comment)).strip();
        if (!name.isEmpty()) found.add(name);
      }
      return found;
    } catch (final IOException e) {
      return List.of();
    }
  }

  /** The pairs warned of, per class, so each is warned of once. */
  private static final ClassValue<Set<String>> WARNED = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(final Class<?> type) {
      return ConcurrentHashMap.newKeySet();
    }
  };

  /**
   * Says why the mapper {@code caller}'s static initialiser builds for the pair runs on the runtime
   * path, and refuses it when generated code is required, as the class describes. {@code declared}
   * is the node the declaration found, when it found a reason already. Returns the node {@code
   * explain()} reports: {@code declared}, or a runtime node naming why a {@code @Bridge} field got
   * no bridge, or null.
   *
   * @throws IllegalStateException when {@value BridgeRegistry#REQUIRE_GENERATED} is set and the
   *     mapper is a field's
   */
  static OpticNode.Declared onRuntimePath(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final OpticNode.Declared declared
  ) {
    if (caller == null) return declared;
    final var pair = PairingMessages.className(source) + " → " + PairingMessages.className(target);
    final var known = FIELDS.get(caller).map(fields -> {
      final var matching = new ArrayList<MapperField>();
      for (final var field : fields) if (field.source() == source && field.target() == target) matching.add(field);
      return List.copyOf(matching);
    });
    final var recorded = new ArrayList<Recorded>();
    for (final var each : RECORDED.get(caller))
      if (each.source().equals(source.getName()) && each.target().equals(target.getName())) recorded.add(each);
    final var bridgedNames = new ArrayList<String>();
    known.ifPresent(fields -> {
      for (final var field : fields) if (field.bridged()) bridgedNames.add(field.name());
    });
    if (bridgedNames.isEmpty()) for (final var each : recorded) bridgedNames.add(each.field());

    if (declared != null) {
      final var subject = bridgedFields(caller, bridgedNames);
      refuseIfRequired(subject + " (" + pair + ")", declared.why() + ".");
      warnOnce(caller, source, target, subject, bridgedNames.size() > 1, pair, declared.why() + ".");
      return declared;
    }
    if (!recorded.isEmpty() || !bridgedNames.isEmpty()) {
      final var subject = bridgedFields(caller, bridgedNames);
      final var plural = bridgedNames.size() > 1;
      final String why;
      final String fix;
      if (!recorded.isEmpty()) {
        final var provider = recorded.getFirst().provider();
        why =
          "telescope-codegen generated " +
          provider.replaceFirst("Provider$", "") +
          " from " +
          (plural ? "their" : "its") +
          " rows, but ServiceLoader finds no provider for it";
        fix = providerFix(caller, provider);
      } else {
        why =
          "telescope-codegen did not compile " +
          caller.getName() +
          ", so no bridge was generated from " +
          (plural ? "their" : "its") +
          " rows";
        fix = "Put telescope-codegen on the annotation processor path of the module that compiles it.";
      }
      refuseIfRequired(subject + " (" + pair + ")", why + ". " + fix);
      warnOnce(caller, source, target, subject, plural, pair, why + ". " + fix);
      return new OpticNode.Declared(caller.getName(), OpticNode.Runs.RUNTIME, why);
    }
    // A class whose fields cannot be read, as inside a native image, with no record of the pair is
    // left alone: nothing says the mapper is a field's, nor that it asked for generated code.
    if (known.isEmpty() || known.get().isEmpty()) return null;
    final var names = new ArrayList<String>();
    for (final var field : known.get()) names.add(caller.getName() + "." + field.name());
    refuseIfRequired(
      "the mapper " + (names.size() > 1 ? "fields " : "field ") + String.join(" and ", names) + " (" + pair + ")",
      (names.size() > 1 ? "the fields have" : "the field has") +
        " no @Bridge, so no bridge is generated from " +
        (names.size() > 1 ? "their" : "its") +
        " rows. Add @Bridge to the field, with telescope-codegen on the annotation processor path of the" +
        " module that compiles it."
    );
    return null;
  }

  /**
   * The static fields of {@code caller} declared as a {@code Mapper} or {@code MapChain} of a pair,
   * not carrying {@code @Bridge}, in the order the class declares them, with the chain each holds:
   * a field holding a mapper of another kind is left out, and one its class has not set yet is kept
   * with no chain. None inside a native image, which reads no field, or where the fields cannot be
   * read.
   */
  static List<DeclaredChain> declaredChains(final Class<?> caller) {
    final var fields = FIELDS.get(caller);
    if (fields.isEmpty()) return List.of();
    final var found = new ArrayList<DeclaredChain>();
    for (final var field : fields.get()) {
      if (field.bridged() || !field.chainTyped()) continue;
      Object value;
      var modifiers = 0;
      try {
        final var declared = caller.getDeclaredField(field.name());
        modifiers = declared.getModifiers();
        value = declared.canAccess(null) || declared.trySetAccessible() ? declared.get(null) : null;
      } catch (final ReflectiveOperationException | SecurityException | LinkageError e) {
        value = null;
      }
      if (value != null && !(value instanceof MapChain<?, ?>)) continue;
      found.add(new DeclaredChain(field.name(), field.source(), field.target(), modifiers, (MapChain<?, ?>) value));
    }
    return found;
  }

  /**
   * The names of every field {@code caller} declares, read once per class; none where they cannot
   * be read.
   */
  static Set<String> fieldNames(final Class<?> caller) {
    return FIELD_NAMES.get(caller);
  }

  private static final ClassValue<Set<String>> FIELD_NAMES = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(final Class<?> type) {
      if (NativeImage.IN_IMAGE) return Set.of();
      try {
        final var names = new HashSet<String>();
        for (final var field : type.getDeclaredFields()) names.add(field.getName());
        return Set.copyOf(names);
      } catch (final SecurityException | LinkageError e) {
        return Set.of();
      }
    }
  };

  /**
   * The name of the static field of {@code caller} holding {@code chain}, a mapper declared as a
   * chain for the pair, or null where none does or the fields cannot be read. Inside a native image
   * the fields are not read: the generated provider that reads the field holding {@code chain}
   * answers, else the one field the processor recorded for the pair.
   */
  static String chainField(final Class<?> caller, final Object chain, final Class<?> source, final Class<?> target) {
    if (caller == null) return null;
    if (NativeImage.IN_IMAGE) {
      for (final var provider : BridgeRegistry.fields(caller.getClassLoader())) {
        if (provider.declaringType() == caller && provider.field() == chain) return provider.fieldName();
      }
      return null;
    }
    try {
      for (final var field : caller.getDeclaredFields()) {
        if (!Modifier.isStatic(field.getModifiers()) || !MAPPER_TYPES.contains(field.getType())) continue;
        if (!field.canAccess(null) && !field.trySetAccessible()) continue;
        if (field.get(null) == chain) return field.getName();
      }
    } catch (final IllegalAccessException | SecurityException | LinkageError e) {
      return null;
    }
    return null;
  }

  /**
   * Says, in the words of a chain, that the chain held by the field {@code field} of {@code caller}
   * has no generated code and why, and refuses it when generated code is required, as {@link
   * #onRuntimePath} does for a mapper factory; {@code declared} is the node the declaration found,
   * when it found a reason already. A chain no field holds is said nothing of. Returns the node
   * {@code explain()} reports.
   *
   * @throws IllegalStateException when {@value BridgeRegistry#REQUIRE_GENERATED} is set and a field
   *     holds the chain
   */
  static OpticNode.Declared onChainRuntimePath(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final OpticNode.Declared declared,
    final String field
  ) {
    if (caller == null || field == null) return declared;
    final var pair = PairingMessages.className(source) + " → " + PairingMessages.className(target);
    final var subject = "the mapper " + caller.getName() + "." + field;
    final var reason = noCode(caller, field, source, target, declared);
    final var why = reason[0];
    final var fix = reason[1];
    if (Boolean.getBoolean(BridgeRegistry.REQUIRE_GENERATED)) throw new IllegalStateException(
      PairingMessages.requireGeneratedChainRefusal(subject + " (" + pair + ")", why + "." + fix)
    );
    if (WARNED.get(caller).add(source.getName() + " -> " + target.getName())) LOGGER.log(
      Level.WARNING,
      () ->
        capitalised(subject) +
        " (" +
        pair +
        ") has no generated code, so it works out each conversion as it runs, which is slower: " +
        why +
        "." +
        fix
    );
    return declared != null ? declared : new OpticNode.Declared(caller.getName(), OpticNode.Runs.RUNTIME, why);
  }

  /**
   * The refusal of the chain {@code field} of {@code caller} holds, of the pair, which has no
   * generated code, while generated code is required: the words its first use is refused in, with
   * {@code declared} the node its declaration found, when it found a reason already.
   */
  static String requiredChainRefusal(
    final Class<?> caller,
    final String field,
    final Class<?> source,
    final Class<?> target,
    final OpticNode.Declared declared
  ) {
    final var pair = PairingMessages.className(source) + " → " + PairingMessages.className(target);
    final var reason = noCode(caller, field, source, target, declared);
    return PairingMessages.requireGeneratedChainRefusal(
      "the mapper " + caller.getName() + "." + field + " (" + pair + ")",
      reason[0] + "." + reason[1]
    );
  }

  /**
   * Why the chain {@code field} of {@code caller} holds has no generated code, and the fix, which
   * leads with a space where there is one: {@code declared}'s reason where the declaration found
   * one, the processor's own where it read the chain and left it, a private field, which no
   * generated provider names, a provider the processor wrote that {@code ServiceLoader} does not
   * find, or a processor that never ran.
   */
  private static String[] noCode(
    final Class<?> caller,
    final String field,
    final Class<?> source,
    final Class<?> target,
    final OpticNode.Declared declared
  ) {
    if (declared != null) return new String[] { declared.why(), "" };
    final var left = leftReason(caller, field);
    if (left != null) return new String[] {
      "telescope-codegen compiled " + caller.getName() + " and generated no code for this mapper, since " + left,
      " The compiler's message on the field says what to write.",
    };
    if (isPrivate(caller, field)) return new String[] {
      "the field is private, and the code telescope-codegen generates finds a mapper by a field it can read",
      " Declare the field package-private or wider.",
    };
    for (final var each : RECORDED.get(caller)) {
      if (each.source().equals(source.getName()) && each.target().equals(target.getName())) return new String[] {
        "telescope-codegen generated " +
        each.provider().replaceFirst("Provider$", "") +
        " for it, but ServiceLoader finds no provider for it",
        " " + providerFix(caller, each.provider()),
      };
    }
    return new String[] {
      "telescope-codegen did not compile " + caller.getName(),
      " Put telescope-codegen on the annotation processor path of the module that compiles it. Where it is there" +
      " already, a processor ahead of it claimed every annotation and started no further round, so javac never" +
      " called it: put telescope-codegen before the other processors on the path.",
    };
  }

  /**
   * Whether {@code caller} declares {@code field} private; false where its fields cannot be read.
   */
  private static boolean isPrivate(final Class<?> caller, final String field) {
    try {
      return Modifier.isPrivate(caller.getDeclaredField(field).getModifiers());
    } catch (final NoSuchFieldException | SecurityException | LinkageError unreadable) {
      return false;
    }
  }

  /**
   * Refuses together, while generated code is required, every chain held by a static field typed as
   * a mapper or an updater in the classes {@code classes} names, through {@code loader}, that has
   * no generated code, a line each, as {@link Telescope#refuseUngenerated} describes.
   */
  static void refuseUngenerated(final Iterable<String> classes, final ClassLoader loader) {
    if (!Boolean.getBoolean(BridgeRegistry.REQUIRE_GENERATED)) return;
    final var effective = loader != null ? loader : RuntimePaths.class.getClassLoader();
    final var refusals = new ArrayList<String>();
    final var seen = new HashSet<String>();
    for (final var name : classes) {
      if (!seen.add(name)) continue;
      final var fields = new ArrayList<Field>();
      try {
        for (final var field : Class.forName(name, false, effective).getDeclaredFields()) {
          if (Modifier.isStatic(field.getModifiers()) && MAPPER_TYPES.contains(field.getType())) fields.add(field);
        }
        if (fields.isEmpty()) continue;
        Class.forName(name, true, effective);
      } catch (final ClassNotFoundException | LinkageError unloadable) {
        continue;
      }
      for (final var field : fields) {
        final Object value;
        try {
          if (!field.canAccess(null) && !field.trySetAccessible()) continue;
          value = field.get(null);
        } catch (final IllegalAccessException | RuntimeException unreadable) {
          continue;
        }
        final var refusal = switch (value) {
          case MapChain<?, ?> chain -> chain.ungeneratedRefusal();
          case ApplyChain<?, ?> chain -> chain.ungeneratedRefusal();
          case null, default -> null;
        };
        if (refusal != null) refusals.add(refusal);
      }
    }
    if (!refusals.isEmpty()) throw new IllegalStateException(String.join("\n", refusals));
  }

  /**
   * What the processor recorded of a class's chains it read and generated no mapper for, read once
   * per class.
   */
  private static final ClassValue<List<String>> LEFT = new ClassValue<>() {
    @Override
    protected List<String> computeValue(final Class<?> type) {
      final var loader = type.getClassLoader() != null ? type.getClassLoader() : RuntimePaths.class.getClassLoader();
      final var resource = loader.getResource(BridgeProvider.CHAINS_LEFT_PREFIX + type.getName());
      if (resource == null) return List.of();
      try (final var in = resource.openStream()) {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
      } catch (final IOException e) {
        return List.of();
      }
    }
  };

  /**
   * Why the processor generated no mapper for the chain {@code field} of {@code caller} holds, or
   * null.
   */
  private static String leftReason(final Class<?> caller, final String field) {
    for (final var line : LEFT.get(caller)) if (line.startsWith(field + " ")) return line.substring(field.length() + 1);
    return null;
  }

  /**
   * Logs, once, a note of what a {@code mapAll} chain of {@code source} counts read without seeing
   * the read; a chain no class was initialising when it was built is noted once by its source.
   */
  static void mapAllNote(final Class<?> caller, final Class<?> source, final String note) {
    if (!WARNED.get(caller == null ? source : caller).add(note)) return;
    LOGGER.log(Level.INFO, note);
  }

  /**
   * Warns, once, that the {@code mapAll} chain {@code name}, run without telescope-codegen, cannot
   * check what its lambdas read, and checks only the rest.
   */
  static void lambdaReadsUnseen(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final String name
  ) {
    // A chain built in a method has no initialising class; it is warned of once by its source.
    if (!WARNED.get(caller == null ? source : caller).add("lambdas " + name)) return;
    LOGGER.log(Level.WARNING, () -> ChainWording.lambdaReadsUnseen(name));
  }

  /**
   * Warns, once, that the chain {@code name} runs on the runtime path because no static field of
   * {@code caller} holds it: a generated class belongs to the field whose chain it was generated
   * from, and a chain held in a list, a map, a field of another type or none takes none.
   */
  static void unheldChain(final Class<?> caller, final Class<?> source, final Class<?> target, final String name) {
    warnOnce(
      caller,
      source,
      target,
      "the mapper " + name,
      false,
      PairingMessages.className(source) + " → " + PairingMessages.className(target),
      "no static field of " +
        caller.getName() +
        " typed as a mapper holds it, and the code telescope-codegen generates belongs to the field whose" +
        " chain it was generated from, so it works out each conversion as it runs, which is slower. For generated" +
        " code, declare the chain as the initializer of a static field typed Mapper."
    );
  }

  /**
   * Warns, once, that the chain {@code name} runs on the runtime path because a lambda of its
   * {@code from} captures a value: only the chain written where it runs holds the value, and
   * telescope-codegen generates code for a chain that is a static field's initializer alone.
   */
  static void capturedValue(final Class<?> caller, final Class<?> source, final Class<?> target, final String name) {
    warnOnce(
      caller,
      source,
      target,
      "the mapper " + name,
      false,
      PairingMessages.className(source) + " → " + PairingMessages.className(target),
      "a lambda of its from captures a local value, which only the chain written where it runs holds, so" +
        " telescope-codegen generates no code for it and it works out each conversion as it runs, which is" +
        " slower. For generated code, declare the chain as a static field's initializer and read the value" +
        " from a static field."
    );
  }

  /**
   * Logs, once per class and pair, that {@code subject} runs on the runtime path, saying {@code
   * whyAndFix}.
   */
  private static void warnOnce(
    final Class<?> caller,
    final Class<?> source,
    final Class<?> target,
    final String subject,
    final boolean plural,
    final String pair,
    final String whyAndFix
  ) {
    if (!WARNED.get(caller).add(source.getName() + " -> " + target.getName())) return;
    LOGGER.log(
      Level.WARNING,
      () -> capitalised(subject) + " (" + pair + ") " + (plural ? "run" : "runs") + " on the runtime path: " + whyAndFix
    );
  }

  /**
   * {@code the @Bridge field shop.Mappers.DTO}, its plural, or a field of the class when unnamed.
   */
  private static String bridgedFields(final Class<?> caller, final List<String> names) {
    if (names.isEmpty()) return "a @Bridge field of " + caller.getName();
    final var qualified = new ArrayList<String>();
    for (final var name : names) qualified.add(caller.getName() + "." + name);
    return "the @Bridge " + (names.size() > 1 ? "fields " : "field ") + String.join(" and ", qualified);
  }

  /**
   * Refuses the mapper of {@code subject} when generated code is required, saying {@code why} it
   * would run on the runtime path and the fix.
   */
  private static void refuseIfRequired(final String subject, final String whyAndFix) {
    if (!Boolean.getBoolean(BridgeRegistry.REQUIRE_GENERATED)) return;
    throw new IllegalStateException(PairingMessages.requireGeneratedRefusal(subject, whyAndFix));
  }

  private static String capitalised(final String text) {
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }
}

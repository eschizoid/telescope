package io.github.eschizoid.telescope.internal;

import io.github.eschizoid.telescope.internal.optics.Getter;
import io.github.eschizoid.telescope.internal.optics.Lens;
import io.github.eschizoid.telescope.internal.pairing.BeanWriteStrategy;
import io.github.eschizoid.telescope.internal.pairing.CollectionLinks;
import io.github.eschizoid.telescope.internal.pairing.CollectionWrites;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PairingRules;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.SetterFit;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ObjIntConsumer;
import java.util.function.ObjLongConsumer;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

/**
 * Reflection-based machinery for navigating and constructing JavaBeans-style POJOs. Powers {@code
 * io.github.eschizoid.telescope.Telescope.ofBean(...)} (runtime navigation), {@code
 * Telescope.mapper(A.class, B.class, ...)} and its siblings when either side is a POJO, and the
 * {@code Mapping.writeBean(target, strategy)} explicit-strategy escape hatch.
 *
 * <p><b>Read direction (POJO &rarr; record/Map).</b> Getters are discovered by convention — a
 * no-arg {@code getX()} with a non-void return, or {@code isX()} returning {@code boolean}/ {@code
 * Boolean} — and {@code X} is decapitalized to a property name by the shared {@code PropertyNames}
 * rule. This deliberately avoids {@code java.beans.Introspector} so the library keeps zero
 * dependencies ({@code Introspector} lives in the {@code java.desktop} module). The discovered
 * getter map is cached per class via {@link ClassValue}. Alongside the {@link Method} cache, a
 * sibling {@link ClassValue} caches one {@link Function Function&lt;Object, Object&gt;} per
 * property, built once via {@link LambdaMetafactory} from the resolved accessor — the metafactory
 * synthesizes a {@link Function}-implementing class whose {@code apply(Object)} directly calls the
 * getter and auto-boxes any primitive return, so the hot path never touches {@link Method#invoke}.
 * The lattice-primitive read for one property is {@link #getter(Class, String)} — a {@link Getter
 * Getter&lt;P, Object&gt;} whose body delegates to the cached {@link Function} and allocates a
 * fresh capturing lambda per call (the lattice-shape entry for composing the read with other
 * optics). {@link #readProperty} is the hot-path shortcut that calls the cached {@link Function}
 * directly, skipping the per-call lambda allocation — preferred from inner loops (e.g. {@code
 * Reflective.structuralIso(...).from(...)} reads every property of a target).
 *
 * <p><b>Write direction (Map/record &rarr; POJO).</b> Three strategies behind the sealed {@link
 * BeanWriter} — {@link BuilderWriter}, {@link SettersWriter}, {@link ConstructorWriter} — chosen by
 * {@link #autoWriter} or selected explicitly by a {@code Mapping.writeBean(target, strategy)} row
 * passed to {@code Telescope.mapper(...)}. Each one writes through a member the class declares for
 * writing; none injects a value into a private field.
 */
public final class Beans {

  private Beans() {}

  /**
   * The value of a property a bean built through its setters leaves unwritten while it is built,
   * since a mapper writes it into the bean in place afterwards: its setter is not called.
   */
  public static final Object UNWRITTEN = new Object();

  private static final ReflectionProps PROPS = new ReflectionProps();

  private static final PairingRules<Type> RULES = new PairingRules<>(PROPS);

  // Per-class cache of each property's setter choice, filled one property at a time as a write
  // path asks for it, so a lens checking its property on every write pays one map lookup.
  private static final ClassValue<Map<String, SetterChoice>> SETTER_CHOICES = new ClassValue<>() {
    @Override
    protected Map<String, SetterChoice> computeValue(final Class<?> type) {
      return new ConcurrentHashMap<>();
    }
  };

  // ClassValue is the JDK-provided cache that genuinely permits class unloading: the entry is held
  // off-heap from the Class, so a cached value (which strongly references reflective members and
  // therefore the Class itself) cannot prevent its key from becoming unreachable. WeakHashMap
  // wouldn't work here — its strong values would chain back to the weak key, keeping the entry
  // alive. ClassValue is threadsafe by construction. Both the per-class getter map and the
  // auto-writer use it for the same reason — keep classloader-unload behavior consistent.
  private static final ClassValue<Map<String, Method>> GETTERS = new ClassValue<>() {
    @Override
    protected Map<String, Method> computeValue(final Class<?> type) {
      return scanGetters(type);
    }
  };

  // Sibling cache: one LambdaMetafactory-built Function<Object, Object> per property, derived from
  // the GETTERS map on first miss. Same ClassValue rationale as GETTERS / AUTO_WRITER_CACHE — the
  // value strongly references reflective members + synthetic-class function instances; ClassValue
  // is the JDK-native pattern for class-keyed caches that doesn't pin the class through the value
  // chain. After build, dispatch is a single virtual call the JIT inlines — no Method.invoke, no
  // per-call argument array, no access-check.
  private static final ClassValue<Map<String, Function<Object, Object>>> GETTER_INVOKERS = new ClassValue<>() {
    @Override
    protected Map<String, Function<Object, Object>> computeValue(final Class<?> type) {
      return buildGetterInvokers(type, GETTERS.get(type));
    }
  };

  // Per-class setter-invoker cache for {@link #capturedWriter}. Mirrors the GETTER_INVOKERS
  // shape: ClassValue at the class layer, ConcurrentHashMap at the per-property layer for lazy
  // single-property resolution (one Method scan + LMF compile per (cls, name) the in-place
  // mutation path actually visits). Separate from SettersWriter's per-instance setterInvokers
  // because binding a writer for in-place mutation needs setters but no no-arg constructor — the
  // caller supplies the already-constructed target.
  private static final ClassValue<Map<String, BiConsumer<Object, Object>>> SETTER_INVOKERS = new ClassValue<>() {
    @Override
    protected Map<String, BiConsumer<Object, Object>> computeValue(final Class<?> type) {
      return new ConcurrentHashMap<>();
    }
  };

  // (Class, Throwable) -> Object == constructorFailed. Bound into a composed constructor's handler.
  private static final MethodHandle CONSTRUCTOR_FAILED;
  // (BuilderWriter, Object) -> Object == BuilderWriter.verifyBuilt. Filters a composed build()'s
  // return value.
  private static final MethodHandle VERIFY_BUILT;

  static {
    final var lookup = MethodHandles.lookup();
    try {
      CONSTRUCTOR_FAILED = lookup.findStatic(
        Beans.class,
        "constructorFailed",
        MethodType.methodType(Object.class, Class.class, Throwable.class)
      );
      VERIFY_BUILT = lookup.findVirtual(
        BuilderWriter.class,
        "verifyBuilt",
        MethodType.methodType(Object.class, Object.class)
      );
    } catch (final ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private static final ClassValue<BeanWriter<?>> AUTO_WRITER_CACHE = new ClassValue<>() {
    @Override
    protected BeanWriter<?> computeValue(final Class<?> type) {
      return computeAutoWriter(type);
    }
  };

  // Raw, primitive-typed handles for the MethodHandle-combinator assembly path (MhIso) — the bean
  // mirror of Records.RecordInfo's accessorHandles / ctorHandle. Unlike GETTER_INVOKERS /
  // SETTER_INVOKERS (typed Function / BiConsumer, which box every primitive), these keep the real
  // getter/setter/constructor signatures so a composed (S) -> BeanT handle stays unboxed end to
  // end.
  // Same ClassValue rationale as the sibling caches — the value strongly references reflective
  // members; ClassValue keeps it off-heap from the Class so the key can still unload.
  private static final ClassValue<BeanMhInfo> BEAN_MH_INFO = new ClassValue<>() {
    @Override
    protected BeanMhInfo computeValue(final Class<?> type) {
      return BeanMhInfo.of(type);
    }
  };

  /**
   * Per-class cached {@link Supplier} that returns a fresh allocation of {@code cls}: tries a
   * public no-arg constructor first, then a public static {@code builder().build()} pair, and
   * finally yields {@code null} if neither shape works. Used by {@code DeepMap} for intermediate
   * bean allocations during recursive default-tree materialisation. LMF-cached so the per-call cost
   * is one virtual {@code Supplier.get()} regardless of which shape applies — no per-call {@code
   * Class.getDeclaredConstructor} / {@code Method.getMethod("build")} reflection.
   */
  private static final ClassValue<Supplier<Object>> INTERMEDIATE_ALLOCATORS = new ClassValue<>() {
    @Override
    protected Supplier<Object> computeValue(final Class<?> type) {
      return computeIntermediateAllocator(type);
    }
  };

  /**
   * Public, cached entry point for intermediate bean allocation during recursive default-tree
   * materialisation in {@code DeepMap.recursiveDefault}. Returns a {@link Supplier} that yields a
   * fresh instance via either a public no-arg constructor or a public static {@code
   * builder().build()} pair; yields {@code null} when neither shape works. Cached per class via
   * {@link ClassValue} — the per-call cost is one virtual {@code Supplier.get()}.
   */
  public static Supplier<Object> intermediateAllocator(final Class<?> cls) {
    return INTERMEDIATE_ALLOCATORS.get(cls);
  }

  private static Supplier<Object> computeIntermediateAllocator(final Class<?> type) {
    // An abstract class has no instance to make, but it declares constructors like any other and
    // they bind like any other -- so a supplier built from one raises InstantiationError the first
    // time anything calls it, turning "can this be allocated?" from a question with the answer no
    // into a linkage error thrown out of whoever asked.
    //
    // That is true of the constructor arm alone. A static builder() on an abstract class returns a
    // builder whose build() returns something concrete, so the second arm below allocates for such
    // a type perfectly well and this must not reach over it.
    if (!Modifier.isAbstract(type.getModifiers())) {
      // Try a public no-arg ctor first — matches DeepMap.recursiveDefault's prior strategy.
      try {
        final var ctor = type.getDeclaredConstructor();
        if (Modifier.isPublic(ctor.getModifiers())) {
          final var lookup = ModuleAccess.privateLookupIn(type);
          return buildCtorSupplier(type, ctor, lookup);
        }
      } catch (final NoSuchMethodException ignored) {
        // No no-arg ctor at all — try the builder pattern.
      } catch (final IllegalAccessException e) {
        // privateLookupIn is refused by a module that does not open itself to us, and java.base is
        // the one every JDK container declaration runs into. Calling a public constructor does not
        // need private access; only binding one through LambdaMetafactory does. So bind a handle.
        final var viaPublicLookup = publicCtorSupplier(type);
        if (viaPublicLookup != null) return viaPublicLookup;
      }
    }
    try {
      final var builderMethod = type.getMethod("builder");
      if (
        Modifier.isStatic(builderMethod.getModifiers()) &&
        Modifier.isPublic(builderMethod.getModifiers()) &&
        builderRoute(builderMethod)
      ) {
        return builderDefaultSupplier(type, builderMethod);
      }
    } catch (final NoSuchMethodException ignored) {
      // No static builder() — fall through to the null supplier.
    }
    return () -> null;
  }

  /**
   * Whether {@code builderMethod}, a public static {@code builder()}, is a route code outside the
   * builder's class can take: no class the type it returns is nested in is private, since no code
   * outside them, generated or written by hand, can call {@code build()} on it. What {@code
   * build()} gives is checked where it is given, by the allocation that calls it.
   */
  private static boolean builderRoute(final Method builderMethod) {
    for (var c = builderMethod.getReturnType(); c != null; c = c.getEnclosingClass()) {
      if (Modifier.isPrivate(c.getModifiers())) return false;
    }
    return true;
  }

  /**
   * A public no-argument constructor reached through the public lookup, or {@code null} when there
   * is not one. The handle is invoked directly rather than bridged through {@link
   * LambdaMetafactory}, which requires a lookup holding private access the public lookup does not
   * have.
   *
   * <p>What lands here is every type whose module declines {@code privateLookupIn}, which is every
   * platform container — {@code ArrayList} and {@code LinkedHashMap} among them, named by a
   * hard-coded allocator elsewhere and still arriving here whenever they are reached by a route
   * that asks this method rather than that table.
   *
   * <p>Under a native image such a constructor needs reachability metadata, where a hard-coded
   * allocator needs none. A missing-registration error is deliberately not caught: it names the
   * class the image was built without, which is worth more to an adopter than this method's
   * fallthrough.
   */
  private static Supplier<Object> publicCtorSupplier(final Class<?> type) {
    try {
      return MhAccessors.supplier(
        MethodHandles.publicLookup().findConstructor(type, MethodType.methodType(void.class))
      );
    } catch (final NoSuchMethodException | IllegalAccessException e) {
      return null;
    }
  }

  /**
   * A handle on {@code type}'s public constructor taking exactly {@code parameters}, or {@code
   * null} when it declares none that can be bound.
   *
   * <p>It is bound the way {@link #intermediateAllocator} binds the no-argument constructor, so a
   * class whose no-argument constructor is reached has its other public constructors reached too: a
   * private lookup in the class's own module, which reaches a public constructor on a class that is
   * not itself public, and the public lookup where that module declines one, which is how a {@code
   * java.base} class is reached.
   */
  public static MethodHandle publicConstructor(final Class<?> type, final Class<?>... parameters) {
    final Constructor<?> ctor;
    try {
      ctor = type.getConstructor(parameters);
    } catch (final NoSuchMethodException e) {
      return null;
    }
    try {
      return ModuleAccess.privateLookupIn(type).unreflectConstructor(ctor);
    } catch (final IllegalAccessException privateRefused) {
      try {
        return MethodHandles.publicLookup().unreflectConstructor(ctor);
      } catch (final IllegalAccessException publicRefused) {
        return null;
      }
    }
  }

  /**
   * A supplier calling {@code type}'s declared no-argument constructor, whatever its access, or
   * {@code null} when there is none or it cannot be bound. Which constructors a rebuild may call is
   * the shared allocation rules' decision; this only makes the call.
   *
   * <p>It is bound through a private lookup in the class's own module, which reaches a constructor
   * of any access on a class that is not public, and through the public lookup where that module
   * declines, which reaches a public constructor of a {@code java.base} class. Cached per class, so
   * the decision being asked twice binds the constructor once.
   */
  public static Supplier<Object> noArgConstructor(final Class<?> type) {
    return NO_ARG_CONSTRUCTORS.get(type).orElse(null);
  }

  private static final ClassValue<Optional<Supplier<Object>>> NO_ARG_CONSTRUCTORS = new ClassValue<>() {
    @Override
    protected Optional<Supplier<Object>> computeValue(final Class<?> type) {
      return Optional.ofNullable(computeNoArgConstructor(type));
    }
  };

  private static Supplier<Object> computeNoArgConstructor(final Class<?> type) {
    if (type.isInterface() || Modifier.isAbstract(type.getModifiers())) return null;
    final Constructor<?> ctor;
    try {
      ctor = type.getDeclaredConstructor();
    } catch (final NoSuchMethodException e) {
      return null;
    }
    try {
      return buildCtorSupplier(type, ctor, ModuleAccess.privateLookupIn(type));
    } catch (final IllegalAccessException e) {
      return Modifier.isPublic(ctor.getModifiers()) ? publicCtorSupplier(type) : null;
    }
  }

  @SuppressWarnings("unchecked")
  private static Supplier<Object> builderDefaultSupplier(final Class<?> type, final Method builderMethod) {
    try {
      // A private lookup reaches the user's builder method across JPMS module and package
      // boundaries, once the user's package is open to this module (the same requirement as the
      // rest of the runtime path); without that, the lookup throws IllegalAccessException and we
      // fall through to the null supplier.
      final var lookup = ModuleAccess.privateLookupIn(type);
      final var builderHandle = lookup.unreflect(builderMethod);
      final var builderReturnType = builderMethod.getReturnType();
      final var buildMethod = builderReturnType.getMethod("build");
      // The Builder class itself usually lives in the same package as `type`, but for nested
      // builders (Builder is an inner class of the enclosing type) the same lookup already
      // covers it. For builders in different packages we'd need a second privateLookupIn keyed
      // on the builder class; the tests cover the common nested-Builder shape that the same
      // lookup handles.
      final var buildLookup = builderReturnType == type ? lookup : ModuleAccess.privateLookupIn(builderReturnType);
      final var buildHandle = buildLookup.unreflect(buildMethod);
      // Native-image: MethodHandle closures for both halves (no runtime class synthesis, see
      // MhAccessors); stock JVM: the LambdaMetafactory bridges.
      final var builderSpinner = ModuleAccess.spinner(lookup, builderMethod);
      final var buildSpinner = ModuleAccess.spinner(buildLookup, buildMethod);
      if (builderSpinner == null || buildSpinner == null) {
        final var mhBuilderFn = MhAccessors.supplier(builderHandle);
        final var mhBuildFn = MhAccessors.function(buildHandle);
        return () -> mhBuildFn.apply(mhBuilderFn.get());
      }
      final var builderCallSite = LambdaMetafactory.metafactory(
        builderSpinner,
        "get",
        MethodType.methodType(Supplier.class),
        MethodType.methodType(Object.class),
        builderHandle,
        MethodType.methodType(builderReturnType)
      );
      final var builderFn = (Supplier<Object>) builderCallSite.getTarget().invoke();
      final var buildCallSite = LambdaMetafactory.metafactory(
        buildSpinner,
        "apply",
        MethodType.methodType(Function.class),
        MethodType.methodType(Object.class, Object.class),
        buildHandle,
        MethodType.methodType(buildMethod.getReturnType(), builderReturnType)
      );
      final var buildFn = (Function<Object, Object>) buildCallSite.getTarget().invoke();
      return () -> buildFn.apply(builderFn.get());
    } catch (final Throwable t) {
      // If we can't bind either half of the chain, yield null instead of failing eagerly — the
      // caller (DeepMap.recursiveDefault) treats null as "no intermediate available" and skips
      // that branch of the default tree.
      return () -> null;
    }
  }

  /**
   * Build an LMF-bound no-arg constructor as a {@link Supplier} — the hot-path construct step of
   * {@link SettersWriter}, kept beside the other LMF builders on this class.
   */
  @SuppressWarnings("unchecked")
  static Supplier<Object> buildCtorSupplier(
    final Class<?> cls,
    final Constructor<?> ctor,
    final MethodHandles.Lookup lookup
  ) {
    try {
      final var handle = lookup.unreflectConstructor(ctor);
      // Native-image path: a MethodHandle closure, no runtime class synthesis — see MhAccessors.
      final var spinner = ModuleAccess.spinner(lookup, ctor);
      if (spinner == null) return MhAccessors.supplier(handle);
      final var callSite = LambdaMetafactory.metafactory(
        spinner,
        "get",
        MethodType.methodType(Supplier.class),
        MethodType.methodType(Object.class),
        handle,
        MethodType.methodType(cls)
      );
      return (Supplier<Object>) callSite.getTarget().invoke();
    } catch (final Throwable t) {
      throw new RuntimeException("Failed to instantiate " + cls.getName(), t);
    }
  }

  /**
   * The class {@code pojo} stands for: the entity class a persistence provider's proxy stands for,
   * as a registered {@link ProxyClasses} resolves it, and otherwise {@code pojo.getClass()}. Used
   * as the cache key for {@link #GETTER_INVOKERS}, so a lazily fetched entity read through bean
   * reflection shares its entity class's entry and its codegen holder instead of keying one of its
   * own on the proxy subclass. With no resolver registered, a proxy is its own class.
   *
   * <p>A resolver answers without initializing the proxy, so this is safe to call before the entity
   * is read. Null for a null {@code pojo}.
   */
  public static Class<?> persistentClassOf(final Object pojo) {
    if (pojo == null) return null;
    return ProxyClasses.classOf(pojo);
  }

  /**
   * The lattice-primitive form of "read one bean property" — a {@link Getter Getter&lt;P,
   * Object&gt;} over the {@code getX()} / {@code isX()} accessor. The underlying read is the {@link
   * LambdaMetafactory}-built {@link Function} from the {@link #GETTER_INVOKERS} ClassValue cache
   * (so the per-class probe is one-shot and per-call dispatch is a single virtual call the JIT
   * inlines — no {@link Method#invoke}, no per-call argument array), but each call to {@code
   * getter(...)} <em>does</em> allocate a fresh capturing lambda — this is the lattice-shape entry
   * point for callers that want to compose a {@code Getter} into other optics. Hot paths that just
   * want the value (e.g. {@link io.github.eschizoid.telescope.internal.Reflective Reflective}'s
   * bean-side {@code read}) should call {@link #readProperty(Object, String)} instead; it calls the
   * cached {@link Function} directly without the lambda allocation.
   *
   * <p>Throws {@link IllegalArgumentException} at build time if the named property has no getter.
   */
  public static <P> Getter<P, Object> getter(final Class<P> beanClass, final String name) {
    final var reader = GETTER_INVOKERS.get(beanClass).get(name);
    if (reader == null) throw new IllegalArgumentException(PairingMessages.noGetter(name, beanClass.getName()));
    return reader::apply;
  }

  /**
   * The raw cached LMF reader {@link Function} for {@code (beanClass, name)} — resolved once and
   * returned directly, with no wrapping capture lambda (unlike {@link #getter}). Lets a hot
   * positional-read loop (e.g. {@code Reflective.positionalReaders} on the {@code
   * Telescope.mapper(...)} assembly path) bind the reader at build time and pay only one virtual
   * {@code Function#apply} dispatch per call, instead of the per-call {@link #persistentClassOf}
   * unwrap + {@link #GETTER_INVOKERS} {@link ClassValue} probe + name&rarr;reader {@code HashMap}
   * lookup that {@link #readProperty(Object, String)} repeats on every read.
   *
   * <p>The reader dispatches {@code invokevirtual} on the getter, so a subtype instance — including
   * a Hibernate proxy that overrides the accessor — still reads correctly even though the reader is
   * bound to {@code beanClass}. The {@code persistentClassOf} unwrap that {@code readProperty}
   * performs exists only to keep {@code GETTER_INVOKERS} from accumulating one cache entry per
   * proxy subclass; binding the reader once for the declared class sidesteps that bloat entirely.
   *
   * <p>Throws {@link IllegalArgumentException} at build time if the named property has no getter.
   */
  public static Function<Object, Object> capturedReader(final Class<?> beanClass, final String name) {
    final var reader = GETTER_INVOKERS.get(beanClass).get(name);
    if (reader == null) throw new IllegalArgumentException(PairingMessages.noGetter(name, beanClass.getName()));
    return reader;
  }

  /**
   * The copy of a primitive property {@code name} from a {@code readClass} value into a {@code
   * writeClass} one that passes the value from getter to setter unboxed, or null where the caller
   * is to read and write the value itself: either accessor is missing, the setter takes a type
   * other than the getter returns, the setter cannot take a value of the property's type, or the
   * property is a reference, which no boxing touches.
   *
   * <p>On the JVM the getter and setter are {@code LambdaMetafactory}-built functions of the JDK's
   * primitive shapes, {@code ToIntFunction} and {@code ObjIntConsumer} and their {@code long} and
   * {@code double} siblings, so the JIT inlines through them; a {@code boolean}, {@code byte},
   * {@code short}, {@code char} or {@code float} property has no such shape and answers null, its
   * value boxed by the caller's reader, to a cached instance for a {@code boolean} or a {@code
   * byte}. Inside a native image, which spins no class, and where a member's module leaves no
   * lookup to spin in, the two are one composed {@code MethodHandle} closure, as every accessor
   * there is.
   *
   * @param readClass the class of the value read from
   * @param writeClass the class of the value written into
   * @param name the property
   * @return the copy, taking the value written into and the value read from, or null
   */
  @SuppressWarnings("unchecked")
  public static BiConsumer<Object, Object> capturedCopier(
    final Class<?> readClass,
    final Class<?> writeClass,
    final String name
  ) {
    final var getter = GETTERS.get(readClass).get(name);
    final var choice = setterChoice(writeClass, name);
    if (getter == null || choice.method() == null || !choice.fit().reflects()) return null;
    final var setter = choice.method();
    final var type = getter.getReturnType();
    if (!type.isPrimitive() || type != setter.getParameterTypes()[0]) return null;
    try {
      final var readLookup = privateLookupOrThrow(getter.getDeclaringClass(), readClass, "getter");
      final var writeLookup = privateLookupOrThrow(setter.getDeclaringClass(), writeClass, "setter");
      final var read = readLookup.unreflect(getter);
      final var write = writeLookup.unreflect(setter);
      final var readSpinner = ModuleAccess.spinner(readLookup, getter);
      final var writeSpinner = ModuleAccess.spinner(writeLookup, setter);
      if (readSpinner == null || writeSpinner == null) {
        return MhAccessors.biConsumer(MethodHandles.filterArguments(write, 1, read));
      }
      final var reader = getter.getDeclaringClass();
      final var writer = setter.getDeclaringClass();
      if (type == int.class) {
        final var get = (ToIntFunction<Object>) primitive(
          readSpinner,
          read,
          ToIntFunction.class,
          "applyAsInt",
          int.class,
          reader
        );
        final var set = (ObjIntConsumer<Object>) primitiveSetter(
          writeSpinner,
          write,
          ObjIntConsumer.class,
          int.class,
          writer
        );
        return (target, from) -> set.accept(target, get.applyAsInt(from));
      }
      if (type == long.class) {
        final var get = (ToLongFunction<Object>) primitive(
          readSpinner,
          read,
          ToLongFunction.class,
          "applyAsLong",
          long.class,
          reader
        );
        final var set = (ObjLongConsumer<Object>) primitiveSetter(
          writeSpinner,
          write,
          ObjLongConsumer.class,
          long.class,
          writer
        );
        return (target, from) -> set.accept(target, get.applyAsLong(from));
      }
      if (type == double.class) {
        final var get = (ToDoubleFunction<Object>) primitive(
          readSpinner,
          read,
          ToDoubleFunction.class,
          "applyAsDouble",
          double.class,
          reader
        );
        final var set = (ObjDoubleConsumer<Object>) primitiveSetter(
          writeSpinner,
          write,
          ObjDoubleConsumer.class,
          double.class,
          writer
        );
        return (target, from) -> set.accept(target, get.applyAsDouble(from));
      }
      return null;
    } catch (final IllegalStateException unreachable) {
      return null;
    } catch (final Throwable unbound) {
      throw new IllegalStateException("Failed to bind the copy of '" + name + "' on " + writeClass.getName(), unbound);
    }
  }

  /**
   * A getter returning {@code primitive}, spun as the JDK's {@code shape}, whose method is {@code
   * method}.
   */
  private static Object primitive(
    final MethodHandles.Lookup spinner,
    final MethodHandle handle,
    final Class<?> shape,
    final String method,
    final Class<?> primitive,
    final Class<?> declaring
  ) throws Throwable {
    return LambdaMetafactory.metafactory(
      spinner,
      method,
      MethodType.methodType(shape),
      MethodType.methodType(primitive, Object.class),
      handle,
      MethodType.methodType(primitive, declaring)
    )
      .getTarget()
      .invoke();
  }

  /**
   * A setter taking {@code primitive}, spun as the JDK's {@code shape}, whose method is {@code
   * accept}.
   */
  private static Object primitiveSetter(
    final MethodHandles.Lookup spinner,
    final MethodHandle handle,
    final Class<?> shape,
    final Class<?> primitive,
    final Class<?> declaring
  ) throws Throwable {
    return LambdaMetafactory.metafactory(
      spinner,
      "accept",
      MethodType.methodType(shape),
      MethodType.methodType(void.class, Object.class, primitive),
      handle,
      MethodType.methodType(void.class, declaring, primitive)
    )
      .getTarget()
      .invoke();
  }

  /**
   * Write-side sibling of {@link #capturedReader}: the cached {@link BiConsumer} for one property,
   * resolved once so a caller writing the same property repeatedly pays the {@link ClassValue}
   * probe and the name lookup at bind time rather than per write. Dispatch is a {@link
   * LambdaMetafactory}-bound {@link BiConsumer} the JIT inlines — no {@link Method#invoke}, no
   * per-call argument array. For a primitive-typed property that bound writer is wrapped in a null
   * guard, so a null value is skipped rather than unboxed and the target property keeps its current
   * value.
   *
   * <p>Used by {@code TwoWayMapper.into(target, source)} — the {@code @MappingTarget} equivalent —
   * for in-place mutation of an existing target. Unlike {@link #settersWriter(Class)} it does NOT
   * require a no-arg constructor: the caller supplies the already-constructed target, so only the
   * setters need to be public.
   *
   * <p>Null where {@code beanClass} has no setter that takes a value of the property's own type, so
   * the property cannot be written in place. Unlike {@link #capturedReader} this does not throw:
   * the caller names the property in its own refusal.
   *
   * <p>Pass the class the write will actually target. Binding to a declared supertype misses a
   * property whose setter exists only on the concrete subclass, which is the ordinary shape for an
   * entity hierarchy.
   *
   * @throws IllegalStateException via {@link MethodHandles#privateLookupIn} when the setter's
   *     declaring class lives in a closed-package module without an {@code opens} directive
   */
  public static BiConsumer<Object, Object> capturedWriter(final Class<?> beanClass, final String name) {
    final var choice = setterChoice(beanClass, name);
    if (choice.method() == null || !choice.fit().reflects()) return null;
    return SETTER_INVOKERS.get(beanClass).computeIfAbsent(name, n -> buildSetterInvoker(beanClass, n));
  }

  /**
   * Read a bean property by name via its {@code getX()} / {@code isX()} accessor. Throws if no
   * getter matches {@code name}.
   *
   * <p>Calls the cached {@link Function} directly rather than routing through {@link #getter} — the
   * latter allocates a capturing lambda per call, which matters in hot loops (e.g. {@code
   * Reflective.structuralIso(...).from(...)} reads every property of a target). The underlying
   * function is built once per {@code (beanClass, property)} via {@link LambdaMetafactory} and
   * cached in {@link #GETTER_INVOKERS}; subsequent dispatch is a single virtual call the JIT
   * inlines — no {@link Method#invoke}.
   *
   * <pre>{@code
   * final var name = (String) Beans.readProperty(userPojo, "name"); // userPojo.getName()
   * }</pre>
   */
  public static Object readProperty(final Object pojo, final String name) {
    // Null-source short-circuit: multi-hop telescope paths (e.g.
    // `Telescope.ofBean(Order.class).field(Order::getCustomer).field(Customer::getEmail)`) read
    // each hop through this method. When an intermediate object is null at runtime
    // (`order.getCustomer() == null`), the next hop arrives here with `pojo == null` and the
    // pipeline needs the null to propagate gracefully — same shape as MapStruct's generated
    // `if (source.getCustomer() != null) target.setEmail(source.getCustomer().getEmail())`
    // null-guard. Without this short-circuit, `persistentClassOf(null)` returns null and
    // `ClassValue.get(null)` NPEs.
    if (pojo == null) return null;
    // A proxy a registered resolver knows reads through its entity class's cache entry, not one
    // keyed on the proxy subclass. See persistentClassOf.
    final var beanClass = persistentClassOf(pojo);
    final var reader = GETTER_INVOKERS.get(beanClass).get(name);
    if (reader == null) throw new IllegalArgumentException(PairingMessages.noGetter(name, beanClass.getName()));
    return reader.apply(pojo);
  }

  /**
   * The class a single value is passed to the setter {@link #capturedWriter} writes property {@code
   * name} of {@code cls} through as: its parameter, or the parameter's component where the value
   * reaches a variable-arity setter only as the one element of its array. Null where it writes
   * through none.
   */
  public static Class<?> setterParameter(final Class<?> cls, final String name) {
    final var choice = setterChoice(cls, name);
    if (choice.method() == null || !choice.fit().reflects()) return null;
    final var parameter = choice.method().getParameterTypes()[0];
    return choice.spreads() ? parameter.getComponentType() : parameter;
  }

  @SuppressWarnings("unchecked")
  private static BiConsumer<Object, Object> buildSetterInvoker(final Class<?> cls, final String name) {
    return setterInvoker(cls, name, false);
  }

  /**
   * The writer for property {@code name} of {@code cls} through the setter {@link #setterChoice}
   * picks, or a no-op where there is none. A setter {@link SetterFit#DISJOINT} from the property's
   * type is written through only when {@code anyFit} is true, by a caller that converts its value
   * to the setter's own type.
   */
  @SuppressWarnings("unchecked")
  private static BiConsumer<Object, Object> setterInvoker(final Class<?> cls, final String name, final boolean anyFit) {
    final var choice = setterChoice(cls, name);
    final var setter = choice.method() != null && (anyFit || choice.fit().reflects()) ? choice.method() : null;
    if (setter == null) return (pojo, value) -> {};
    final var declaringClass = setter.getDeclaringClass();
    final var lookup = privateLookupOrThrow(declaringClass, cls, "setter");
    final var paramType = setter.getParameterTypes()[0];
    final var instantiatedParamType = wrap(paramType);
    try {
      final var handle = lookup.unreflect(setter);
      // Native-image path: a MethodHandle closure, no runtime class synthesis — see MhAccessors.
      // asType relaxes the receiver to Object and unboxes a primitive param from the boxed value,
      // matching the auto-unbox the LMF instantiatedMethodType installs below.
      final BiConsumer<Object, Object> base;
      final var spinner = ModuleAccess.spinner(lookup, setter);
      if (spinner == null) {
        base = MhAccessors.biConsumer(handle);
      } else {
        final var callSite = LambdaMetafactory.metafactory(
          spinner,
          "accept",
          MethodType.methodType(BiConsumer.class),
          MethodType.methodType(void.class, Object.class, Object.class),
          handle,
          MethodType.methodType(void.class, declaringClass, instantiatedParamType)
        );
        base = (BiConsumer<Object, Object>) callSite.getTarget().invoke();
      }
      // Same primitive-null guard as SettersWriter: null into a primitive setter must leave the
      // target property unchanged, not NPE at the unbox — TwoWayMapper.into must not crash on the
      // input
      // TwoWayMapper.forward silently defaults (same-mapper symmetry).
      return adapted(base, choice, cls, name);
    } catch (final Throwable t) {
      throw new RuntimeException("Failed to set '" + name + "' on " + cls.getName(), t);
    }
  }

  /**
   * Whether bean {@code cls} has no member that writes property {@code name}: no public setter of
   * its name, no member answering to it on the builder a static {@code builder()} returns, and no
   * public constructor with a parameter of its name. A constructor whose parameter names are not
   * known writes every property when it takes one parameter per property, by position, and none
   * otherwise. Such a property is a getter the class derives from its other state. False for a
   * record, whose canonical constructor writes every component.
   */
  public static boolean noWriteMember(final Class<?> cls, final String name) {
    if (cls.isRecord()) return false;
    if (!setterChoice(cls, name).candidates().isEmpty()) return false;
    final var builderType = builderTypeOf(cls);
    if (builderType != null && builderSetterFor(cls, builderType, name) != null) return false;
    final var arity = propertyNames(cls).length;
    for (final var ctor : cls.getConstructors()) {
      final var names = ParameterNames.of(ctor);
      if (names == null ? ctor.getParameterCount() == arity : Arrays.asList(names).contains(name)) return false;
    }
    return true;
  }

  /**
   * Whether {@code beanClass} exposes a getter for {@code name} (per the {@code getX()} / {@code
   * isX()} scan). Reuses the same cached getter map as {@link #readProperty(Object, String)}.
   */
  public static boolean hasProperty(final Class<?> beanClass, final String name) {
    return getters(beanClass).containsKey(name);
  }

  /**
   * The generic return type of {@code beanClass}'s getter for {@code name} (used by {@code DeepMap}
   * for container shape detection — {@code List<X>}, {@code Map<K, V>}, {@code Optional<X>}).
   *
   * @throws IllegalArgumentException if no getter is found
   */
  public static Type propertyType(final Class<?> beanClass, final String name) {
    final var getter = getters(beanClass).get(name);
    if (getter == null) throw new IllegalArgumentException(PairingMessages.noGetter(name, beanClass.getName()));
    return getter.getGenericReturnType();
  }

  /**
   * {@link #propertyType} as a member of {@code beanClass}. A getter inherited from a generic
   * superclass returns that superclass's type variable, which {@code class Node extends Base<Node>}
   * fixes to {@code Node}; see {@link ReflectionProps#memberOf} for what is left as declared.
   *
   * @throws IllegalArgumentException if no getter is found
   */
  public static Type memberPropertyType(final Class<?> beanClass, final String name) {
    final var getter = getters(beanClass).get(name);
    if (getter == null) throw new IllegalArgumentException(PairingMessages.noGetter(name, beanClass.getName()));
    return PROPS.memberOf(getter.getGenericReturnType(), getter.getDeclaringClass(), beanClass);
  }

  /**
   * A bean property's type as a member of {@code beanClass}, with every type variable its
   * superclass chain passes through read as the variable it is passed as, so a variable {@code
   * beanClass} declares, and its bound, stay in it.
   */
  public static Type resolvedPropertyType(final Class<?> beanClass, final String name) {
    final var resolved = RESOLVED_TYPES.get(beanClass).get(name);
    if (resolved == null) throw new IllegalArgumentException(PairingMessages.noGetter(name, beanClass.getName()));
    return resolved;
  }

  /**
   * Each bean class's {@link #resolvedPropertyType}s by property, read once: a class's getters and
   * the arguments its superclass chain gives them do not change.
   */
  private static final ClassValue<Map<String, Type>> RESOLVED_TYPES = new ClassValue<>() {
    @Override
    protected Map<String, Type> computeValue(final Class<?> type) {
      final var resolved = new HashMap<String, Type>();
      for (final var entry : getters(type).entrySet()) {
        final var getter = entry.getValue();
        resolved.put(
          entry.getKey(),
          PROPS.resolvedMemberOf(getter.getGenericReturnType(), getter.getDeclaringClass(), type)
        );
      }
      return Collections.unmodifiableMap(resolved);
    }
  };

  private static Map<String, Method> getters(final Class<?> cls) {
    return GETTERS.get(cls);
  }

  /**
   * Build one {@link Function} per discovered getter, each a direct getter call that auto-boxes a
   * primitive return, with no {@link Method#invoke}, per-call argument array, or access-check. On a
   * stock JVM each is a {@link LambdaMetafactory}-synthesized class ({@link #lmfGetter}); inside a
   * native image, where runtime class definition is banned, each is a {@link MethodHandle} closure
   * ({@link MhAccessors#function}). Both dispatch as a single virtual call the JIT inlines.
   *
   * <p>JPMS access has the same rules as {@link AccessibleObject#setAccessible(boolean)}: if the
   * bean's package is not {@code opens}-exposed to {@code io.github.eschizoid.telescope}, the
   * {@code privateLookupIn} call will fail with {@link IllegalAccessException}. That's re-thrown as
   * an {@link IllegalStateException} pointing the caller at the {@code opens} directive — the exact
   * same constraint and message shape as Phase 1's record-reader path.
   */
  private static Map<String, Function<Object, Object>> buildGetterInvokers(
    final Class<?> cls,
    final Map<String, Method> getters
  ) {
    if (getters.isEmpty()) return Map.of();
    // Cache one Lookup per declaring class — inherited getters live on a superclass / interface
    // whose package may be in a different module than `cls`. A single lookup keyed to `cls` would
    // fail to unreflect an inherited accessor whose declaring package isn't open to telescope.
    final var lookupByDeclaringClass = new LinkedHashMap<Class<?>, MethodHandles.Lookup>();
    final var invokers = new LinkedHashMap<String, Function<Object, Object>>(getters.size());
    for (final var entry : getters.entrySet()) {
      final var name = entry.getKey();
      final var method = entry.getValue();
      final var declaringClass = method.getDeclaringClass();
      final var lookup = lookupByDeclaringClass.computeIfAbsent(declaringClass, dc ->
        privateLookupOrThrow(dc, cls, "getter")
      );
      try {
        final var handle = lookup.unreflect(method);
        invokers.put(
          name,
          ModuleAccess.spinner(lookup, method) == null
            ? MhAccessors.function(handle)
            : lmfGetter(handle, method, declaringClass, ModuleAccess.spinner(lookup, method))
        );
      } catch (final Throwable t) {
        throw new IllegalStateException("Failed to build getter invoker for " + cls.getName() + "." + name, t);
      }
    }
    return invokers;
  }

  /**
   * JVM hot path: {@link LambdaMetafactory} synthesizes a {@link Function} whose {@code
   * apply(Object)} calls the getter directly and boxes a primitive return. The
   * instantiatedMethodType pins the actual {@code (declaringClass) -> returnType} signature so the
   * metafactory generates the boxing bridge.
   */
  @SuppressWarnings("unchecked")
  private static Function<Object, Object> lmfGetter(
    final MethodHandle handle,
    final Method method,
    final Class<?> declaringClass,
    final MethodHandles.Lookup lookup
  ) throws Throwable {
    final var callSite = LambdaMetafactory.metafactory(
      lookup,
      "apply",
      MethodType.methodType(Function.class),
      MethodType.methodType(Object.class, Object.class),
      handle,
      MethodType.methodType(method.getReturnType(), declaringClass)
    );
    return (Function<Object, Object>) callSite.getTarget().invoke();
  }

  /**
   * Resolve a {@link MethodHandles.Lookup} with private access to {@code declaringClass}, or throw
   * an {@link IllegalStateException} naming the {@code opens} directive that grants it. When {@code
   * declaringClass} is inherited (i.e. differs from {@code ownerClass}), the message points to the
   * declaring class's package — that's the one that needs the {@code opens} directive, not the
   * inheritor.
   */
  private static MethodHandles.Lookup privateLookupOrThrow(
    final Class<?> declaringClass,
    final Class<?> ownerClass,
    final String accessorKind
  ) {
    try {
      return ModuleAccess.privateLookupIn(declaringClass);
    } catch (final IllegalAccessException e) {
      final var inheritedNote =
        declaringClass == ownerClass
          ? ""
          : " (declaring class of an inherited " + accessorKind + " on " + ownerClass.getName() + ")";
      throw new IllegalStateException(
        "Cannot access " +
          declaringClass.getName() +
          inheritedNote +
          " to build its " +
          accessorKind +
          " invokers. " +
          ModuleAccess.opensRemedy(declaringClass),
        e
      );
    }
  }

  /**
   * Box a primitive type to its wrapper; non-primitives pass through unchanged. Required for the
   * LambdaMetafactory {@code instantiatedMethodType}: a SAM parameter typed {@code Object} can't
   * directly match an instantiated primitive {@code int} (validator rejects "int is not a subtype
   * of class java.lang.Object"); the wrapper class is the bridge type, and the metafactory
   * generates the corresponding unbox.
   */
  private static Class<?> wrap(final Class<?> c) {
    if (!c.isPrimitive()) return c;
    if (c == int.class) return Integer.class;
    if (c == long.class) return Long.class;
    if (c == double.class) return Double.class;
    if (c == float.class) return Float.class;
    if (c == boolean.class) return Boolean.class;
    if (c == byte.class) return Byte.class;
    if (c == short.class) return Short.class;
    if (c == char.class) return Character.class;
    if (c == void.class) return Void.class;
    throw new IllegalStateException("Unknown primitive type: " + c);
  }

  private static Map<String, Method> scanGetters(final Class<?> cls) {
    NativeImage.requireRegistered(cls);
    final var map = new LinkedHashMap<String, Method>();
    for (final var m : cls.getMethods()) {
      if (m.getParameterCount() != 0 || m.getDeclaringClass() == Object.class) continue;
      // Static getter-shaped methods (getInstance(), getLogger()) are not bean properties — and
      // scanning one poisons the whole class: the eager LMF invoker build fails on the arity
      // mismatch and takes every property down with it. Bridge/synthetic methods are the erased
      // Object-typed duplicates of generic accessors; keeping them makes the winning method (and
      // therefore the property TYPE) dependent on getMethods() order, which is unspecified.
      if (Modifier.isStatic(m.getModifiers()) || m.isBridge() || m.isSynthetic()) continue;
      // Skip inherited methods declared in platform modules (java.*, jdk.*). A class extending
      // ArrayList would otherwise surface `isEmpty()` → property `empty` and the LMF binder
      // would then fail `privateLookupIn(ArrayList.class)` because `java.base` doesn't grant
      // private lookup to application code. The primary gate lives in DeepMap (Collection/Map
      // subtypes don't recurse at all); this scan-time skip is defence-in-depth for any future
      // caller that touches a JDK-derived class directly.
      final var declaringModule = m.getDeclaringClass().getModule();
      if (declaringModule != null && declaringModule.isNamed()) {
        final var moduleName = declaringModule.getName();
        if (moduleName.startsWith("java.") || moduleName.startsWith("jdk.")) continue;
      }
      final var n = m.getName();
      final var afterGet = PropertyNames.afterGet(n);
      final var afterIs = PropertyNames.afterIs(n);
      final String prop;
      if (afterGet != null && m.getReturnType() != void.class) {
        prop = afterGet;
      } else if (afterIs != null && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
        prop = afterIs;
      } else {
        continue;
      }
      if (!"class".equals(prop) && !map.containsKey(prop)) {
        // No setAccessible(true) here — the stored Method is consulted only for metadata
        // (getGenericReturnType, getName, getDeclaringClass); actual invocation goes through the
        // LMF-built Function in GETTER_INVOKERS, which acquires access via privateLookupIn at
        // build time. A raw setAccessible(true) here would also throw InaccessibleObjectException
        // on JPMS-strict modules that `exports` but do not `opens` their packages — false-negative
        // for a path the LMF route succeeds on.
        map.put(prop, m);
      }
    }
    return inDeclarationOrder(cls, map);
  }

  /**
   * {@code getters} reordered by a rule that holds in every JVM: properties a field of the same
   * name backs, in the order the class and its superclasses declare those fields, the root class
   * first, and then every other property by name.
   *
   * <p>{@code Class.getMethods()} lists methods in no particular order. HotSpot lists them in the
   * order their names were first seen in the JVM, so the same class gives a different order after
   * other code has run. {@code Class.getDeclaredFields()} has no order the specification promises
   * either, but HotSpot returns the class file's order, which javac writes in source order, and
   * that does not change with what ran before. The bridge processor orders a bean's properties by
   * the same rule, so both paths convert them in one order.
   */
  private static Map<String, Method> inDeclarationOrder(final Class<?> cls, final Map<String, Method> getters) {
    final var hierarchy = new ArrayDeque<Class<?>>();
    for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) hierarchy.push(c);
    final var ordered = new LinkedHashMap<String, Method>();
    for (final var c : hierarchy) {
      for (final var field : c.getDeclaredFields()) {
        if (Modifier.isStatic(field.getModifiers())) continue;
        final var getter = getters.get(field.getName());
        if (getter != null) ordered.putIfAbsent(field.getName(), getter);
      }
    }
    getters
      .keySet()
      .stream()
      .filter(name -> !ordered.containsKey(name))
      .sorted()
      .forEach(name -> ordered.put(name, getters.get(name)));
    return ordered;
  }

  private static String capitalize(final String s) {
    return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  /**
   * The property name behind a getter method name: {@code getCity} &rarr; {@code city}, {@code
   * isActive} &rarr; {@code active}. A name without a recognized prefix is returned unchanged. A
   * {@code null} input returns {@code null} — belt-and-suspenders against callers that read a row's
   * source/target field name from a sealed {@code Mapping} variant whose nested-telescope
   * sub-shapes return {@code null} for that field by design (e.g. {@code FromTelescopeTo
   * .sourceField()} returns {@code null} because the source is a nested telescope rather than a
   * flat accessor). The structural fix lives at the {@code DeepMap.populateIso} call site that
   * peels those sub-shapes before normalising; this guard prevents the public {@code
   * Beans.normalize}/{@code propertyOf} surface from NPE-ing if any future caller forgets to peel.
   */
  public static String propertyOf(final String getterName) {
    return PropertyNames.property(getterName);
  }

  /**
   * A strategy for reconstructing a POJO from named values — the reverse (record &rarr; POJO)
   * direction of a bean bridge. Sealed over the three concrete writers; pick one via {@link
   * #settersWriter}, {@link #constructorWriter}, or {@link #builderWriter}.
   *
   * <p>{@code construct(names, valueByName)} contract: the {@code names} array is the source
   * record's component names in component order; for each name the writer pulls its value from
   * {@code valueByName} and feeds it to the chosen mechanism (setter, constructor argument, or
   * builder setter), returning the fully built {@code P}.
   */
  public sealed interface BeanWriter<P> permits ConstructorWriter, BuilderWriter, SettersWriter {
    /** Build a {@code P}, pulling each value in {@code names} from {@code valueByName}. */
    P construct(String[] names, Function<String, Object> valueByName);

    /**
     * Whether {@link #construct} puts the value for property {@code name} into the bean. A getter
     * with no setter, builder method or constructor parameter behind it is readable and not
     * writable: its value is dropped, or never asked for.
     */
    boolean writes(String name);
  }

  /**
   * Strategy: locate the single {@code arity}-parameter constructor and supply its arguments. When
   * its parameter names are known, from {@code -parameters} or from the local variable table a
   * {@code -g} build keeps, and every one is a property of the class, arguments are matched by name
   * (order-independent). When the names are unknown, or none is a property, they fall back to
   * positional ({@code names[i]} for argument {@code i}). Known names only some of which are
   * properties are refused here, when the writer is built. See {@link ConstructorWriter}.
   */
  public static <P> BeanWriter<P> constructorWriter(final Class<P> pojoClass, final int arity) {
    return new ConstructorWriter<>(pojoClass, arity);
  }

  /**
   * Strategy: call the static {@code builder()} factory, invoke a single-arg setter per name, then
   * {@code build()}. See {@link BuilderWriter}.
   */
  public static <P> BeanWriter<P> builderWriter(final Class<P> pojoClass) {
    return new BuilderWriter<>(pojoClass);
  }

  /**
   * Strategy: invoke the no-arg constructor, then call a public {@code setX(value)} setter per
   * name. Name-based and public-member only (no {@code setAccessible} on fields, so no {@code
   * opens} needed) — the natural rebuild strategy for classic JavaBeans.
   */
  public static <P> BeanWriter<P> settersWriter(final Class<P> pojoClass) {
    return new SettersWriter<>(pojoClass);
  }

  /**
   * The class {@code writer} puts property {@code name} into the bean as: the constructor
   * parameter's, the builder member's or the setter's, which is what decides whether a null can be
   * written, whatever the getter gives; null where the writer writes no such property.
   */
  public static Class<?> writtenClass(final BeanWriter<?> writer, final String name) {
    return switch (writer) {
      case ConstructorWriter<?> constructor -> constructor.parameterFor(name);
      case BuilderWriter<?> builder -> builder.memberParameter(name);
      case SettersWriter<?> setters -> setterParameter(setters.cls, name);
    };
  }

  /**
   * {@code writer}, a setters writer, filling each property {@code adders} names through that
   * adder, one element at a time, rather than through its setter: the writer a mapper builds an
   * owner with whose collections have adders. Any other writer, and an empty {@code adders}, comes
   * back as it is.
   */
  public static <P> BeanWriter<P> throughAdders(
    final BeanWriter<P> writer,
    final Map<String, BiConsumer<Object, Object>> adders
  ) {
    if (adders.isEmpty() || !(writer instanceof SettersWriter<P> setters)) return writer;
    return new SettersWriter<>(setters, adders);
  }

  /** The strategy {@code writer} builds its bean through. */
  public static BeanWriteStrategy strategyOf(final BeanWriter<?> writer) {
    return switch (writer) {
      case BuilderWriter<?> ignored -> BeanWriteStrategy.BUILDER;
      case ConstructorWriter<?> ignored -> BeanWriteStrategy.CONSTRUCTOR;
      case SettersWriter<?> ignored -> BeanWriteStrategy.SETTERS;
    };
  }

  /** Whether {@code writer} fills any property through an adder. */
  public static boolean fillsThroughAdders(final BeanWriter<?> writer) {
    return writer instanceof SettersWriter<?> setters && !setters.adders.isEmpty();
  }

  /**
   * The adder and remover of one collection property of a class, each bound as a {@code (owner,
   * element) -> void} call and named by its signature as a member of the class, as {@code
   * addLine(OrderLine)}, each null where the class has none or leaves the choice undecided, and
   * what an undecided choice means for a write: its refusal, the warnings a mapper logs and what
   * {@code explain()} adds, as {@link CollectionLinks#members} decides.
   */
  public record Members(
    BiConsumer<Object, Object> adder,
    String adderSignature,
    BiConsumer<Object, Object> remover,
    String removerSignature,
    String refusal,
    List<String> warnings,
    String unused
  ) {
    /** No adder and no remover. */
    public static final Members NONE = new Members(null, null, null, null, null, List.of(), null);
  }

  /**
   * The {@link Members} of collection property {@code name} of {@code cls}; none for a property
   * that is no collection.
   */
  public static Members collectionMembers(final Class<?> cls, final String name) {
    final var found = MEMBERS.get(cls).get(name);
    return found == null ? Members.NONE : found;
  }

  /**
   * The element class of collection property {@code name} of {@code cls}, erased, or null where it
   * is no collection or names no element narrower than {@code Object}.
   */
  public static Class<?> collectionElement(final Class<?> cls, final String name) {
    final var declared = resolvedPropertyType(cls, name);
    if (declared == null || !COLLECTION_WRITES.linked(declared)) return null;
    return COLLECTION_WRITES.elementOf(declared) instanceof Class<?> element ? element : null;
  }

  /**
   * Whether property {@code name} of bean {@code element} has a public setter that takes an {@code
   * owner}.
   */
  public static boolean setterTakes(final Class<?> element, final String name, final Class<?> owner) {
    if (element.isRecord()) return false;
    for (final var setter : propertySetters(element, name)) {
      if (setter.getParameterTypes()[0].isAssignableFrom(owner)) return true;
    }
    return false;
  }

  /** The decision for {@code into} and the members of a collection, over reflection handles. */
  private static final CollectionWrites<Type> COLLECTION_WRITES = new CollectionWrites<>(new ReflectionProps());

  /**
   * Whether {@code into} refills property {@code name} of {@code cls} in the container the target
   * holds rather than writing it through its setter.
   */
  public static boolean refilledInPlace(final Class<?> cls, final String name) {
    return COLLECTION_WRITES.refilledInPlace(resolvedPropertyType(cls, name));
  }

  private static final ClassValue<Map<String, Members>> MEMBERS = new ClassValue<>() {
    @Override
    protected Map<String, Members> computeValue(final Class<?> type) {
      return computeMembers(type);
    }
  };

  private static Map<String, Members> computeMembers(final Class<?> cls) {
    if (cls.isRecord() || cls.isInterface() || cls.isEnum()) return Map.of();
    final var collections = new ArrayList<CollectionLinks.Collection<Class<?>>>();
    for (final var name : propertyNames(cls)) {
      final var declared = resolvedPropertyType(cls, name);
      if (declared == null || !COLLECTION_WRITES.linked(declared)) continue;
      final Class<?> element = COLLECTION_WRITES.elementOf(declared) instanceof Class<?> c ? c : null;
      collections.add(new CollectionLinks.Collection<>(name, element, !propertySetters(cls, name).isEmpty()));
    }
    if (collections.isEmpty()) return Map.of();
    final var methods = new ArrayList<CollectionLinks.Method<Method, Class<?>>>();
    final var parameters = new HashMap<Method, Class<?>>();
    for (final var method : cls.getMethods()) {
      if (
        method.getParameterCount() != 1 ||
        Modifier.isStatic(method.getModifiers()) ||
        method.isBridge() ||
        method.getParameterTypes()[0].isPrimitive()
      ) {
        continue;
      }
      // An inherited method of a generic superclass takes the class the owner gives its type
      // variable, as the processor sees it as a member of the owner.
      final var parameter = erasureOr(
        PROPS.memberOf(method.getGenericParameterTypes()[0], method.getDeclaringClass(), cls),
        method.getParameterTypes()[0]
      );
      parameters.put(method, parameter);
      methods.add(
        new CollectionLinks.Method<>(method, method.getName(), parameter, returnsOf(cls, method.getReturnType()))
      );
    }
    final var decided = CollectionLinks.members(cls.getSimpleName(), collections, methods, LOADED_CLASSES);
    final var bound = new LinkedHashMap<String, Members>();
    for (final var entry : decided.entrySet()) {
      final var members = entry.getValue();
      final var adder = members.adder();
      final var remover = members.remover();
      bound.put(
        entry.getKey(),
        new Members(
          adder == null ? null : memberInvoker(cls, adder),
          adder == null ? null : signature(adder, parameters.get(adder)),
          remover == null ? null : memberInvoker(cls, remover),
          remover == null ? null : signature(remover, parameters.get(remover)),
          members.refusal(),
          members.warnings(),
          members.unused()
        )
      );
    }
    return Collections.unmodifiableMap(bound);
  }

  /** {@code method}'s name and the simple name of the class it takes, as {@code addLine(Line)}. */
  private static String signature(final Method method, final Class<?> parameter) {
    return method.getName() + "(" + parameter.getSimpleName() + ")";
  }

  /**
   * Whether an element of {@code element} is a value a write hands to the owner's adder and remover
   * even unconverted, as {@link CollectionLinks#isValue} decides.
   */
  public static boolean isValueElement(final Class<?> element) {
    return CollectionLinks.isValue(element.getName(), element.isRecord(), element.isEnum());
  }

  /** What loaded classes answer about one another for {@link CollectionLinks#members}. */
  private static final CollectionLinks.Classes<Class<?>> LOADED_CLASSES = new CollectionLinks.Classes<>() {
    @Override
    public boolean assignable(final Class<?> from, final Class<?> to) {
      return to.isAssignableFrom(from);
    }

    @Override
    public boolean isObject(final Class<?> type) {
      return type == Object.class;
    }

    @Override
    public String simpleName(final Class<?> type) {
      return type.getSimpleName();
    }
  };

  /**
   * Whether a mapper builds {@code cls} through its setters where the shared order passes it over
   * for having no setter: a class with a no-argument constructor and an adder of a collection,
   * which offers the setters strategy as a setter does. The order itself, which a navigator and a
   * binder build by, is not changed.
   */
  public static boolean buildableThroughAdders(final Class<?> cls) {
    if (cls.isRecord() || cls.isInterface() || !hasNoArgConstructor(cls)) return false;
    for (final var members : MEMBERS.get(cls).values()) if (members.adder() != null) return true;
    return false;
  }

  private static CollectionLinks.Returns returnsOf(final Class<?> owner, final Class<?> returned) {
    if (returned == void.class) return CollectionLinks.Returns.VOID;
    if (returned == boolean.class) return CollectionLinks.Returns.BOOLEAN;
    if (returned != Object.class && returned.isAssignableFrom(owner)) return CollectionLinks.Returns.OWNER;
    return CollectionLinks.Returns.OTHER;
  }

  /**
   * {@code member}, an adder or a remover, bound as a {@code (bean, element) -> void} call: a
   * {@link LambdaMetafactory} class on the JVM, a {@link MethodHandle} closure inside a native
   * image. A value the method returns is dropped.
   */
  @SuppressWarnings("unchecked")
  private static BiConsumer<Object, Object> memberInvoker(final Class<?> cls, final Method member) {
    final var declaringClass = member.getDeclaringClass();
    final var lookup = privateLookupOrThrow(declaringClass, cls, "adder");
    try {
      final var handle = lookup.unreflect(member);
      final var spinner = ModuleAccess.spinner(lookup, member);
      if (spinner == null) return MhAccessors.biConsumer(handle);
      final var callSite = LambdaMetafactory.metafactory(
        spinner,
        "accept",
        MethodType.methodType(BiConsumer.class),
        MethodType.methodType(void.class, Object.class, Object.class),
        handle,
        MethodType.methodType(void.class, declaringClass, member.getParameterTypes()[0])
      );
      return (BiConsumer<Object, Object>) callSite.getTarget().invoke();
    } catch (final Throwable t) {
      throw new RuntimeException("Failed to bind '" + member.getName() + "' on " + cls.getName(), t);
    }
  }

  /** Whether {@code writer} fills property {@code name} through an adder rather than a setter. */
  private static boolean byAdder(final BeanWriter<?> writer, final String name) {
    return writer instanceof SettersWriter<?> setters && setters.adders.containsKey(name);
  }

  /** The bean's property names (getter-derived), in discovery order. */
  public static String[] propertyNames(final Class<?> beanClass) {
    return getters(beanClass).keySet().toArray(String[]::new);
  }

  /**
   * The getter {@link #propertyNames} derives property {@code name} of {@code cls} from, or null.
   */
  public static Method propertyGetter(final Class<?> cls, final String name) {
    return getters(cls).get(name);
  }

  /**
   * Every public instance setter named for property {@code name} of {@code cls}: the candidates the
   * writers choose the property's setter from. Empty when there is none.
   */
  public static List<Method> propertySetters(final Class<?> cls, final String name) {
    return setterChoice(cls, name).candidates();
  }

  /**
   * Raw, primitive-typed getter handles for {@code beanClass}, one per property in {@link
   * #propertyNames} order — the read-side input the MethodHandle-combinator assembly path ({@code
   * MhIso}) needs. {@code handles[i]} has type {@code (beanClass) -> propertyType[i]}, unboxed,
   * mirroring {@code Records.RecordInfo.accessorHandles}. The {@link #GETTER_INVOKERS} counterpart
   * is forced to {@code Function<Object, Object>} and boxes; these keep the getter's real return
   * type so a composed conversion stays box-free on same-type slots.
   */
  public static MethodHandle[] beanAccessorHandles(final Class<?> beanClass) {
    return BEAN_MH_INFO.get(beanClass).accessorHandles();
  }

  /**
   * Raw no-arg constructor handle {@code () -> beanClass} for the MethodHandle-combinator setter
   * fold. Present only when {@code beanClass} has a no-arg constructor — {@code MhIso.supports}
   * gates on {@link #isSetterConstructible} first, so callers never reach here for a bean without
   * one.
   */
  public static MethodHandle beanNoArgCtorHandle(final Class<?> beanClass) {
    return BEAN_MH_INFO.get(beanClass).noArgCtorHandle();
  }

  /**
   * Raw setter handle {@code (beanClass, propertyType) -> void} for the property named {@code
   * name}, or {@code null} when the property has no public single-arg {@code setX} setter. Used by
   * the MethodHandle-combinator setter fold on a bean-target conversion; the value keeps the
   * setter's real parameter type so a same-type slot writes unboxed.
   */
  public static MethodHandle beanSetterHandle(final Class<?> beanClass, final String name) {
    return BEAN_MH_INFO.get(beanClass).setterHandle(name);
  }

  /**
   * Whether {@code beanClass} can be constructed by the MethodHandle-combinator setter fold: it has
   * a no-arg constructor and a public single-arg {@code setX} setter for every property in {@code
   * requiredProperties}. Consulted by {@code MhIso.supports} as a build-time shape decision — a
   * bean that needs a builder or a constructor (no no-arg ctor, or a mapped property with no
   * setter) returns {@code false} and routes to the array leaf instead. No runtime fallback.
   */
  public static boolean isSetterConstructible(final Class<?> beanClass, final String[] requiredProperties) {
    if (!hasNoArgConstructor(beanClass)) return false;
    final var info = BEAN_MH_INFO.get(beanClass);
    for (final var name : requiredProperties) {
      if (info.setterHandle(name) == null) return false;
    }
    return true;
  }

  /**
   * Pick a <em>name-based</em> write strategy for {@code cls}, in the order {@link
   * BeanWriteStrategy#AUTO_ORDER} gives: a static {@code builder()}, then a single public all-args
   * constructor whose parameter names are known, so its arguments can be matched by name without
   * positional ambiguity, then a no-arg constructor with setters. The names come from {@code
   * -parameters}, or from the constructor's local variable table in a class compiled with {@code
   * -g}. The generated bridges and navigators take the same order, so a bean offering several of
   * these is built the same way on both paths. The result is cached per class.
   *
   * <p>A builder is passed over when it has no member for a property the next available strategy
   * writes — every property when there is a name-matched constructor, else every property a public
   * setter writes — since it skips that property silently and would lose a value the other strategy
   * keeps; and when one of its members answers to a property by name but cannot take a value of the
   * property's type, since every write through it would then fail. {@link BeanWriteStrategy} holds
   * this rule for every path.
   *
   * <p>Used by both the record-less POJO APIs ({@code Telescope.ofBean}) and by the deep mapping
   * path when no explicit {@code writeBean} hint applies. Throws {@link IllegalStateException} if
   * none of the strategies applies. A class whose only write path is its private fields — a no-arg
   * constructor and nothing else — is refused, exactly as the {@code @Bridge} processor refuses it:
   * a private field is not part of the class's write contract. An immutable all-args-only POJO
   * compiled with neither {@code -parameters} nor {@code -g}, or running in a native image without
   * {@code -parameters}, is refused too; its escape is a {@code writeBean(target, CONSTRUCTOR)}
   * hint among the mapper's rows.
   */
  @SuppressWarnings("unchecked")
  public static <P> BeanWriter<P> autoWriter(final Class<P> cls) {
    return (BeanWriter<P>) AUTO_WRITER_CACHE.get(cls);
  }

  /**
   * The writer {@link #autoWriter} picks for {@code cls}, or {@code null} where it refuses the
   * class, so the refusal is raised by the construction that asks for the writer rather than here.
   */
  public static BeanWriter<?> autoWriterOrNull(final Class<?> cls) {
    try {
      return autoWriter(cls);
    } catch (final IllegalStateException e) {
      return null;
    }
  }

  /** An unreflect call, which declares the access failure its lookup has already ruled out. */
  private interface Unreflect {
    MethodHandle get() throws IllegalAccessException;
  }

  /**
   * The handle {@code unreflect} produces for a composed build. Every caller passes a lookup from
   * {@link #privateLookupOrThrow}, which has already refused a member it cannot reach with its own
   * diagnostic, so the declared {@link IllegalAccessException} has nothing left to report.
   */
  private static MethodHandle unreflected(final Unreflect unreflect) {
    try {
      return unreflect.get();
    } catch (final IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Throws what {@link ConstructorWriter} throws when its constructor fails: the failure wrapped
   * with the class it was constructing. A composed build calls it from its exception handler so the
   * two report a failing constructor the same way.
   */
  static Object constructorFailed(final Class<?> cls, final Throwable failure) {
    throw new RuntimeException("Failed to construct " + cls.getName() + " via its constructor", failure);
  }

  private static <P> BeanWriter<P> computeAutoWriter(final Class<P> cls) {
    final var props = propertyNames(cls);
    final var sole = solePublicConstructor(cls, props.length);
    // Refuse to silently use positional fallback: getter-iteration order is not guaranteed to match
    // constructor parameter order. Requiring known parameter names yields named matching and
    // eliminates the silent-data-shuffle hazard the explicit writeBean(...) hint accepts. Also
    // require every ctor parameter name to appear in the getter-derived property set — otherwise
    // `getURL()` → property `"URL"` mismatched against a ctor parameter named `"url"` would
    // silently
    // pass null into the constructor under the lookup `valueByName("url")`.
    final var nameMatchedConstructor = sole != null && allParameterNamesMatchProperties(sole, props);
    final var builderType = builderTypeOf(cls);
    final var chosen = autoStrategy(cls, props, builderType, nameMatchedConstructor);
    if (chosen.isPresent()) {
      return switch (chosen.get()) {
        case BUILDER -> builderWriter(cls);
        case CONSTRUCTOR -> constructorWriter(cls, props.length);
        case SETTERS -> settersWriter(cls);
      };
    }
    // With no public way in, a builder() or a constructor taking every property that only the
    // class's own package calls is taken, in the same order, as a mapper generated into that
    // package takes it; reaching it needs the package open to telescope, as a no-argument
    // constructor of any access does.
    final var packageBuilder = builderType != null ? builderType : packageBuilderTypeOf(cls);
    final var packageConstructor = soleConstructor(cls, props.length);
    final var packageChosen = autoStrategy(
      cls,
      props,
      packageBuilder,
      packageConstructor != null &&
        packageOnly(packageConstructor.getModifiers()) &&
        allParameterNamesMatchProperties(packageConstructor, props)
    );
    if (packageChosen.isPresent() && packageChosen.get() != BeanWriteStrategy.SETTERS) {
      return switch (packageChosen.get()) {
        case BUILDER -> builderWriter(cls);
        default -> constructorWriter(cls, props.length);
      };
    }
    // A usable builder that was passed over with nothing else to fall to: it cannot carry some
    // property, and building through it anyway would drop that property's value without a word.
    if (builderType != null) throw new IllegalStateException(builderCannotCarryMessage(cls, builderType, props));
    // A class that declares a constructor taking arguments has a constructor write path, so it gets
    // the constructor advice below, which names -parameters and the CONSTRUCTOR hint.
    if (hasNoArgConstructor(cls) && !declaresConstructorWithParameters(cls)) {
      throw new IllegalStateException(onlyPrivateFieldsMessage(cls));
    }
    throw new IllegalStateException(PairingMessages.noNameBasedWriteStrategy(cls.getName(), props.length));
  }

  /**
   * The strategy an unhinted rebuild of {@code cls}, with the properties {@code props}, takes,
   * where {@code builderType} is the builder its {@code builder()} returns, or null, and {@code
   * nameMatchedConstructor} says whether a constructor taking the properties by name is one to
   * call.
   */
  private static Optional<BeanWriteStrategy> autoStrategy(
    final Class<?> cls,
    final String[] props,
    final Class<?> builderType,
    final boolean nameMatchedConstructor
  ) {
    return BeanWriteStrategy.auto(
      new BeanWriteStrategy.Shape() {
        @Override
        public List<String> properties() {
          return List.of(props);
        }

        @Override
        public boolean hasBuilder() {
          return builderType != null;
        }

        @Override
        public BeanWriteStrategy.Member builderMember(final String property) {
          final var member = builderSetterFor(cls, builderType, property);
          if (member == null) return BeanWriteStrategy.Member.ABSENT;
          return builderMemberAccepts(member, cls, property)
            ? BeanWriteStrategy.Member.ACCEPTS
            : BeanWriteStrategy.Member.REJECTS;
        }

        @Override
        public boolean hasConstructor() {
          return nameMatchedConstructor;
        }

        @Override
        public boolean hasSetters() {
          return hasNoArgConstructor(cls) && hasAnySetter(cls);
        }

        @Override
        public boolean setterWrites(final String property) {
          return !setterChoice(cls, property).candidates().isEmpty();
        }

        @Override
        public boolean stored(final String property) {
          return declaresInstanceField(cls, property);
        }
      }
    );
  }

  /**
   * Whether {@code modifiers} are neither public nor private: only the member's own package calls
   * it.
   */
  private static boolean packageOnly(final int modifiers) {
    return !Modifier.isPublic(modifiers) && !Modifier.isPrivate(modifiers);
  }

  /** The JLS default of a primitive type, boxed: {@code 0}, {@code false} or {@code '\0'}. */
  private static Object jlsDefault(final Class<?> primitive) {
    return Array.get(Array.newInstance(primitive, 1), 0);
  }

  /** Per parameter, what a null argument becomes: the JLS default for a primitive, else null. */
  private static Object[] nullArguments(final Class<?>[] parameterTypes) {
    final var out = new Object[parameterTypes.length];
    for (var i = 0; i < parameterTypes.length; i++) {
      if (parameterTypes[i].isPrimitive()) out[i] = jlsDefault(parameterTypes[i]);
    }
    return out;
  }

  /**
   * The refusal for a class whose only strategy is a builder that cannot carry every property: one
   * it has no member for, or one whose member cannot take the property's value.
   */
  private static String builderCannotCarryMessage(
    final Class<?> cls,
    final Class<?> builderType,
    final String[] props
  ) {
    final var missing = new ArrayList<String>();
    for (final var property : props) {
      final var member = builderSetterFor(cls, builderType, property);
      final var lost =
        member == null ? declaresInstanceField(cls, property) : !builderMemberAccepts(member, cls, property);
      if (lost) missing.add(property);
    }
    return PairingMessages.builderCannotCarry(cls.getName(), builderType.getName(), missing, cls.getSimpleName());
  }

  /**
   * Whether {@code cls} or a superclass declares a non-final instance field named {@code name}. A
   * final field may be given its value where it is declared, which no write strategy can replace
   * and reflection cannot see, so none is counted.
   */
  private static boolean declaresInstanceField(final Class<?> cls, final String name) {
    for (var c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
      for (final var field : c.getDeclaredFields()) {
        if (!field.getName().equals(name) || Modifier.isStatic(field.getModifiers())) continue;
        return !Modifier.isFinal(field.getModifiers());
      }
    }
    return false;
  }

  private static boolean declaresConstructorWithParameters(final Class<?> cls) {
    for (final var c : cls.getDeclaredConstructors()) if (c.getParameterCount() > 0) return true;
    return false;
  }

  /**
   * The refusal for a class whose only write path is its private fields: a no-arg constructor and
   * no other constructor, no public setter, and no static {@code builder()}.
   */
  private static String onlyPrivateFieldsMessage(final Class<?> cls) {
    return PairingMessages.onlyPrivateFields(cls.getName(), cls.getSimpleName());
  }

  /**
   * Probe for the unique public constructor of {@code arity}. Two passes so the probe matches what
   * {@link ConstructorWriter} actually does: that writer scans {@code getDeclaredConstructors()}
   * (any access) and throws on multiple matches. So a class with one public + one non-public ctor
   * of the requested arity would survive a public-only check but blow up later when {@code
   * ConstructorWriter} sees both. We refuse here in both cases — non-public same-arity sibling or
   * multiple publics — so the auto path stays consistent with its delegate.
   */
  private static <P> Constructor<P> solePublicConstructor(final Class<P> cls, final int arity) {
    var declaredCount = 0;
    for (final var c : cls.getDeclaredConstructors()) if (c.getParameterCount() == arity) declaredCount++;
    if (declaredCount != 1) return null; // ambiguous declared-set, or zero matches
    Constructor<P> found = null;
    for (final var c : cls.getConstructors()) {
      if (c.getParameterCount() != arity) continue;
      @SuppressWarnings("unchecked")
      final var cast = (Constructor<P>) c;
      found = cast;
    }
    return found; // non-null only if the unique declared ctor of that arity is public
  }

  /**
   * The only constructor of {@code arity} {@code cls} declares, whatever its access, or null where
   * it declares none or several.
   */
  private static Constructor<?> soleConstructor(final Class<?> cls, final int arity) {
    Constructor<?> found = null;
    for (final var c : cls.getDeclaredConstructors()) {
      if (c.getParameterCount() != arity) continue;
      if (found != null) return null;
      found = c;
    }
    return found;
  }

  private static boolean allParameterNamesMatchProperties(final Constructor<?> ctor, final String[] propertyNames) {
    final var names = ParameterNames.of(ctor);
    return names != null && new HashSet<>(Arrays.asList(propertyNames)).containsAll(Arrays.asList(names));
  }

  /**
   * A {@link Lens} over a single bean property: {@code get} reads via the getter; {@code
   * set}/{@code modify} rebuild the POJO with that one property replaced (all other getter-exposed
   * properties carried over) via {@code writer}. Immutable — it never mutates {@code source}.
   * Powers {@code Telescope.ofBean(...).field(...)}.
   *
   * <p>The {@code (pojoClass, property)} pair is constant at construction, so the LMF-built {@link
   * Function Function&lt;Object, Object&gt;} reader is resolved <em>once</em> via {@link
   * #GETTER_INVOKERS} and captured by the returned {@code Lens}. Per-call {@code get(source)}
   * dispatches directly through the captured reader — no per-call ClassValue probe, no per-call
   * HashMap lookup. The lens fails fast at build time (rather than at first read) if {@code
   * property} has no getter on {@code pojoClass}.
   *
   * <p>Subclass / proxy polymorphism is preserved through a single-instanceof fast-path: when
   * {@code source.getClass() == pojoClass} the captured reader runs directly; otherwise the call
   * falls through to {@link #readProperty(Object, String)}, which handles both a proxy a registered
   * resolver knows (via {@link #persistentClassOf}) and ordinary subclass instances by looking up
   * the reader for the runtime class. The common monomorphic case (the lens is applied to instances
   * of exactly {@code pojoClass}) avoids both the ClassValue probe and the HashMap lookup the slow
   * path pays. The reads-via-getter terminal in {@code set}/{@code modify} routes through the same
   * fast-path: each off-path carry-over read picks the cached reader straight from the captured
   * map.
   *
   * <pre>{@code
   * final Lens<UserPojo, String> email =
   *     Beans.lens(UserPojo.class, "email", Beans.autoWriter(UserPojo.class));
   * final var updated = email.modify(user, String::toLowerCase); // new UserPojo
   * }</pre>
   */
  public static <P, A> Lens<P, A> lens(final Class<P> pojoClass, final String property, final BeanWriter<P> writer) {
    return beanLens(pojoClass, property, Objects.requireNonNull(writer, "writer"));
  }

  /**
   * The same {@link Lens} as {@link #lens(Class, String, BeanWriter)}, with the writer left to
   * {@link #autoWriter} and resolved on the first {@code set} / {@code modify}, then kept. A read
   * never resolves it, so a class {@link #autoWriter} refuses — one only its private fields could
   * write — can still be read and navigated through, and only a write raises the refusal.
   */
  public static <P, A> Lens<P, A> lens(final Class<P> pojoClass, final String property) {
    return beanLens(pojoClass, property, null);
  }

  // A null `writer` means autoWriter(pojoClass), resolved on the first write.
  private static <P, A> Lens<P, A> beanLens(
    final Class<P> pojoClass,
    final String property,
    final BeanWriter<P> writer
  ) {
    final var names = propertyNames(pojoClass);
    // Capture the full reader map for pojoClass once at construction. The per-property reader is
    // pulled from the same map for both the focused `get` and the off-path carry-over reads in
    // `set`/`modify`, so all dispatch on the fast path is a direct map.apply call — no per-call
    // ClassValue probe, no per-call HashMap lookup against the JDK's per-Class table.
    final var capturedReaders = GETTER_INVOKERS.get(pojoClass);
    final var capturedReader = capturedReaders.get(property);
    if (capturedReader == null) throw new IllegalArgumentException(
      PairingMessages.noGetter(property, pojoClass.getName())
    );
    return new Lens<>() {
      @Override
      @SuppressWarnings("unchecked")
      public A get(final P source) {
        // Fast path: the lens is applied to an instance of exactly pojoClass — dispatch directly
        // through the captured reader. Covers the common monomorphic case (the typical
        // Telescope.ofBean(X.class).field(X::getY) usage) and skips the ClassValue + HashMap probe
        // readProperty would have done.
        if (source != null && source.getClass() == pojoClass) return (A) capturedReader.apply(source);
        // Slow path: subclass instance, or a proxy whose persistent class differs from the
        // runtime class. readProperty handles both correctly via persistentClassOf + the
        // per-class GETTER_INVOKERS cache, so a Lens<User, X> applied to a SuperUser instance still
        // reads the right value (the SuperUser entry is computed once and cached on first miss).
        return (A) readProperty(source, property);
      }

      // Every BeanWriter keeps its state in final fields, so a racing first write that sees this
      // field unset only resolves the same cached autoWriter entry again, and checks it again.
      private BeanWriter<P> resolved;

      @Override
      public P set(final P source, final A value) {
        var w = resolved;
        if (w == null) {
          w = writer == null ? autoWriter(pojoClass) : writer;
          refuseUnwritableFocus(w, pojoClass, property);
          resolved = w;
        }
        return w.construct(names, n -> n.equals(property) ? value : readForRebuild(source, n));
      }

      // modify inherits the Lens default — the writer rebuilds a fresh pojo on null source
      // (readForRebuild + readProperty both short-circuit to null), so the null-tolerant default
      // applies cleanly here without a custom override.

      // Mirrors the get() fast-path for the off-path values the writer needs to copy over.
      // Off-path reads are called once per non-focused property per set/modify, so they benefit
      // from the same capture as the focused read.
      private Object readForRebuild(final P source, final String name) {
        if (source != null && source.getClass() == pojoClass) {
          final var reader = capturedReaders.get(name);
          if (reader == null) throw new IllegalArgumentException(PairingMessages.noGetter(name, pojoClass.getName()));
          return reader.apply(source);
        }
        return readProperty(source, name);
      }
    };
  }

  /**
   * Class-deferred bean lens by property name — the bean-side mirror of {@code
   * Records.fieldLens(String)}. The lens captures only the property name; both the getter and the
   * writer are resolved against the SOURCE's runtime class on each call. Used by {@code
   * Telescope.fieldByName(String)} on a bean Telescope, where the actual POJO class isn't known
   * until call time (the path may have been constructed against a supertype).
   *
   * <p>{@code get} delegates to {@link #readProperty(Object, String)} which already short-circuits
   * on a null source. {@code set} / {@code modify} resolve {@code autoWriter(source.getClass())} at
   * call time and rebuild the source's class with the focused property replaced. Subtype instances
   * are written back as their concrete runtime class, matching the lens-law expectation that {@code
   * set(s, get(s)).equals(s)} round-trips.
   *
   * <p><b>Primitive properties and {@code set(s, null)}:</b> when the focused property is a Java
   * primitive (e.g. {@code int count}), {@code set(s, null)} substitutes the JLS default ({@code 0}
   * / {@code false} / etc.) rather than throwing, whichever writer {@link #autoWriter} picks:
   * {@link SettersWriter} skips a null for a primitive setter, leaving the field at its default,
   * and {@link ConstructorWriter} and {@link BuilderWriter} pass the default to a primitive
   * parameter in place of null. This means the lens-law {@code set(s, null).get == null} does not
   * hold for primitive properties (you get the JLS default back). The same substitution applies to
   * {@code modify(s, f)} when {@code f} returns {@code null}. Use a boxed wrapper type on the
   * property if {@code null} round-trip matters.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public static <P, A> Lens<P, A> fieldLens(final String property) {
    return new Lens<>() {
      @Override
      public A get(final P source) {
        return (A) readProperty(source, property);
      }

      @Override
      public P set(final P source, final A value) {
        if (source == null) return null;
        final Class cls = source.getClass();
        final var names = propertyNames(cls);
        final var writer = (BeanWriter<P>) autoWriter(cls);
        refuseUnwritableFocus(writer, cls, property);
        return writer.construct(names, n -> n.equals(property) ? value : readProperty(source, n));
      }

      @Override
      public P modify(final P source, final Function<? super A, ? extends A> f) {
        if (source == null) return null;
        return set(source, f.apply(get(source)));
      }
    };
  }

  /**
   * Refuses a lens write to a property whose setter cannot take a value of the property's type. The
   * lens's other properties are unaffected: a rebuild through the same writer leaves such a
   * property out, as it leaves out one with no setter.
   */
  private static void refuseUnwritableFocus(final BeanWriter<?> writer, final Class<?> cls, final String property) {
    final var refusal = setterRefusal(writer, cls, property);
    if (refusal != null) throw new IllegalArgumentException(refusal);
  }

  private static boolean hasNoArgConstructor(final Class<?> cls) {
    try {
      cls.getDeclaredConstructor();
      return true;
    } catch (final NoSuchMethodException e) {
      return false;
    }
  }

  /**
   * The type a usable static {@code builder()} returns, or {@code null}. Usable means it also has a
   * {@code build()}: a class carrying an unrelated method named {@code builder} answers the name
   * test and then fails when the writer tries to finish with it — and it fails while the path is
   * being built, so even a read throws.
   */
  private static Class<?> builderTypeOf(final Class<?> cls) {
    try {
      return usableBuilderType(cls, cls.getMethod("builder"));
    } catch (final NoSuchMethodException e) {
      return null;
    }
  }

  /**
   * The type a usable static {@code builder()} that only the package of {@code cls} calls returns,
   * as {@link #builderTypeOf} asks of a public one, or {@code null}.
   */
  private static Class<?> packageBuilderTypeOf(final Class<?> cls) {
    final var factory = packageBuilder(cls);
    return factory == null ? null : usableBuilderType(cls, factory);
  }

  /** The static no-argument {@code builder()} only the package of {@code cls} calls, or null. */
  private static Method packageBuilder(final Class<?> cls) {
    try {
      final var factory = cls.getDeclaredMethod("builder");
      return packageOnly(factory.getModifiers()) && Modifier.isStatic(factory.getModifiers()) ? factory : null;
    } catch (final NoSuchMethodException e) {
      return null;
    }
  }

  /** The type {@code factory}, a {@code builder()} of {@code cls}, returns, where it is usable. */
  private static Class<?> usableBuilderType(final Class<?> cls, final Method factory) {
    try {
      if (!Modifier.isStatic(factory.getModifiers())) return null;
      final var builderType = factory.getReturnType();
      final var build = builderType.getMethod("build");
      // Existing is not enough. A static build() binds to nothing the writer can call, and one
      // returning an unrelated type hands back an object of the wrong class without complaint --
      // and because the writer is chosen while the path is built, the first costs even a read that
      // was never going to write anything.
      if (Modifier.isStatic(build.getModifiers())) return null;
      // Unrelated, not merely different. What build() is declared to return says nothing about
      // what it makes: a generic builder's erases to Object, and one on an abstract base names
      // that base while returning something concrete. Demanding the bean's own type refuses both
      // -- and this probe also decides the rung for a bean with no setters at all, so refusing
      // there takes a builder that was working away from it.
      final var returned = build.getReturnType();
      if (!cls.isAssignableFrom(returned) && !returned.isAssignableFrom(cls)) return null;
      return builderType;
    } catch (final NoSuchMethodException e) {
      return null;
    }
  }

  /**
   * Whether the builder member found for {@code property} can actually hold what it reads as.
   *
   * <p>Matching a member by name and arity says a call site can be written, not that the value can
   * make the trip. A builder taking {@code String...} answers to a {@code List} property by name
   * and arity and then rejects the list; so does an overload picked by a first match over a method
   * order the platform does not specify. Deciding to move a bean on that answer turns writes that
   * were landing into cast failures, which is worse than the loss the move is for.
   *
   * <p>Assignability answers the varargs case without naming it — the parameter is an array type,
   * which no other declaration is assignable from — so a property that genuinely is an array still
   * reaches a varargs member that can take it.
   *
   * <p>The getter's return type as a member of {@code cls}, erased, is what is asked about, being
   * the most that can be known before a value exists. A getter inherited from a generic superclass
   * erases to the type variable's bound, while {@code class Node extends Base<Node>} fixes the
   * property to {@code Node}, which is what a builder for {@code Node} takes.
   */
  private static boolean builderMemberAccepts(final Method member, final Class<?> cls, final String property) {
    final var parameter = member.getParameterTypes()[0];
    final var declared = getters(cls).get(property);
    if (declared == null) return false;
    final var propertyType = memberReturnClass(declared, cls);
    if (parameter.isPrimitive() || propertyType.isPrimitive()) return parameter.equals(propertyType);
    return parameter.isAssignableFrom(propertyType);
  }

  // The erasure of `getter`'s return type as a member of `cls`, or its declared erasure when the
  // member type leaves a type variable unresolved.
  private static Class<?> memberReturnClass(final Method getter, final Class<?> cls) {
    final var member = PROPS.memberOf(getter.getGenericReturnType(), getter.getDeclaringClass(), cls);
    return erasureOr(member, getter.getReturnType());
  }

  private static Class<?> erasureOr(final Type member, final Class<?> declared) {
    if (member instanceof Class<?> c) return c;
    if (member instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> c) return c;
    return declared;
  }

  /**
   * Which method writes a bean property: {@code method} is the setter {@link
   * PairingRules#chooseSetter} picks among {@code candidates}, every public instance method of one
   * parameter named after the property's setter, or null when there are none or no single one is
   * chosen. {@code writeType} is its parameter type as a member of the bean, {@code fit} how the
   * property's read type, {@code readClass} erased, reaches it, and {@code spreads} whether the
   * value reaches it only as the one element of its variable-arity array.
   */
  record SetterChoice(
    Method method,
    Type writeType,
    SetterFit fit,
    List<Method> candidates,
    Class<?> readClass,
    boolean spreads
  ) {}

  private static final SetterChoice NO_SETTER = new SetterChoice(null, null, null, List.of(), null, false);

  /** The setter choice for property {@code name} of {@code cls}, cached per class and name. */
  static SetterChoice setterChoice(final Class<?> cls, final String name) {
    return SETTER_CHOICES.get(cls).computeIfAbsent(name, n -> computeSetterChoice(cls, n));
  }

  private static SetterChoice computeSetterChoice(final Class<?> cls, final String name) {
    final var set = "set" + capitalize(name);
    final var candidates = new ArrayList<Method>();
    for (final var m : cls.getMethods()) {
      if (m.getParameterCount() != 1 || !m.getName().equals(set)) continue;
      if (Modifier.isStatic(m.getModifiers()) || m.isBridge()) continue;
      candidates.add(m);
    }
    if (candidates.isEmpty()) return NO_SETTER;
    // getMethods() lists methods in no particular order; sorting keeps a message that names the
    // candidates the same from run to run. The choice itself does not depend on the order.
    candidates.sort(Comparator.comparing(Method::toGenericString));
    final var getter = getters(cls).get(name);
    final var writeTypes = new ArrayList<Type>(candidates.size());
    final var writeClasses = new ArrayList<Type>(candidates.size());
    final var components = new ArrayList<Type>(candidates.size());
    for (final var m : candidates) {
      final var member = PROPS.memberOf(m.getGenericParameterTypes()[0], m.getDeclaringClass(), cls);
      final var erased = erasureOr(member, m.getParameterTypes()[0]);
      writeTypes.add(member);
      writeClasses.add(chosenAs(member, erased));
      components.add(m.isVarArgs() ? erased.getComponentType() : null);
    }
    final var all = List.copyOf(candidates);
    if (getter == null) {
      return candidates.size() == 1
        ? new SetterChoice(candidates.getFirst(), writeTypes.getFirst(), SetterFit.SAME, all, null, false)
        : new SetterChoice(null, null, null, all, null, false);
    }
    final var read = memberReturnClass(getter, cls);
    final var readType = chosenAs(PROPS.memberOf(getter.getGenericReturnType(), getter.getDeclaringClass(), cls), read);
    final var index = RULES.chooseSetter(readType, writeClasses, components);
    if (index < 0) return new SetterChoice(null, null, null, all, read, false);
    final var write = writeClasses.get(index);
    final var component = components.get(index);
    return new SetterChoice(
      candidates.get(index),
      writeTypes.get(index),
      RULES.setterFit(readType, write, component),
      all,
      read,
      RULES.spreads(readType, write, component)
    );
  }

  /**
   * {@code member}, a type as a member of a bean, as the setter choice reads it: with its type
   * arguments where it is a class or a parameterized type naming no type variable, and as {@code
   * erased} otherwise, whose class alone the choice can decide by.
   */
  private static Type chosenAs(final Type member, final Class<?> erased) {
    final var exact =
      member instanceof Class<?> || (member instanceof ParameterizedType && !PROPS.mentionsTypeVariable(member));
    return exact ? member : erased;
  }

  /**
   * The setter the reflective writers write property {@code name} of {@code cls} through, or null:
   * the one {@link #setterChoice} picks, unless no value of the property's type can be passed to
   * it. A property with no such setter is written by none of them, as one with no setter at all.
   */
  static Method propertySetter(final Class<?> cls, final String name) {
    final var choice = setterChoice(cls, name);
    return choice.method() != null && choice.fit().reflects() ? choice.method() : null;
  }

  /**
   * Why {@code writer} cannot write property {@code name} of {@code cls} with a value of the
   * property's own type, or null when it can or the property has no setter. Only a setters writer
   * answers: the property's setter takes a type no value of the property's type is an instance of,
   * or several setters bind the value equally. A mapper filling the property from a source and a
   * lens writing it refuse with this message.
   */
  public static String setterRefusal(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    if (!(writer instanceof SettersWriter<?>) || byAdder(writer, name)) return null;
    final var choice = setterChoice(cls, name);
    if (choice.candidates().isEmpty() || (choice.method() != null && choice.fit().reflects())) return null;
    if (!getters(cls).containsKey(name)) return null;
    final var readType = memberPropertyType(cls, name).getTypeName();
    if (choice.method() == null) {
      return PairingMessages.ambiguousSetters(
        cls.getSimpleName(),
        name,
        readType,
        choice.candidates().stream().map(Beans::setterSignature).toList()
      );
    }
    return PairingMessages.setterCannotTake(
      cls.getSimpleName(),
      name,
      setterSignature(choice.method()),
      readType,
      choice.writeType().getTypeName()
    );
  }

  /**
   * {@link #setterRefusal(BeanWriter, Class, String)}, for a value of {@code sent} a mapper hands
   * the setter unconverted, from the property of one name of the other side, where it is a value of
   * the property's type; a value of the property's type otherwise. A setter whose type arguments
   * that value is not shown to have ({@link PairingRules#argumentsUnshown}) is refused by name too,
   * as a call written by hand that passes it does not compile.
   */
  public static String setterRefusal(
    final BeanWriter<?> writer,
    final Class<?> cls,
    final String name,
    final Type sent
  ) {
    final var refusal = setterRefusal(writer, cls, name);
    if (refusal != null || !(writer instanceof SettersWriter<?>) || byAdder(writer, name)) return refusal;
    final var choice = setterChoice(cls, name);
    if (choice.method() == null || !getters(cls).containsKey(name)) return null;
    final var read = memberPropertyType(cls, name);
    final var value = PROPS.isAssignable(sent, read) ? sent : read;
    if (!RULES.argumentsUnshown(value, choice.writeType())) return null;
    return PairingMessages.setterCannotTake(
      cls.getSimpleName(),
      name,
      setterSignature(choice.method()),
      value.getTypeName(),
      choice.writeType().getTypeName()
    );
  }

  /**
   * Why property {@code name} of {@code cls} cannot be written through a setter at all, or null:
   * several setters bind its value equally. A path that converts its value to the setter's own type
   * refuses only this.
   */
  public static String setterAmbiguity(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    if (!(writer instanceof SettersWriter<?>) || byAdder(writer, name)) return null;
    return setterChoice(cls, name).method() == null ? setterRefusal(writer, cls, name) : null;
  }

  /**
   * The type a path that converts a value only to write it, such as fromMap, converts property
   * {@code name} of {@code cls} to: the setter's own parameter type where {@code writer} writes
   * through a setter that generated code could not pass a value of the property's type to, and the
   * property's type, its getter's, everywhere else.
   */
  public static Type conversionType(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    if (writer instanceof SettersWriter<?> && !byAdder(writer, name)) {
      final var choice = setterChoice(cls, name);
      if (choice.method() != null && !choice.fit().compiles()) return choice.writeType();
    }
    return memberPropertyType(cls, name);
  }

  /**
   * Whether {@code writer} writes property {@code name} of {@code cls} only through a setter no
   * value of the property's own type can be passed to. Such a property is left out of every build
   * the writer makes, and a path that converts its value to the setter's type writes it itself,
   * through {@link #convertedWriter}, once the writer has built the bean.
   */
  public static boolean writtenOnlyConverted(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    if (!(writer instanceof SettersWriter<?>) || byAdder(writer, name)) return false;
    final var choice = setterChoice(cls, name);
    return choice.method() != null && !choice.fit().reflects();
  }

  /**
   * A writer for property {@code name} of {@code cls} through the setter {@link #setterChoice}
   * picks, whatever type it takes, for a value already converted to that type.
   */
  public static BiConsumer<Object, Object> convertedWriter(final Class<?> cls, final String name) {
    return setterInvoker(cls, name, true);
  }

  /**
   * The class the member {@code writer} writes property {@code name} of {@code cls} through takes,
   * as a wrapper where it is primitive, or null where nothing is known to check a value against:
   * the record component, the constructor parameter, the builder member or the setter the
   * property's type chooses, its component where the value spreads into a variable-arity setter.
   * {@code Object} takes anything and answers null as well. {@code writer} is null for a record.
   */
  public static Class<?> writtenClass(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    final var taken = writtenMember(writer, cls, name);
    if (taken == null || taken == Object.class) return null;
    return MethodType.methodType(taken).wrap().returnType();
  }

  /**
   * What the member {@code writer} writes property {@code name} of {@code cls} through takes in
   * place of a null value: the JLS default of a primitive record component, constructor parameter
   * or builder member, which cannot hold null, and null otherwise. A primitive setter skips a null
   * instead, so it answers null too. {@code writer} is null for a record.
   */
  public static Object writtenNullValue(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    if (writer instanceof SettersWriter<?>) return null;
    final var taken = writtenMember(writer, cls, name);
    return taken != null && taken.isPrimitive() ? jlsDefault(taken) : null;
  }

  /**
   * The class the member {@code writer} writes property {@code name} of {@code cls} through takes,
   * as it declares it, a primitive kept primitive: a record component's class, a constructor
   * parameter's, a builder member's, or the parameter of the setter a single value is passed to.
   * Null where no member takes it.
   */
  public static Class<?> writtenMemberClass(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    return writtenMember(writer, cls, name);
  }

  /** The class the member {@link #writtenClass} names takes, as declared, or null. */
  private static Class<?> writtenMember(final BeanWriter<?> writer, final Class<?> cls, final String name) {
    return switch (writer) {
      case null -> cls.isRecord() ? recordComponentClass(cls, name) : null;
      case SettersWriter<?> __ -> {
        // An adder takes one element at a time, so no member takes the property's value whole.
        if (byAdder(writer, name)) yield null;
        final var choice = setterChoice(cls, name);
        if (choice.method() == null) yield null;
        final var parameter = choice.method().getParameterTypes()[0];
        yield choice.spreads() ? parameter.getComponentType() : parameter;
      }
      case BuilderWriter<?> builder -> builder.memberParameter(name);
      case ConstructorWriter<?> constructor -> constructor.parameterFor(name);
    };
  }

  /** A class as source code names it: its canonical name, or its type name where it has none. */
  private static String sourceName(final Class<?> cls) {
    final var canonical = cls.getCanonicalName();
    return canonical == null ? cls.getTypeName() : canonical;
  }

  private static Class<?> recordComponentClass(final Class<?> cls, final String name) {
    for (final var component : cls.getRecordComponents()) {
      if (component.getName().equals(name)) return component.getType();
    }
    return null;
  }

  // A setter as a message names it: its name and its parameter type.
  private static String setterSignature(final Method setter) {
    return setter.getName() + "(" + setter.getGenericParameterTypes()[0].getTypeName() + ")";
  }

  /**
   * {@code base}, the call to the chosen setter, taking the values a writer hands it: a value of
   * the property's type, or null. How each value is adapted to the setter's parameter is decided
   * here, once, from the choice. A primitive parameter skips a null, leaving the field at its JLS
   * default, as a primitive constructor or builder argument takes the default; a primitive wider
   * than the property's scalar takes the widened value, as a generated call passes it; and a
   * variable-arity setter the value reaches only as its one element takes it wrapped in a
   * one-element array.
   */
  private static BiConsumer<Object, Object> adapted(
    final BiConsumer<Object, Object> base,
    final SetterChoice choice,
    final Class<?> cls,
    final String name
  ) {
    final var parameter = choice.method().getParameterTypes()[0];
    if (choice.spreads()) {
      final var component = parameter.getComponentType();
      return (pojo, value) -> {
        if (value == null && component.isPrimitive()) return;
        final var array = Array.newInstance(component, 1);
        // Array.set unboxes and widens to a primitive component as a generated call would.
        Array.set(array, 0, value);
        base.accept(pojo, array);
      };
    }
    // A setter taking a class narrower than its getter's checks each value, so one it does not take
    // is refused naming the property.
    if (!parameter.isPrimitive() && choice.fit() == SetterFit.NARROWS) {
      return (pojo, value) -> base.accept(pojo, ResultCheck.checked(value, parameter, cls, name));
    }
    if (!parameter.isPrimitive()) return base;
    final var widening = choice.fit() == SetterFit.CONVERTS ? widening(choice.readClass(), parameter) : null;
    if (widening == null) {
      return (pojo, value) -> {
        if (value != null) base.accept(pojo, value);
      };
    }
    return (pojo, value) -> {
      if (value != null) base.accept(pojo, widening.apply(value));
    };
  }

  /**
   * The widening primitive conversion from the scalar of {@code read}, a primitive or its wrapper,
   * to {@code primitive}, over boxed values; null where they are the same scalar. A value widened
   * already, as a write converting by method invocation hands it on, is widened again unchanged.
   */
  private static Function<Object, Object> widening(final Class<?> read, final Class<?> primitive) {
    final var scalar = read.isPrimitive() ? read : MethodType.methodType(read).unwrap().returnType();
    if (scalar == primitive || !scalar.isPrimitive()) return null;
    final Function<Object, Number> number = v -> v instanceof Character c ? (int) c.charValue() : (Number) v;
    if (primitive == short.class) return v -> number.apply(v).shortValue();
    if (primitive == int.class) return v -> number.apply(v).intValue();
    if (primitive == long.class) return v -> number.apply(v).longValue();
    if (primitive == float.class) return v -> number.apply(v).floatValue();
    if (primitive == double.class) return v -> number.apply(v).doubleValue();
    return null;
  }

  /**
   * The builder member that writes property {@code name} of {@code beanClass}: among the builder's
   * public single-argument methods named {@code name}, {@code setX} or {@code withX}, the one
   * {@link PairingRules#chooseSetter} picks for the property's type, as a bean's setter is picked.
   * Where the bean has no getter for the property, or no one member is chosen, the first in a fixed
   * order stands, so the answer does not depend on the order the class lists its methods in.
   */
  private static Method builderSetterFor(final Class<?> beanClass, final Class<?> builderType, final String name) {
    final var set = "set" + capitalize(name);
    final var with = "with" + capitalize(name);
    final var candidates = new ArrayList<Method>();
    for (final var m : builderType.getMethods()) {
      if (m.getParameterCount() != 1) continue;
      // Every builder inherits Object's methods, and a property named `wait` or `equals` finds one
      // of the two that take a single argument. Binding it fails on a module that does not open
      // java.lang, so the match has to exclude what every type has rather than what this builder
      // declares -- which skips nothing of the builder's own, since `wait(long)` is final and an
      // overload or an override is declared on the builder itself.
      if (m.getDeclaringClass() == Object.class || m.isBridge()) continue;
      final var mn = m.getName();
      if (mn.equals(name) || mn.equals(set) || mn.equals(with)) candidates.add(m);
    }
    if (candidates.size() <= 1) return candidates.isEmpty() ? null : candidates.getFirst();
    // Ordered by name and parameter as source spells them, the order the processor sorts them in.
    candidates.sort(Comparator.comparing(m -> m.getName() + "(" + sourceName(m.getParameterTypes()[0]) + ")"));
    final var getter = beanClass == null ? null : getters(beanClass).get(name);
    if (getter == null) return candidates.getFirst();
    final var erased = new ArrayList<Type>(candidates.size());
    final var components = new ArrayList<Type>(candidates.size());
    for (final var m : candidates) {
      final var parameter = m.getParameterTypes()[0];
      erased.add(parameter);
      components.add(m.isVarArgs() ? parameter.getComponentType() : null);
    }
    final var index = RULES.chooseSetter(memberReturnClass(getter, beanClass), erased, components);
    return candidates.get(index < 0 ? 0 : index);
  }

  private static boolean hasAnySetter(final Class<?> cls) {
    for (final var m : cls.getMethods()) {
      // The shared setter-shape rule: setCity qualifies, setup/settle do not. Without it, an
      // unrelated set*-named method flipped the write strategy to SETTERS, whose per-property
      // no-ops then silently lost every field of a getter-only bean.
      if (
        m.getParameterCount() == 1 &&
        !Modifier.isStatic(m.getModifiers()) &&
        PropertyNames.afterSet(m.getName()) != null
      ) {
        return true;
      }
    }
    return false;
  }

  /**
   * {@link BeanWriter} backed by an all-args constructor routed through a cached spread {@link
   * MethodHandle}. At construction it finds the unique declared constructor with the requested
   * arity (throwing if there are zero or more than one), makes it accessible, and binds a {@code
   * Function<Object, Object>} invoker that wraps the {@link MethodHandle#asSpreader(Class, int)
   * asSpreader}-wrapped handle: the raw constructor handle has type {@code (T1, T2, …, Tn) → P} and
   * the spreader converts it to {@code (Object[]) → P}. Primitive args auto-unbox per the same
   * implicit conversions a direct constructor call would apply.
   *
   * <p>The invoker is intentionally <em>not</em> built via {@link LambdaMetafactory} — the spread
   * adapter is a non-direct {@link MethodHandle}, which LMF rejects with {@code "MethodHandle
   * (Object[])P is not direct or cannot be cracked"}. The cached MethodHandle path is the standard
   * JDK alternative — it still skips the per-call access check and the varargs allocation that
   * {@link Constructor#newInstance} pays, and {@code invokeExact} through a {@code final} field
   * inlines under the JIT. The hot path never reaches {@code Constructor.newInstance}.
   *
   * <p>When the constructor's parameter names are known, from {@code -parameters} or from the local
   * variable table a {@code -g} build keeps, and every one names a property of the class, {@code
   * construct} matches each argument to its source value by the parameter's <em>name</em>, so a
   * reordered constructor is safe. When the names are unknown, or none names a property, it falls
   * back to positional, assembling arguments in {@code names} order and relying on the constructor
   * parameters lining up with the components. A constructor only some of whose known names are
   * properties is refused when the writer is built: by name, a parameter named after no property
   * would have no value, and by position, one property's value could land in a parameter named
   * after another. The rule is the same whether the automatic writer chose the constructor or a
   * {@code writeBean(target, CONSTRUCTOR)} hint pinned it, so pinning the strategy the automatic
   * writer already picks binds the class the same way, under either compile option.
   */
  static final class ConstructorWriter<P> implements BeanWriter<P> {

    private final Class<P> beanClass;
    private final Constructor<P> constructor;
    private final Function<Object, Object> ctorFn;
    // The constructor's parameter names, which match arguments by name in any order; null when
    // they are not known, which falls back to positional.
    private final String[] paramNames;
    // What each argument takes in place of null: the JLS default for a primitive parameter, which
    // cannot hold null, and null itself for a reference one.
    private final Object[] nullArguments;

    @SuppressWarnings("unchecked")
    ConstructorWriter(final Class<P> cls, final int arity) {
      Constructor<P> found = null;
      for (final var c : cls.getDeclaredConstructors()) {
        if (c.getParameterCount() != arity) continue;
        if (found != null) throw new IllegalStateException(
          "writeBean(" +
            cls.getName() +
            ", CONSTRUCTOR): more than one " +
            arity +
            "-parameter constructor declared; cannot disambiguate."
        );
        found = (Constructor<P>) c;
      }
      if (found == null) throw new IllegalStateException(
        "writeBean(" +
          cls.getName() +
          ", CONSTRUCTOR) requires a constructor with " +
          arity +
          " parameters (parameters are matched by name when -parameters or -g keeps the names" +
          " and every one names a property, otherwise positionally)."
      );
      // No raw setAccessible — buildCtorFn acquires private access through privateLookupOrThrow,
      // which routes JPMS failures through the opens-pointing message every writer shares instead
      // of a low-context InaccessibleObjectException.
      this.beanClass = cls;
      this.constructor = found;
      this.paramNames = namesMatchingProperties(cls, found);
      this.nullArguments = nullArguments(found.getParameterTypes());
      this.ctorFn = buildCtorFn(cls, found, arity);
    }

    /**
     * The names {@link #construct} reads its arguments by, in parameter order: the parameter names
     * when the class kept them, else {@code names} positionally.
     */
    String[] argumentNames(final String[] names) {
      return paramNames != null ? paramNames : names;
    }

    /** What argument {@code index} takes in place of null. */
    Object nullArgument(final int index) {
      return nullArguments[index];
    }

    /** The class the parameter property {@code name} is passed as takes, or null where none is. */
    Class<?> parameterFor(final String name) {
      final var names = argumentNames(propertyNames(beanClass));
      for (var i = 0; i < names.length; i++) {
        if (names[i].equals(name)) return constructor.getParameterTypes()[i];
      }
      return null;
    }

    /**
     * The constructor as a handle {@code (T1, ..., Tn) -> P} for a composed build, with a failure
     * wrapped exactly as {@link #construct} wraps it.
     */
    MethodHandle composableConstructor() {
      final var lookup = privateLookupOrThrow(beanClass, beanClass, "CONSTRUCTOR strategy");
      final var raw = unreflected(() -> lookup.unreflectConstructor(constructor));
      final var failed = MethodHandles.insertArguments(CONSTRUCTOR_FAILED, 0, beanClass).asType(
        MethodType.methodType(beanClass, Throwable.class)
      );
      final var handler = MethodHandles.dropArguments(failed, 1, raw.type().parameterList());
      return MethodHandles.catchException(raw, Throwable.class, handler);
    }

    /**
     * The names {@link #construct} reads its arguments by, or {@code null} to read them by
     * position. Known names that are all properties of {@code cls} read by name. Unknown names, or
     * known names none of which is a property, read by position. Known names only some of which are
     * properties are refused: by name, a parameter named after no property would have no value, and
     * by position, one property's value could land in a parameter named after another.
     */
    private static String[] namesMatchingProperties(final Class<?> cls, final Constructor<?> ctor) {
      final var names = ParameterNames.of(ctor);
      if (names == null) return null;
      final var properties = Arrays.asList(propertyNames(cls));
      final var unmatched = new ArrayList<String>();
      for (final var name : names) {
        if (!properties.contains(name)) unmatched.add(name);
      }
      if (unmatched.isEmpty()) return names;
      if (unmatched.size() == names.length) return null;
      throw new IllegalStateException(PairingMessages.constructorParametersNotProperties(cls.getName(), unmatched));
    }

    private static <P> Function<Object, Object> buildCtorFn(
      final Class<P> cls,
      final Constructor<P> ctor,
      final int arity
    ) {
      // Constructors are not inherited in Java — `cls.getDeclaredConstructors()` returns only the
      // ones declared directly on `cls`, so `ctor.getDeclaringClass() == cls` always. No
      // inherited-accessor concern here (unlike methods); pin the lookup straight to `cls`.
      final var lookup = privateLookupOrThrow(cls, cls, "CONSTRUCTOR strategy");
      final MethodHandle spread;
      try {
        spread = lookup
          .unreflectConstructor(ctor)
          .asSpreader(Object[].class, arity)
          .asType(MethodType.methodType(Object.class, Object[].class));
      } catch (final IllegalAccessException e) {
        throw new RuntimeException("Failed to construct " + cls.getName() + " via its constructor", e);
      }
      return args -> {
        try {
          return (Object) spread.invokeExact((Object[]) args);
        } catch (final Throwable t) {
          throw new RuntimeException("Failed to construct " + cls.getName() + " via its constructor", t);
        }
      };
    }

    @Override
    @SuppressWarnings("unchecked")
    public P construct(final String[] names, final Function<String, Object> valueByName) {
      // Prefer matching by parameter name (order-independent) when names are present; otherwise
      // fall
      // back to positional, assuming the constructor's parameter order matches the components'
      // order.
      final var keys = paramNames != null ? paramNames : names;
      final var args = new Object[keys.length];
      for (var i = 0; i < keys.length; i++) {
        final var value = valueByName.apply(keys[i]);
        // A primitive parameter takes its JLS default for null, the value a setter write leaves
        // the field at when SettersWriter skips that null.
        args[i] = value == null ? nullArguments[i] : value;
      }
      return (P) ctorFn.apply(args);
    }

    /**
     * A property is written when the constructor takes a parameter of that name; without parameter
     * names every property is passed positionally. The automatic writer picks a constructor only
     * when its arity equals the property count and every parameter name is a property, so on that
     * path every property is a parameter and this answers true for each.
     */
    @Override
    public boolean writes(final String name) {
      return paramNames == null || Arrays.asList(paramNames).contains(name);
    }
  }

  /**
   * {@link BeanWriter} backed by the builder pattern. At construction it requires a static {@code
   * builder()} factory and a {@code build()} method on the returned builder type. {@code construct}
   * calls {@code builder()}, then for each name invokes a single-arg setter — matched by exact
   * name, {@code setX}, or {@code withX} (lazily resolved and cached per name) — and finally {@code
   * build()}.
   *
   * <p>Hot-path dispatch is fully de-reflected via {@link LambdaMetafactory}:
   *
   * <ul>
   *   <li>the static {@code builder()} factory is captured once as a {@link Supplier
   *       Supplier&lt;Object&gt;} at construction time;
   *   <li>each setter is captured lazily on first use and cached per name. Two shapes are
   *       supported: fluent setters (return the builder type) are bound as a {@link BiFunction
   *       BiFunction&lt;Object, Object, Object&gt;} — LMF refuses non-direct handles, so a {@code
   *       BiConsumer} via {@code asType}-discard isn't viable; the returned builder is simply
   *       discarded at the call site. Void-returning setters (classic JavaBean style) are bound
   *       directly as a {@link BiConsumer BiConsumer&lt;Object, Object&gt;}, whose SAM return is
   *       {@code void} — a direct MethodHandle match.
   *   <li>{@code build()} is captured once as a {@link Function Function&lt;Object, Object&gt;} at
   *       construction time.
   * </ul>
   *
   * <p>After the first call per setter, dispatch is a single virtual call the JIT inlines — no
   * {@link java.lang.reflect.Method#invoke}, no per-call argument array, no access-check.
   *
   * <p>Building the synthetic SAMs requires a private lookup on both the target class and the
   * builder type via {@link MethodHandles#privateLookupIn}. For fully-public POJOs in the same
   * module this is equivalent to a plain lookup; for closed-package targets under the module path,
   * the POJO's module needs an {@code opens} directive.
   */
  static final class BuilderWriter<P> implements BeanWriter<P> {

    private final Class<P> beanType;
    private final Class<?> builderType;
    private final Method factoryMethod;
    private final Method buildMethod;
    private final Supplier<Object> builderSupplier;
    private final Function<Object, Object> buildFn;
    // Each value is one of: BiConsumer<Object, Object> for a void-returning setter, or
    // BiFunction<Object, Object, Object> for a fluent setter. Per-call dispatch checks the type
    // once; after a few calls the JIT specializes the call site against the observed shape.
    private final Map<String, Object> setterInvokers = new ConcurrentHashMap<>();

    /**
     * A writer through the public static {@code builder()} of {@code cls}, or, where it has none,
     * through one only its package calls, reached as a constructor of any access is.
     */
    BuilderWriter(final Class<P> cls) {
      Method factory = null;
      try {
        final var candidate = cls.getMethod("builder");
        if (Modifier.isStatic(candidate.getModifiers())) factory = candidate;
      } catch (final NoSuchMethodException ignored) {
        // fall through to the error below
      }
      if (factory == null) factory = packageBuilder(cls);
      if (factory == null) throw new IllegalStateException(
        "writeBean(" + cls.getName() + ", BUILDER) requires a static builder() method"
      );
      this.beanType = cls;
      this.builderType = factory.getReturnType();
      final Method buildMethod;
      try {
        buildMethod = builderType.getMethod("build");
      } catch (final NoSuchMethodException e) {
        throw new IllegalStateException(
          "writeBean(" + cls.getName() + ", BUILDER): builder " + builderType.getName() + " has no build() method",
          e
        );
      }
      this.factoryMethod = factory;
      this.buildMethod = buildMethod;
      this.builderSupplier = buildBuilderSupplier(cls, factory);
      this.buildFn = buildBuildFn(builderType, buildMethod);
    }

    /** The static {@code builder()} as a handle {@code () -> Builder} for a composed build. */
    MethodHandle composableFactory() {
      final var lookup = privateLookupOrThrow(factoryMethod.getDeclaringClass(), beanType, "builder factory");
      return unreflected(() -> lookup.unreflect(factoryMethod)).asType(MethodType.methodType(builderType));
    }

    /**
     * The builder member for {@code name} as a handle {@code (Builder, T) -> void}, its return
     * discarded as {@link #construct} discards it, or {@code null} when the builder has none.
     */
    MethodHandle composableMember(final String name) {
      final var member = builderSetterFor(beanType, builderType, name);
      if (member == null) return null;
      final var lookup = privateLookupOrThrow(member.getDeclaringClass(), builderType, "builder setter");
      return unreflected(() -> lookup.unreflect(member)).asType(
        MethodType.methodType(void.class, builderType, member.getParameterTypes()[0])
      );
    }

    /** The class the member for {@code name} takes, or null where the builder has none. */
    Class<?> memberParameter(final String name) {
      final var member = builderSetterFor(beanType, builderType, name);
      return member == null ? null : member.getParameterTypes()[0];
    }

    /** What the member for {@code name} takes in place of null: its JLS default when primitive. */
    Object nullArgument(final String name) {
      final var member = builderSetterFor(beanType, builderType, name);
      if (member == null || !member.getParameterTypes()[0].isPrimitive()) return null;
      return jlsDefault(member.getParameterTypes()[0]);
    }

    /**
     * {@code build()} followed by the check {@link #construct} makes on what it returns, as a
     * handle {@code (Builder) -> P} for a composed build.
     */
    MethodHandle composableBuild() {
      final var lookup = privateLookupOrThrow(buildMethod.getDeclaringClass(), builderType, "builder build()");
      final var build = unreflected(() -> lookup.unreflect(buildMethod)).asType(
        MethodType.methodType(Object.class, builderType)
      );
      final var verify = VERIFY_BUILT.bindTo(this);
      return MethodHandles.filterReturnValue(build, verify).asType(MethodType.methodType(beanType, builderType));
    }

    /** The builder type {@code builder()} returns. */
    Class<?> builderType() {
      return builderType;
    }

    @Override
    @SuppressWarnings("unchecked")
    public P construct(final String[] names, final Function<String, Object> valueByName) {
      // Dispatch-time exceptions (from builder() / setter / build() execution, or from auto-unbox
      // bridges in LMF setter dispatch) propagate raw, matching the other writer strategies
      // (SETTERS / CONSTRUCTOR); no `ReflectiveOperationException` arises on the LMF hot path.
      // Build-time LMF failures are wrapped at construction time in the respective build*Fn
      // methods with the class-context message; runtime is consistent with the rest of the
      // writer family.
      final var builder = builderSupplier.get();
      for (final var name : names) {
        final var inv = setterFor(name);
        final var value = valueByName.apply(name);
        // Fluent setters return the builder (typically `this`); discard the return — the previous
        // Method#invoke path did the same. Void-returning setters dispatch through BiConsumer; the
        // builder pattern works either way (build() doesn't depend on setter return type).
        if (inv instanceof BiConsumer<?, ?>) {
          ((BiConsumer<Object, Object>) inv).accept(builder, value);
        } else if (inv instanceof BiFunction<?, ?, ?>) {
          ((BiFunction<Object, Object, Object>) inv).apply(builder, value);
        } else {
          // buildSetterInvoker today returns one of {BiConsumer no-op, BiConsumer void setter,
          // BiFunction fluent setter}. A future SAM shape would silently CCE on the BiFunction
          // cast above — surface the contract violation explicitly so the regression is loud.
          throw new IllegalStateException(
            "BuilderWriter: unknown setter invoker SAM shape " + inv.getClass().getName() + " for '" + name + "'"
          );
        }
      }
      return (P) verifyBuilt(buildFn.apply(builder));
    }

    /**
     * {@code built}, once it is known to be an instance of the bean type.
     *
     * <p>What build() makes is not decided by what it declares: a build() typed as an ancestor
     * satisfies every sibling under that ancestor, and one erasing to Object satisfies anything at
     * all. Both shapes are admitted deliberately, so the object itself is the only place the
     * question can be asked. isInstance accepts a subtype, which is the legitimate case.
     */
    private Object verifyBuilt(final Object built) {
      if (!beanType.isInstance(built)) throw new IllegalStateException(
        beanType.getName() +
          " is built through its builder " +
          builderType.getName() +
          ", whose build() returned " +
          (built == null ? "null" : built.getClass().getName()) +
          ", which is not a " +
          beanType.getName()
      );
      return built;
    }

    private Object setterFor(final String name) {
      return setterInvokers.computeIfAbsent(name, this::buildNullSafeSetterInvoker);
    }

    /**
     * The invoker for {@code name}, passing a primitive member its JLS default in place of null. A
     * primitive parameter cannot hold null, and the default is the value a setter write leaves the
     * field at when {@code SettersWriter} skips that null, so the three writers agree on it.
     */
    @SuppressWarnings("unchecked")
    private Object buildNullSafeSetterInvoker(final String name) {
      final var invoker = buildSetterInvoker(name);
      final var member = builderSetterFor(beanType, builderType, name);
      if (member == null || !member.getParameterTypes()[0].isPrimitive()) return invoker;
      final var fallback = jlsDefault(member.getParameterTypes()[0]);
      if (invoker instanceof BiConsumer<?, ?>) {
        final var consumer = (BiConsumer<Object, Object>) invoker;
        return (BiConsumer<Object, Object>) (builder, value) ->
          consumer.accept(builder, value == null ? fallback : value);
      }
      final var function = (BiFunction<Object, Object, Object>) invoker;
      return (BiFunction<Object, Object, Object>) (builder, value) ->
        function.apply(builder, value == null ? fallback : value);
    }

    /**
     * A property is written when the builder has a {@code name} / {@code setX} / {@code withX}
     * method for it.
     */
    @Override
    public boolean writes(final String name) {
      return builderSetterFor(beanType, builderType, name) != null;
    }

    /**
     * Resolve the {@code name} / {@code setX} / {@code withX} single-arg setter on the builder type
     * and bind it via {@link LambdaMetafactory}. Returns one of two SAM shapes depending on the
     * setter's return type:
     *
     * <ul>
     *   <li>{@code void setX(X)} → {@link BiConsumer BiConsumer&lt;Object, Object&gt;} (classic
     *       JavaBean-style builder setters)
     *   <li>fluent {@code Builder setX(X)} returning the builder → {@link BiFunction
     *       BiFunction&lt;Object, Object, Object&gt;} (the return is discarded at the call site)
     * </ul>
     *
     * <p>LMF only accepts direct {@link java.lang.invoke.MethodHandle}s; modeling each shape
     * directly avoids the {@code asType}-discard trick LMF rejects. Primitive setter parameters
     * auto-unbox through a boxed {@code instantiatedMethodType} parameter.
     */
    @SuppressWarnings("unchecked")
    private Object buildSetterInvoker(final String name) {
      final var setter = builderSetterFor(beanType, builderType, name);
      // Align with SettersWriter and the captured-writer path — when a target property has no
      // matching builder setter (getter-only on the target POJO, computed-only value, etc.),
      // silently skip rather than throw. The names array passed to
      // {@code construct(...)} is derived from the target's getter set, not from a user-
      // authored builder name list, so an asymmetric writer contract here would diverge from
      // {@code TwoWayMapper.forward} (via SettersWriter) on POJOs that happen to expose a static
      // {@code builder()} factory. A BiConsumer no-op matches the dispatch path in
      // {@code construct(...)}.
      if (setter == null) return (BiConsumer<Object, Object>) (builder, value) -> {};
      // Inherited-accessor correctness: a builder type may extend another builder type whose
      // setters live in a different package / module. Pin the lookup, error message, and
      // instantiatedMethodType receiver to the setter's declaring class so a closed inheritor
      // package doesn't mask an open declaring package (or vice-versa).
      final var declaringClass = setter.getDeclaringClass();
      final var lookup = privateLookupOrThrow(declaringClass, builderType, "builder setter");
      final var paramType = setter.getParameterTypes()[0];
      // LMF rejects primitives in instantiatedMethodType parameters when the SAM parameter is
      // erased to Object (e.g. `setScore(int)` against `BiFunction.apply(Object, Object)`). When
      // the setter takes a primitive, pin the instantiatedMethodType parameter to the matching
      // boxed type so LMF inserts a single auto-unbox adapter in the synthesized bridge — the
      // call site still passes a boxed Integer, the bridge unboxes once before invoking the
      // primitive setter.
      final var samParamType = paramType.isPrimitive() ? wrap(paramType) : paramType;
      try {
        final var handle = lookup.unreflect(setter);
        final var voidSetter = setter.getReturnType() == void.class;
        final var spinner = ModuleAccess.spinner(lookup, setter);
        if (spinner == null) {
          // Native-image: MethodHandle closures, no runtime class synthesis (see MhAccessors). A
          // void setter binds as BiConsumer; a fluent setter as BiFunction (the returned builder is
          // discarded at the call site).
          return voidSetter ? MhAccessors.biConsumer(handle) : MhAccessors.biFunction(handle);
        }
        if (voidSetter) {
          // Void-returning setter (classic JavaBean style): bind directly as BiConsumer.
          final var callSite = LambdaMetafactory.metafactory(
            spinner,
            "accept",
            MethodType.methodType(BiConsumer.class),
            MethodType.methodType(void.class, Object.class, Object.class),
            handle,
            MethodType.methodType(void.class, declaringClass, samParamType)
          );
          return (BiConsumer<Object, Object>) callSite.getTarget().invoke();
        }
        // Fluent setter: bind as BiFunction; the returned builder is discarded at the call site.
        final var callSite = LambdaMetafactory.metafactory(
          spinner,
          "apply",
          MethodType.methodType(BiFunction.class),
          MethodType.methodType(Object.class, Object.class, Object.class),
          handle,
          MethodType.methodType(setter.getReturnType(), declaringClass, samParamType)
        );
        return (BiFunction<Object, Object, Object>) callSite.getTarget().invoke();
      } catch (final Throwable t) {
        throw new RuntimeException(
          "Failed to build LambdaMetafactory invoker for builder setter '" + name + "' on " + builderType.getName(),
          t
        );
      }
    }

    /**
     * Capture the zero-arg static {@code builder()} factory as a {@link Supplier
     * Supplier&lt;Object&gt;} via {@link LambdaMetafactory}. The synthesized class' {@code get()}
     * dispatches directly to the static factory — no per-call {@code Method#invoke}.
     */
    @SuppressWarnings("unchecked")
    private static Supplier<Object> buildBuilderSupplier(final Class<?> cls, final Method factory) {
      // Pin to factory.getDeclaringClass() — `builder()` may be inherited from a base type whose
      // package is the one that needs `opens`, not `cls`'s.
      final var lookup = privateLookupOrThrow(factory.getDeclaringClass(), cls, "builder factory");
      try {
        final var handle = lookup.unreflect(factory);
        final var spinner = ModuleAccess.spinner(lookup, factory);
        if (spinner == null) return MhAccessors.supplier(handle);
        final var callSite = LambdaMetafactory.metafactory(
          spinner,
          "get",
          MethodType.methodType(Supplier.class),
          MethodType.methodType(Object.class),
          handle,
          MethodType.methodType(factory.getReturnType())
        );
        return (Supplier<Object>) callSite.getTarget().invoke();
      } catch (final Throwable t) {
        throw new RuntimeException(
          "Failed to build LambdaMetafactory invoker for static builder() factory on " + cls.getName(),
          t
        );
      }
    }

    /**
     * Capture the {@code build()} method on the builder type as a {@link Function
     * Function&lt;Object, Object&gt;} via {@link LambdaMetafactory}. The synthesized class' {@code
     * apply(Object)} dispatches directly to {@code build()} on the builder instance.
     */
    @SuppressWarnings("unchecked")
    private static Function<Object, Object> buildBuildFn(final Class<?> builderType, final Method buildMethod) {
      // Pin the lookup to `build()`'s declaring class — it may be inherited from a base builder
      // type in a different module than the concrete builderType.
      final var declaringClass = buildMethod.getDeclaringClass();
      final var lookup = privateLookupOrThrow(declaringClass, builderType, "builder build()");
      try {
        final var handle = lookup.unreflect(buildMethod);
        final var spinner = ModuleAccess.spinner(lookup, buildMethod);
        if (spinner == null) return MhAccessors.function(handle);
        // Pin the `instantiatedMethodType` return to the build method's actual return type, not
        // `cls`. A covariant `build()` (e.g. on a generic builder hierarchy) returns a subtype of
        // `cls`, and LMF will refuse the binding ("incorrect return type") if we pin to `cls`.
        // Mirrors the pattern in buildGetterInvokers (`method.getReturnType()`).
        final var callSite = LambdaMetafactory.metafactory(
          spinner,
          "apply",
          MethodType.methodType(Function.class),
          MethodType.methodType(Object.class, Object.class),
          handle,
          MethodType.methodType(buildMethod.getReturnType(), declaringClass)
        );
        return (Function<Object, Object>) callSite.getTarget().invoke();
      } catch (final Throwable t) {
        throw new RuntimeException(
          "Failed to build LambdaMetafactory invoker for build() on " + builderType.getName(),
          t
        );
      }
    }
  }

  /**
   * {@link BeanWriter} backed by a no-arg constructor plus public {@code setX(value)} setters,
   * matched by name. Writes only through the setters the class publishes. The natural rebuild
   * strategy for classic JavaBeans / Hibernate entities.
   *
   * <p>Hot-path setter dispatch goes through one {@link BiConsumer BiConsumer&lt;Object,
   * Object&gt;} per property, built once via {@link LambdaMetafactory} over the cached setter
   * {@link Method} and stored in a {@link ConcurrentHashMap}. The metafactory synthesizes a class
   * implementing {@code BiConsumer} whose {@code accept(Object, Object)} directly calls the
   * underlying setter, auto-unboxing any primitive argument (e.g. {@code setAge(int)} consumes a
   * boxed {@link Integer} through {@code BiConsumer<Object, Object>::accept}). After the first call
   * per setter, dispatch is a single virtual call the JIT inlines — no {@link
   * java.lang.reflect.Method#invoke}, no per-call argument array, no access-check.
   *
   * <p>Building the {@code BiConsumer} requires a private lookup on the target class via {@link
   * MethodHandles#privateLookupIn}. For fully-public POJOs in the same module this is equivalent to
   * a plain lookup; for closed-package targets under the module path, the POJO's module needs an
   * {@code opens} directive.
   */
  static final class SettersWriter<P> implements BeanWriter<P> {

    private final Class<P> cls;
    private final Supplier<Object> ctorFn;
    private final Map<String, BiConsumer<Object, Object>> setterInvokers;
    // The adder each collection property is filled through one element at a time, where a mapper
    // converts its elements; empty for a writer no mapper narrowed.
    final Map<String, BiConsumer<Object, Object>> adders;

    SettersWriter(final Class<P> cls) {
      this.cls = cls;
      this.adders = Map.of();
      this.setterInvokers = new ConcurrentHashMap<>();
      final Constructor<P> ctor;
      try {
        ctor = cls.getDeclaredConstructor();
      } catch (final NoSuchMethodException e) {
        throw new IllegalStateException("writeBean(" + cls.getName() + ", SETTERS) requires a no-arg constructor", e);
      }
      // Build the no-arg ctor as an LMF-bound Supplier, as BuilderWriter does, so a write never
      // reaches Constructor.newInstance. autoWriter picks SETTERS for a bean with neither a builder
      // nor a name-matched constructor, the plain Lombok @Data shape among them, so this is a
      // common bean-write path.
      final var lookup = privateLookupOrThrow(cls, cls, "SETTERS strategy");
      this.ctorFn = buildCtorSupplier(cls, ctor, lookup);
    }

    /** {@code base}, filling each property {@code adders} names through that adder. */
    SettersWriter(final SettersWriter<P> base, final Map<String, BiConsumer<Object, Object>> adders) {
      this.cls = base.cls;
      this.ctorFn = base.ctorFn;
      this.setterInvokers = base.setterInvokers;
      this.adders = Map.copyOf(adders);
    }

    @Override
    @SuppressWarnings("unchecked")
    public P construct(final String[] names, final Function<String, Object> valueByName) {
      final P pojo;
      try {
        pojo = (P) ctorFn.get();
      } catch (final RuntimeException e) {
        throw new RuntimeException("Failed to instantiate " + cls.getName(), e);
      }
      for (final var name : names) {
        final var adder = adders.get(name);
        if (adder == null) {
          final var value = valueByName.apply(name);
          if (value != UNWRITTEN) setterFor(name).accept(pojo, value);
        } else if (valueByName.apply(name) instanceof Iterable<?> elements) {
          for (final var element : elements) adder.accept(pojo, element);
        }
      }
      return pojo;
    }

    private BiConsumer<Object, Object> setterFor(final String name) {
      return setterInvokers.computeIfAbsent(name, this::buildSetterInvoker);
    }

    /**
     * A property is written when {@link #propertySetter} finds a setter for it: one that can take a
     * value of the property's own type.
     */
    @Override
    public boolean writes(final String name) {
      return adders.containsKey(name) || setterMethod(name) != null;
    }

    /** The setter {@link #propertySetter} finds for {@code name}, or null when there is none. */
    private Method setterMethod(final String name) {
      return propertySetter(cls, name);
    }

    /**
     * Resolve the {@code setX(value)} {@link Method} for {@code name} and build a {@link
     * BiConsumer} that dispatches directly to it via {@link LambdaMetafactory}. The SAM signature
     * is {@code void accept(Object, Object)}; the {@code instantiatedMethodType} pins the actual
     * {@code (cls, paramType) -> void} signature so the metafactory generates the right bridge —
     * including auto-unboxing for primitive setter parameters (e.g. {@code setAge(int)}). For a
     * primitive {@code int} parameter the instantiated parameter must be the wrapper class {@link
     * Integer} (the metafactory validator rejects a raw {@code int} against the SAM's {@code
     * Object}); the metafactory then synthesizes the {@code Object → Integer → int} unbox bridge
     * automatically.
     */
    @SuppressWarnings("unchecked")
    private BiConsumer<Object, Object> buildSetterInvoker(final String name) {
      final var setter = setterMethod(name);
      // Getter-only properties (computed fields, immutable accessors, etc.) have no matching
      // setX. Throwing here would make writeBean(SETTERS) unusable on any class with a read-
      // only property. MapStruct silently ignores unwritable target fields; match that by
      // returning a no-op BiConsumer so the construct loop skips the property at write time.
      // The property's underlying field stays at its JLS default (null/0/false).
      if (setter == null) return (pojo, value) -> {};
      // Use the SETTER's declaring class — inherited setters live on a superclass / interface
      // whose package may be in a different module than `cls`. Pinning the lookup, the
      // instantiated receiver type, and the opens-error message to the declaring class keeps all
      // three consistent.
      final var declaringClass = setter.getDeclaringClass();
      final var lookup = privateLookupOrThrow(declaringClass, cls, "setter");
      final var paramType = setter.getParameterTypes()[0];
      final var instantiatedParamType = wrap(paramType);
      try {
        final var handle = lookup.unreflect(setter);
        final BiConsumer<Object, Object> baseSetter;
        final var spinner = ModuleAccess.spinner(lookup, setter);
        if (spinner == null) {
          // Native-image: a MethodHandle closure, no runtime class synthesis (see MhAccessors).
          baseSetter = MhAccessors.biConsumer(handle);
        } else {
          final var callSite = LambdaMetafactory.metafactory(
            spinner,
            "accept",
            MethodType.methodType(BiConsumer.class),
            MethodType.methodType(void.class, Object.class, Object.class),
            handle,
            MethodType.methodType(void.class, declaringClass, instantiatedParamType)
          );
          baseSetter = (BiConsumer<Object, Object>) callSite.getTarget().invoke();
        }
        // Defence-in-depth on the primitive-setter null guard. The built setter for a primitive
        // parameter (e.g. setCount(int)) NPEs when invoked with null (Object → Integer → int
        // unbox) — on either the LMF or the native-image MethodHandle path. DeepMap's
        // placeholderIsoFor short-circuits unmatched primitive target fields to their JLS default
        // before the value ever reaches here, so this guard is unreachable on the happy path — it's
        // kept to lock the contract against future code paths that may legitimately deliver null to
        // a primitive setter (e.g. autoboxing-relaxation work). When the parameter type is a
        // primitive, skip on null so the field stays at its JLS default rather than crashing.
        return adapted(baseSetter, setterChoice(cls, name), cls, name);
      } catch (final Throwable t) {
        throw new RuntimeException("Failed to set '" + name + "' on " + cls.getName(), t);
      }
    }
  }

  /**
   * Cached raw, primitive-typed handles for the MethodHandle-combinator conversion path — the bean
   * mirror of {@code Records.RecordInfo}. {@code accessorHandles[i]} is the getter for property
   * {@code i} (in {@link #propertyNames} order), typed {@code (beanClass) -> propertyType[i]} with
   * no boxing; {@code setterHandles} maps a property name to its {@code (beanClass, propertyType)
   * -> void} setter handle (absent when the property is getter-only); {@code noArgCtorHandle} is
   * the raw {@code () -> beanClass} no-arg constructor handle, or {@code null} when the bean has no
   * no-arg constructor (never reached by the fold — {@code MhIso.supports} gates it out).
   *
   * <p>Getter and setter dispatch each go {@code invokevirtual}, so a subtype instance still reads
   * and writes correctly through a handle bound to the declared {@code beanClass}. The handles keep
   * the member's actual signature, so {@code MhIso} composes them into a mostly-unboxed {@code (S)
   * -> BeanT} fold. This holder carries only the <em>raw</em> handles; the primitive-setter null
   * guard that {@link SettersWriter} applies (skip a null into a primitive setter, leaving the JLS
   * default) is layered on top in {@code MhIso.setterFromSource} for a primitive setter fed by a
   * value-producing Iso — not here.
   */
  record BeanMhInfo(
    String[] names,
    MethodHandle[] accessorHandles,
    Map<String, MethodHandle> setterHandles,
    MethodHandle noArgCtorHandle
  ) {
    static BeanMhInfo of(final Class<?> cls) {
      final var props = propertyNames(cls);
      final var getterMethods = getters(cls);
      final var accessors = new MethodHandle[props.length];
      final var lookupByDeclaringClass = new LinkedHashMap<Class<?>, MethodHandles.Lookup>();
      for (var i = 0; i < props.length; i++) {
        final var getter = getterMethods.get(props[i]);
        final var declaringClass = getter.getDeclaringClass();
        final var lookup = lookupByDeclaringClass.computeIfAbsent(declaringClass, dc ->
          privateLookupOrThrow(dc, cls, "getter")
        );
        try {
          accessors[i] = lookup.unreflect(getter);
        } catch (final IllegalAccessException e) {
          throw new IllegalStateException("Failed to build accessor handle for " + cls.getName() + "." + props[i], e);
        }
      }
      final var setters = new LinkedHashMap<String, MethodHandle>();
      for (final var name : props) {
        final var setter = propertySetter(cls, name);
        if (setter == null) continue;
        final var declaringClass = setter.getDeclaringClass();
        final var lookup = lookupByDeclaringClass.computeIfAbsent(declaringClass, dc ->
          privateLookupOrThrow(dc, cls, "setter")
        );
        try {
          final var handle = lookup.unreflect(setter);
          // A variable-arity setter the value reaches only as its one element takes that element.
          setters.put(
            name,
            setterChoice(cls, name).spreads() ? handle.asCollector(setter.getParameterTypes()[0], 1) : handle
          );
        } catch (final IllegalAccessException e) {
          throw new IllegalStateException("Failed to build setter handle for " + cls.getName() + "." + name, e);
        }
      }
      MethodHandle ctorHandle = null;
      try {
        final var ctor = cls.getDeclaredConstructor();
        final var lookup = privateLookupOrThrow(cls, cls, "no-arg constructor");
        ctorHandle = lookup.unreflectConstructor(ctor);
      } catch (final NoSuchMethodException | IllegalAccessException ignored) {
        // No accessible no-arg constructor — the setter fold is unavailable for this bean, and
        // MhIso.supports gates it out before the fold runs. Leave the handle null.
      }
      return new BeanMhInfo(props, accessors, setters, ctorHandle);
    }

    MethodHandle setterHandle(final String name) {
      return setterHandles.get(name);
    }
  }
}

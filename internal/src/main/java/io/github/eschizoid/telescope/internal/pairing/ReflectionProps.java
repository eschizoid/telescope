package io.github.eschizoid.telescope.internal.pairing;

import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.Records;
import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The reflection-world {@link PropertySystem}: type handles are {@link Type}, class handles are
 * {@link Class}, and allocability probes the real intermediate allocator. Used by the runtime
 * mapper construction; the processors supply the {@code javax.lang.model} twin.
 */
public final class ReflectionProps implements PropertySystem<Type> {

  @Override
  public boolean sameType(final Type a, final Type b) {
    return a.equals(b);
  }

  @Override
  public boolean isClassType(final Type t) {
    return t instanceof Class<?>;
  }

  @Override
  public boolean isPrimitive(final Type t) {
    return t instanceof Class<?> c && c.isPrimitive();
  }

  @Override
  public Type boxed(final Type t) {
    if (!(t instanceof Class<?> c) || !c.isPrimitive()) return t;
    if (c == int.class) return Integer.class;
    if (c == long.class) return Long.class;
    if (c == double.class) return Double.class;
    if (c == float.class) return Float.class;
    if (c == boolean.class) return Boolean.class;
    if (c == short.class) return Short.class;
    if (c == byte.class) return Byte.class;
    if (c == char.class) return Character.class;
    return t;
  }

  @Override
  public boolean isRecordType(final Type t) {
    return t instanceof Class<?> c && c.isRecord();
  }

  @Override
  public boolean isArrayType(final Type t) {
    return t instanceof Class<?> c && c.isArray();
  }

  @Override
  public boolean isEnumType(final Type t) {
    return t instanceof Class<?> c && c.isEnum();
  }

  @Override
  public List<String> enumConstants(final Type t) {
    if (!(t instanceof Class<?> c) || !c.isEnum()) return List.of();
    return Arrays.stream(c.getEnumConstants())
      .map(constant -> ((Enum<?>) constant).name())
      .toList();
  }

  @Override
  public boolean isInterfaceType(final Type t) {
    return t instanceof Class<?> c && c.isInterface();
  }

  @Override
  public String interfaceGetter(final Type t, final String property) {
    if (!(t instanceof Class<?> c) || !c.isInterface() || property.isEmpty()) return null;
    final var capitalised = Character.toUpperCase(property.charAt(0)) + property.substring(1);
    for (final var name : List.of("get" + capitalised, "is" + capitalised, property)) {
      try {
        final var method = c.getMethod(name);
        if (method.getReturnType() != void.class) return name;
      } catch (final NoSuchMethodException e) {
        // not this one
      }
    }
    return null;
  }

  @Override
  public boolean mapsEach(final Type t, final Type into) {
    if (!(rawType(t) instanceof Class<?> c) || !(rawType(into) instanceof Class<?> made)) return false;
    for (final var method : c.getMethods()) {
      if (
        method.getName().equals("map") &&
        !Modifier.isStatic(method.getModifiers()) &&
        method.getParameterCount() == 1 &&
        method.getParameterTypes()[0] == Function.class &&
        made.isAssignableFrom(method.getReturnType())
      ) return true;
    }
    return false;
  }

  @Override
  public boolean isSealedInterfaceType(final Type t) {
    return rawType(t) instanceof Class<?> c && c.isInterface() && c.isSealed();
  }

  @Override
  public boolean isSealedType(final Type t) {
    return rawType(t) instanceof Class<?> c && c.isSealed();
  }

  @Override
  public boolean isExtendable(final Type t) {
    return (
      rawType(t) instanceof Class<?> c &&
      !c.isPrimitive() &&
      !c.isArray() &&
      !c.isEnum() &&
      !Modifier.isFinal(c.getModifiers())
    );
  }

  @Override
  public boolean isAbstractType(final Type t) {
    return rawType(t) instanceof Class<?> c && (c.isInterface() || Modifier.isAbstract(c.getModifiers()));
  }

  @Override
  public boolean isImplementedBy(final Type t, final String className) {
    if (!(rawType(t) instanceof Class<?> c)) return false;
    try {
      return c.isAssignableFrom(Class.forName(className, false, c.getClassLoader()));
    } catch (final ClassNotFoundException | LinkageError e) {
      return false;
    }
  }

  @Override
  public Access noArgConstructorAccess(final Type t) {
    if (!(rawType(t) instanceof Class<?> c) || isAbstractType(c)) return Access.NONE;
    final int modifiers;
    try {
      modifiers = c.getDeclaredConstructor().getModifiers();
    } catch (final NoSuchMethodException e) {
      return Access.NONE;
    }
    if (Modifier.isPublic(modifiers)) return Access.PUBLIC;
    return Modifier.isPrivate(modifiers) ? Access.PRIVATE : Access.PACKAGE;
  }

  @Override
  public String packageName(final Type t) {
    return rawType(t) instanceof Class<?> c ? c.getPackageName() : "";
  }

  @Override
  public Type typeNamed(final String binaryName) {
    try {
      return Class.forName(binaryName, false, ReflectionProps.class.getClassLoader());
    } catch (final ClassNotFoundException | LinkageError e) {
      return null;
    }
  }

  @Override
  public boolean hasPublicConstructorAccepting(final Type t, final Type argument) {
    return (
      rawType(t) instanceof Class<?> c &&
      rawType(argument) instanceof Class<?> passed &&
      Arrays.stream(c.getConstructors()).anyMatch(
        ctor -> ctor.getParameterCount() == 1 && ctor.getParameterTypes()[0].isAssignableFrom(passed)
      )
    );
  }

  @Override
  public boolean isSubtypeOf(final Type t, final WellKnown wellKnown) {
    return t instanceof Class<?> c && classOf(wellKnown).isAssignableFrom(c);
  }

  @Override
  public boolean isAssignable(final Type from, final Type to) {
    if (from.equals(to)) return true;
    // Boxing and unboxing, as an assignment context allows.
    if (from instanceof Class<?> f && f.isPrimitive()) return (
      !(to instanceof Class<?> t && t.isPrimitive()) && isAssignable(boxed(f), to)
    );
    if (to instanceof Class<?> t && t.isPrimitive()) return boxed(t).equals(from);
    // A type variable is assignable wherever one of its bounds is.
    if (from instanceof TypeVariable<?> variable) {
      return Arrays.stream(variable.getBounds()).anyMatch(bound -> isAssignable(bound, to));
    }
    final var toComponent = componentOf(to);
    if (toComponent != null) {
      final var fromComponent = componentOf(from);
      if (fromComponent == null) return false;
      if (fromComponent instanceof Class<?> fc && fc.isPrimitive()) return fromComponent.equals(toComponent);
      return isAssignable(fromComponent, toComponent);
    }
    final var source = rawClass(from);
    if (source == null) return false;
    if (to instanceof Class<?> target) return target.isAssignableFrom(source);
    if (!(to instanceof ParameterizedType wanted) || !(wanted.getRawType() instanceof Class<?> target)) return false;
    if (!target.isAssignableFrom(source)) return false;
    // A generic class used raw carries no arguments to check, which is the unchecked conversion.
    if (from instanceof Class<?> raw && raw.getTypeParameters().length > 0) return true;
    final var actual = argumentsAs(from, target);
    if (actual.isEmpty()) return true;
    final var expected = wanted.getActualTypeArguments();
    for (int i = 0; i < expected.length; i++) {
      if (!contains(expected[i], actual.get(i))) return false;
    }
    return true;
  }

  /** An array type's component, or null when the type is not an array. */
  private static Type componentOf(final Type type) {
    if (type instanceof GenericArrayType array) return array.getGenericComponentType();
    return type instanceof Class<?> cls && cls.isArray() ? cls.getComponentType() : null;
  }

  /**
   * Whether a type argument admits another: a wildcard admits what its bounds allow, and anything
   * else admits only itself.
   */
  private boolean contains(final Type expected, final Type actual) {
    if (!(expected instanceof WildcardType wildcard)) return expected.equals(actual);
    final var actualUpper = actual instanceof WildcardType w ? w.getUpperBounds() : new Type[] { actual };
    for (final var upper : wildcard.getUpperBounds()) {
      if (Arrays.stream(actualUpper).noneMatch(bound -> isAssignable(bound, upper))) return false;
    }
    for (final var lower : wildcard.getLowerBounds()) {
      final var actualLower = actual instanceof WildcardType w ? w.getLowerBounds() : new Type[] { actual };
      if (Arrays.stream(actualLower).noneMatch(bound -> isAssignable(lower, bound))) return false;
    }
    return true;
  }

  /** The class a type erases to, or null for a type that names none. */
  private static Class<?> rawClass(final Type type) {
    return switch (type) {
      case Class<?> cls -> cls;
      case ParameterizedType pt when pt.getRawType() instanceof Class<?> cls -> cls;
      case TypeVariable<?> variable -> rawClass(variable.getBounds()[0]);
      case WildcardType wildcard -> rawClass(wildcard.getUpperBounds()[0]);
      case GenericArrayType array -> {
        final var component = rawClass(array.getGenericComponentType());
        yield component == null ? null : Array.newInstance(component, 0).getClass();
      }
      default -> null;
    };
  }

  @Override
  public boolean isWildcard(final Type t) {
    return t instanceof WildcardType;
  }

  @Override
  public Type enclosingType(final Type t) {
    return t instanceof ParameterizedType parameterized ? parameterized.getOwnerType() : null;
  }

  @Override
  public Type componentType(final Type t) {
    return componentOf(t);
  }

  @Override
  public Type upperBound(final Type t) {
    if (!(t instanceof WildcardType wildcard)) return null;
    final var upper = wildcard.getUpperBounds()[0];
    return upper == Object.class ? null : upper;
  }

  @Override
  public Type lowerBound(final Type t) {
    return t instanceof WildcardType wildcard && wildcard.getLowerBounds().length > 0
      ? wildcard.getLowerBounds()[0]
      : null;
  }

  /**
   * {@code type} with the type variables of {@code owner} replaced by {@code arguments}, in
   * declaration order, so a member read off the raw class answers in terms of the arguments a field
   * gave it.
   */
  public Type resolve(final Type type, final Class<?> owner, final List<Type> arguments) {
    final var variables = owner.getTypeParameters();
    final var bindings = new HashMap<TypeVariable<?>, Type>();
    for (int i = 0; i < variables.length && i < arguments.size(); i++) bindings.put(variables[i], arguments.get(i));
    return substitute(type, bindings);
  }

  /**
   * {@code type}, read off a member {@code declaring} declares, as a member of {@code owner}, a
   * subclass of it: each type variable of {@code declaring} is replaced by the argument {@code
   * owner}'s superclass chain gives it, when that chain fixes every one {@code type} names to a
   * type with no variable in it. Otherwise {@code type} is returned as declared. A raw superclass
   * binds nothing, and a generic subclass that passes its own variable through binds it to that
   * variable, which is a different variable on each side of a pair; read as declared, both sides of
   * a pair sharing the superclass see the same variable, and the property copies as same-typed.
   */
  public Type memberOf(final Type type, final Class<?> declaring, final Class<?> owner) {
    final var resolved = resolvedMemberOf(type, declaring, owner);
    return mentionsTypeVariable(resolved) ? type : resolved;
  }

  /**
   * {@code type}, read off a member {@code declaring} declares, with each type variable of {@code
   * declaring} replaced by the argument {@code owner}'s superclass chain gives it, a variable
   * {@code owner} declares included. A subclass {@code class Page<T extends Integer> extends
   * Base<T>} reads {@code Base}'s {@code List<V>} as {@code List<T>}, whose bound says what the
   * values it holds are.
   */
  public Type resolvedMemberOf(final Type type, final Class<?> declaring, final Class<?> owner) {
    return resolve(type, declaring, argumentsAs(owner, declaring));
  }

  /**
   * {@code type}, read off a member {@code declaring} declares, as a member of {@code receiver}, a
   * full type: each type variable of {@code declaring} replaced by the argument {@code receiver}
   * gives it through its supertypes. A variable {@code receiver} does not fix stays as it is.
   */
  public Type memberOfReceiver(final Type type, final Class<?> declaring, final Type receiver) {
    return resolve(type, declaring, argumentsAs(receiver, declaring));
  }

  /** The parameterized type {@code raw<arguments>}, equal to the one reflection gives. */
  public static Type parameterized(final Class<?> raw, final List<Type> arguments) {
    return new ResolvedType(raw, raw.getDeclaringClass(), List.copyOf(arguments));
  }

  @Override
  public boolean mentionsTypeVariable(final Type t) {
    if (t instanceof TypeVariable<?>) return true;
    if (t instanceof GenericArrayType array) return mentionsTypeVariable(array.getGenericComponentType());
    if (t instanceof WildcardType wildcard) {
      return anyMentionsTypeVariable(wildcard.getUpperBounds()) || anyMentionsTypeVariable(wildcard.getLowerBounds());
    }
    if (!(t instanceof ParameterizedType pt)) return false;
    if (pt.getOwnerType() != null && mentionsTypeVariable(pt.getOwnerType())) return true;
    return anyMentionsTypeVariable(pt.getActualTypeArguments());
  }

  private boolean anyMentionsTypeVariable(final Type[] types) {
    for (final var type : types) if (mentionsTypeVariable(type)) return true;
    return false;
  }

  @Override
  public List<Type> typeArguments(final Type t) {
    return t instanceof ParameterizedType pt ? List.of(pt.getActualTypeArguments()) : List.of();
  }

  @Override
  public List<Type> typeArgumentsAs(final Type t, final WellKnown supertype) {
    return argumentsAs(t, classOf(supertype));
  }

  private List<Type> argumentsAs(final Type type, final Class<?> target) {
    final var raw = rawType(type);
    if (!(raw instanceof Class<?> cls) || !target.isAssignableFrom(cls)) return List.of();
    if (cls == target) return typeArguments(type);
    final var bindings = new HashMap<TypeVariable<?>, Type>();
    bind(type, bindings);
    for (final var parent : cls.getGenericInterfaces()) {
      final var resolved = substitute(parent, bindings);
      if (rawType(resolved) instanceof Class<?> c && target.isAssignableFrom(c)) return argumentsAs(resolved, target);
    }
    final var parent = cls.getGenericSuperclass();
    return parent == null ? List.of() : argumentsAs(substitute(parent, bindings), target);
  }

  private static void bind(final Type type, final Map<TypeVariable<?>, Type> bindings) {
    if (!(type instanceof ParameterizedType pt)) return;
    bind(pt.getOwnerType(), bindings);
    final var variables = ((Class<?>) pt.getRawType()).getTypeParameters();
    final var arguments = pt.getActualTypeArguments();
    for (int i = 0; i < variables.length; i++) bindings.put(variables[i], substitute(arguments[i], bindings));
  }

  private static Type substitute(final Type type, final Map<TypeVariable<?>, Type> bindings) {
    if (type instanceof TypeVariable<?> variable) return bindings.getOrDefault(variable, variable);
    if (type instanceof GenericArrayType array) {
      final var component = substitute(array.getGenericComponentType(), bindings);
      return component instanceof Class<?> cls ? Array.newInstance(cls, 0).getClass() : new ResolvedArray(component);
    }
    if (type instanceof WildcardType wildcard) {
      return new ResolvedWildcard(
        Arrays.stream(wildcard.getUpperBounds())
          .map(t -> substitute(t, bindings))
          .toList(),
        Arrays.stream(wildcard.getLowerBounds())
          .map(t -> substitute(t, bindings))
          .toList()
      );
    }
    if (!(type instanceof ParameterizedType pt)) return type;
    final var arguments = Arrays.stream(pt.getActualTypeArguments())
      .map(t -> substitute(t, bindings))
      .toList();
    return new ResolvedType(pt.getRawType(), substitute(pt.getOwnerType(), bindings), arguments);
  }

  private record ResolvedArray(Type component) implements GenericArrayType {
    @Override
    public Type getGenericComponentType() {
      return component;
    }

    @Override
    public boolean equals(final Object other) {
      return other instanceof GenericArrayType array && component.equals(array.getGenericComponentType());
    }

    @Override
    public int hashCode() {
      return component.hashCode();
    }

    @Override
    public String getTypeName() {
      return component.getTypeName() + "[]";
    }
  }

  /** Structural equality with the JDK's WildcardType implementation, whose hash it also matches. */
  private record ResolvedWildcard(List<Type> upper, List<Type> lower) implements WildcardType {
    @Override
    public Type[] getUpperBounds() {
      return upper.toArray(Type[]::new);
    }

    @Override
    public Type[] getLowerBounds() {
      return lower.toArray(Type[]::new);
    }

    @Override
    public boolean equals(final Object other) {
      return (
        other instanceof WildcardType wildcard &&
        Arrays.equals(getUpperBounds(), wildcard.getUpperBounds()) &&
        Arrays.equals(getLowerBounds(), wildcard.getLowerBounds())
      );
    }

    @Override
    public int hashCode() {
      return Arrays.hashCode(getLowerBounds()) ^ Arrays.hashCode(getUpperBounds());
    }

    @Override
    public String getTypeName() {
      if (!lower.isEmpty()) return "? super " + lower.getFirst().getTypeName();
      return upper.isEmpty() || upper.getFirst() == Object.class ? "?" : "? extends " + upper.getFirst().getTypeName();
    }

    @Override
    public String toString() {
      return getTypeName();
    }
  }

  /** Structural equality with JDK ParameterizedType implementations, including nested arguments. */
  private record ResolvedType(Type raw, Type owner, List<Type> arguments) implements ParameterizedType {
    @Override
    public Type getRawType() {
      return raw;
    }

    @Override
    public Type getOwnerType() {
      return owner;
    }

    @Override
    public Type[] getActualTypeArguments() {
      return arguments.toArray(Type[]::new);
    }

    @Override
    public boolean equals(final Object other) {
      return (
        other instanceof ParameterizedType pt &&
        raw.equals(pt.getRawType()) &&
        Objects.equals(owner, pt.getOwnerType()) &&
        Arrays.equals(getActualTypeArguments(), pt.getActualTypeArguments())
      );
    }

    @Override
    public int hashCode() {
      return Arrays.hashCode(getActualTypeArguments()) ^ Objects.hashCode(owner) ^ raw.hashCode();
    }

    @Override
    public String getTypeName() {
      return raw.getTypeName() + "<" + String.join(", ", arguments.stream().map(Type::getTypeName).toList()) + ">";
    }

    @Override
    public String toString() {
      return getTypeName();
    }
  }

  @Override
  public Type rawType(final Type t) {
    if (t instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> raw) return raw;
    return t;
  }

  @Override
  public Type erasure(final Type t) {
    final var erased = rawClass(t);
    return erased == null ? Object.class : erased;
  }

  @Override
  public boolean isTypeVariable(final Type t) {
    return t instanceof TypeVariable<?>;
  }

  @Override
  public List<Type> typeParameters(final Type t) {
    return rawType(t) instanceof Class<?> cls ? List.of(cls.getTypeParameters()) : List.of();
  }

  @Override
  public List<Type> typeParametersInUse(final Type t) {
    if (!(rawType(t) instanceof Class<?> cls) || cls.getTypeParameters().length == 0) return List.of();
    final var members = new ArrayList<Type>();
    if (cls.isRecord()) {
      for (final var component : cls.getRecordComponents()) members.add(component.getGenericType());
    } else {
      for (final var method : cls.getMethods()) {
        if (Modifier.isStatic(method.getModifiers()) || method.getDeclaringClass() == Object.class) continue;
        final var declaring = method.getDeclaringClass();
        final var arguments = argumentsAs(cls, declaring);
        if (method.getParameterCount() == 0 && method.getReturnType() != void.class) {
          members.add(resolve(method.getGenericReturnType(), declaring, arguments));
        } else if (method.getParameterCount() == 1) {
          members.add(resolve(method.getGenericParameterTypes()[0], declaring, arguments));
        }
      }
    }
    return Arrays.stream(cls.getTypeParameters())
      .<Type>map(variable -> variable)
      .filter(variable -> members.stream().anyMatch(member -> mentions(member, variable)))
      .toList();
  }

  /** Whether {@code type} names {@code variable} anywhere inside it. */
  private static boolean mentions(final Type type, final Type variable) {
    return switch (type) {
      case TypeVariable<?> named -> named.equals(variable);
      case GenericArrayType array -> mentions(array.getGenericComponentType(), variable);
      case WildcardType wildcard -> (Arrays.stream(wildcard.getUpperBounds()).anyMatch(bound ->
          mentions(bound, variable)
        ) ||
        Arrays.stream(wildcard.getLowerBounds()).anyMatch(bound -> mentions(bound, variable)));
      case ParameterizedType parameterized -> (Arrays.stream(parameterized.getActualTypeArguments()).anyMatch(
          argument -> mentions(argument, variable)
        ) ||
        (parameterized.getOwnerType() != null && mentions(parameterized.getOwnerType(), variable)));
      default -> false;
    };
  }

  @Override
  public List<Type> upperBounds(final Type t) {
    return t instanceof TypeVariable<?> variable ? List.of(variable.getBounds()) : List.of();
  }

  @Override
  public List<Type> permittedSubclasses(final Type t) {
    if (!(rawType(t) instanceof Class<?> cls) || !cls.isSealed()) return List.of();
    return List.of(cls.getPermittedSubclasses());
  }

  @Override
  public List<Type> declaredArgumentsAs(final Type t, final Type supertype) {
    if (!(rawType(t) instanceof Class<?> cls) || !(rawType(supertype) instanceof Class<?> target)) return List.of();
    return argumentsAs(cls, target);
  }

  @Override
  public Type substitute(final Type type, final List<Type> variables, final List<Type> replacements) {
    final var bindings = new HashMap<TypeVariable<?>, Type>();
    for (int i = 0; i < variables.size() && i < replacements.size(); i++) {
      if (variables.get(i) instanceof TypeVariable<?> variable) bindings.put(variable, replacements.get(i));
    }
    return substitute(type, bindings);
  }

  @Override
  public Allocability copyAllocability(final Type src, final Type tgt) {
    // The allocator probe invokes a real constructor/builder; a type whose no-arg path throws is
    // simply not allocable — the failure must resolve the decision, not escape mid-analysis.
    // (The probe allocating at all is a known cost of proving constructibility; side-effectful
    // constructors should not be intermediate-allocated anyway, and this catch keeps them out.)
    try {
      final var allocable =
        src instanceof Class<?> srcCls &&
        tgt instanceof Class<?> tgtCls &&
        copyAllocable(srcCls) &&
        copyAllocable(tgtCls);
      return allocable ? Allocability.ALLOCABLE : Allocability.NOT_ALLOCABLE;
    } catch (final RuntimeException e) {
      return Allocability.NOT_ALLOCABLE;
    }
  }

  /**
   * Whether a copy can build this side: an interface or abstract class through the default
   * implementation the shared table names for it, which the runtime copy allocates in its place,
   * and any other class through the constructor the shared allocation rules let a rebuild call, or
   * through its builder where they let it call none.
   */
  private boolean copyAllocable(final Class<?> cls) {
    if (cls.isInterface() || Modifier.isAbstract(cls.getModifiers())) {
      return new PairingRules<Type>(this).hasDefaultImplementation(cls);
    }
    final var allocation = new ContainerAllocation<Type>(this);
    final var alloc =
      allocation.allocate(cls, allocation.familyOf(cls), null) instanceof Allocation.Build
        ? Beans.noArgConstructor(cls)
        : Beans.intermediateAllocator(cls);
    return alloc != null && alloc.get() != null;
  }

  /** The name of the getter that reads the bean property {@code name} of {@code cls}. */
  private static String reader(final Class<?> cls, final String name) {
    final var capitalised = Character.toUpperCase(name.charAt(0)) + name.substring(1);
    try {
      cls.getMethod("get" + capitalised);
      return "get" + capitalised;
    } catch (final NoSuchMethodException e) {
      return "is" + capitalised;
    }
  }

  @Override
  public List<Property<Type>> interfaceReaders(final Type t) {
    if (!(t instanceof Class<?> cls) || !cls.isInterface()) return List.of();
    final var readers = new ArrayList<Property<Type>>();
    final var seen = new HashSet<String>();
    for (final var method : cls.getMethods()) {
      if (!Modifier.isAbstract(method.getModifiers()) || method.getParameterCount() != 0) continue;
      if (method.getReturnType() == void.class || !seen.add(method.getName())) continue;
      final var name = PropertyNames.readerProperty(
        method.getName(),
        method.getReturnType() == boolean.class || method.getReturnType() == Boolean.class
      );
      readers.add(new Property<>(name, method.getGenericReturnType(), method.getGenericReturnType(), method.getName()));
    }
    return List.copyOf(readers);
  }

  @Override
  public List<String> unseenReaders(final Type t) {
    if (!(t instanceof Class<?> cls) || cls.isInterface()) return List.of();
    final var unseen = new ArrayList<String>();
    for (final var field : cls.getFields()) if (!Modifier.isStatic(field.getModifiers())) unseen.add(field.getName());
    // A record's properties are its components, so any other method of its, a getX among them,
    // is unseen; a class's getters are its properties.
    final var components = cls.isRecord() ? Set.of(Records.componentNames(cls)) : Set.<String>of();
    for (final var method : cls.getMethods()) {
      if (Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 0) continue;
      if (
        method.getReturnType() == void.class || method.getDeclaringClass().getPackageName().startsWith("java.")
      ) continue;
      final var name = method.getName();
      // Object's own, which a record declares again, read no property.
      if (name.equals("toString") || name.equals("hashCode")) continue;
      // A record's method named as a getter looks like data it does not hold; any other computes.
      final var getterNamed = PropertyNames.afterGet(name) != null || PropertyNames.afterIs(name) != null;
      if (cls.isRecord() ? components.contains(name) || !getterNamed : getterNamed) continue;
      unseen.add(name + "()");
    }
    return List.copyOf(unseen);
  }

  /** Each class's properties, listed once: a class's getters and components do not change. */
  private static final ClassValue<List<Property<Type>>> PROPERTIES = new ClassValue<>() {
    @Override
    protected List<Property<Type>> computeValue(final Class<?> cls) {
      final var properties = new ArrayList<Property<Type>>();
      if (cls.isRecord()) {
        for (final var name : Records.componentNames(cls)) {
          final var type = Records.componentType(cls, name);
          properties.add(new Property<>(name, type, type));
        }
      } else {
        for (final var name : Beans.propertyNames(cls)) {
          properties.add(
            new Property<>(
              name,
              Beans.resolvedPropertyType(cls, name),
              Beans.propertyType(cls, name),
              reader(cls, name)
            )
          );
        }
      }
      return List.copyOf(properties);
    }
  };

  @Override
  public List<Property<Type>> properties(final Type t) {
    if (!(rawType(t) instanceof Class<?> cls) || cls.isPrimitive() || cls.isArray() || cls.isInterface()) {
      return List.of();
    }
    return PROPERTIES.get(cls);
  }

  @Override
  public List<Type> supertypes(final Type t) {
    if (!(rawType(t) instanceof Class<?> cls)) return List.of();
    final var supertypes = new ArrayList<Type>();
    if (cls.getGenericSuperclass() != null) supertypes.add(cls.getGenericSuperclass());
    supertypes.addAll(List.of(cls.getGenericInterfaces()));
    return supertypes;
  }

  @Override
  public String simpleName(final Type t) {
    return rawType(t) instanceof Class<?> cls ? cls.getSimpleName() : t.getTypeName();
  }

  @Override
  public String typeName(final Type t) {
    return t.getTypeName();
  }

  @Override
  public String sourceName(final Type t) {
    if (!(rawType(t) instanceof Class<?> raw)) return t.getTypeName();
    return raw.getCanonicalName() == null ? raw.getName() : raw.getCanonicalName();
  }

  @Override
  public Type comparatorParameter(final Type impl, final List<Type> arguments) {
    if (!(rawType(impl) instanceof Class<?> raw)) return null;
    final var variables = raw.getTypeParameters();
    if (variables.length != 0 && !arguments.isEmpty() && variables.length != arguments.size()) return null;
    if (Beans.publicConstructor(raw, Comparator.class) == null) return null;
    for (final var ctor : raw.getConstructors()) {
      if (ctor.getParameterCount() != 1 || ctor.getParameterTypes()[0] != Comparator.class) continue;
      return resolve(ctor.getGenericParameterTypes()[0], raw, arguments);
    }
    return null;
  }

  private static Class<?> classOf(final WellKnown wellKnown) {
    return switch (wellKnown) {
      case COLLECTION -> Collection.class;
      case LIST -> List.class;
      case SET -> Set.class;
      case SORTED_SET -> SortedSet.class;
      case QUEUE -> Queue.class;
      case DEQUE -> Deque.class;
      case MAP -> Map.class;
      case SORTED_MAP -> SortedMap.class;
      case OPTIONAL -> Optional.class;
      case CHAR_SEQUENCE -> CharSequence.class;
      case NUMBER -> Number.class;
      case TEMPORAL -> Temporal.class;
      case UUID -> UUID.class;
      case BOOLEAN_WRAPPER -> Boolean.class;
      case CHARACTER_WRAPPER -> Character.class;
      case COMPARABLE -> Comparable.class;
      case ITERABLE -> Iterable.class;
      case ITERATOR -> Iterator.class;
      case MAP_ENTRY -> Map.Entry.class;
      case STREAM -> Stream.class;
    };
  }
}

package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.internal.Beans;
import jakarta.persistence.CascadeType;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import java.lang.annotation.Annotation;
import java.lang.invoke.MethodType;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The properties of an entity that refer to another entity by its identifier, as its persistence
 * mapping declares them: a {@link ManyToOne}, or a {@link OneToOne} that owns its association,
 * naming no {@code mappedBy}, read on the field of the property's name or on its getter, the first
 * found walking from the class up its superclasses. An association that cascades a persist, {@link
 * CascadeType#PERSIST} or {@link CascadeType#ALL}, or {@code PERSIST}, {@code ALL} or {@code
 * SAVE_UPDATE} in Hibernate's own {@code @Cascade}, which is read by name and never linked, creates
 * what it is handed, so it is not a reference. The entity referred to is the annotation's {@code
 * targetEntity}, else the property's class, and it must be an {@link Entity}. Its identifier's type
 * is the one the entity gives it, a type variable of a generic superclass resolved against the
 * entity. A reference is made through an {@link EntityManager}.
 */
final class References {

  private static final ClassValue<Map<String, ContainerCopy.Reference>> OF = new ClassValue<>() {
    @Override
    protected Map<String, ContainerCopy.Reference> computeValue(final Class<?> type) {
      return discover(type);
    }
  };

  /** Hibernate's own cascade annotation, matched by name. */
  private static final String HIBERNATE_CASCADE = "org.hibernate.annotations.Cascade";

  /** The cascades of either annotation under which an association creates what it is handed. */
  private static final Set<String> CREATING = Set.of("PERSIST", "ALL", "SAVE_UPDATE");

  private References() {}

  /** The reference property {@code property} of {@code owner} declares, or null. */
  static ContainerCopy.Reference of(final Class<?> owner, final String property) {
    return OF.get(owner).get(property);
  }

  /** The entity {@code resolver}, an {@link EntityManager}, hands out for {@code identifier}. */
  static Object resolve(final Object resolver, final Class<?> entity, final Object identifier) {
    return ((EntityManager) resolver).getReference(entity, identifier);
  }

  /**
   * The identifiers among those of {@code references} that name no entity of class {@code entity}
   * through {@code resolver}, an {@link EntityManager}: an identifier whose reference the
   * persistence context holds loaded names one, and the rest are looked up together in one query
   * selecting their identifiers, one query for each {@value #CHUNK} of them, which keeps the list a
   * query binds within what every database takes. An entity whose identifier has several properties
   * is not looked up, and none of its identifiers is answered.
   */
  static Set<Object> missing(final Object resolver, final Class<?> entity, final Map<Object, Object> references) {
    final var manager = (EntityManager) resolver;
    final var loaded = manager.getEntityManagerFactory().getPersistenceUnitUtil();
    final var unknown = new ArrayList<Object>(references.size());
    for (final var reference : references.entrySet()) {
      if (!loaded.isLoaded(reference.getValue())) unknown.add(reference.getKey());
    }
    if (unknown.isEmpty()) return Set.of();
    final var type = manager.getMetamodel().entity(entity);
    if (!type.hasSingleIdAttribute()) return Set.of();
    final var id = type.getId(type.getIdType().getJavaType()).getName();
    final var query = "select e." + id + " from " + type.getName() + " e where e." + id + " in :ids";
    final var absent = new LinkedHashSet<Object>(unknown);
    for (var from = 0; from < unknown.size(); from += CHUNK) {
      final var ids = unknown.subList(from, Math.min(from + CHUNK, unknown.size()));
      manager.createQuery(query, Object.class).setParameter("ids", ids).getResultList().forEach(absent::remove);
    }
    return absent;
  }

  /** The most identifiers one query looks up. */
  private static final int CHUNK = 500;

  /**
   * Whether the persistence unit of {@code resolver}, an {@link EntityManager}, manages {@code
   * entity}.
   */
  static boolean manages(final Object resolver, final Class<?> entity) {
    try {
      ((EntityManager) resolver).getMetamodel().entity(entity);
      return true;
    } catch (final IllegalArgumentException notManaged) {
      return false;
    }
  }

  private static Map<String, ContainerCopy.Reference> discover(final Class<?> owner) {
    final var found = new HashMap<String, ContainerCopy.Reference>();
    final var seen = new HashSet<String>();
    for (var c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
      for (final Field field : c.getDeclaredFields()) {
        if (Modifier.isStatic(field.getModifiers()) || !seen.add(field.getName())) continue;
        final var reference = referenceOn(field, field.getType());
        if (reference != null) found.put(field.getName(), reference);
      }
    }
    for (final var name : Beans.propertyNames(owner)) {
      if (found.containsKey(name)) continue;
      final var getter = Beans.propertyGetter(owner, name);
      final var reference = getter == null ? null : referenceOn(getter, getter.getReturnType());
      if (reference != null) found.put(name, reference);
    }
    return Map.copyOf(found);
  }

  /** The reference {@code member}, of class {@code declared}, declares, or null. */
  private static ContainerCopy.Reference referenceOn(final AnnotatedElement member, final Class<?> declared) {
    final Class<?> target;
    final CascadeType[] cascades;
    final var manyToOne = member.getAnnotation(ManyToOne.class);
    final var oneToOne = member.getAnnotation(OneToOne.class);
    if (manyToOne != null) {
      target = manyToOne.targetEntity();
      cascades = manyToOne.cascade();
    } else if (oneToOne != null && oneToOne.mappedBy().isEmpty()) {
      target = oneToOne.targetEntity();
      cascades = oneToOne.cascade();
    } else return null;
    for (final var cascade : cascades) if (CREATING.contains(cascade.name())) return null;
    if (hibernateCascadeCreates(member)) return null;
    final var entity = target == void.class ? declared : target;
    if (!entity.isAnnotationPresent(Entity.class)) return null;
    final var identifiers = identifiersOf(entity);
    if (identifiers.size() != 1) return new ContainerCopy.Reference(entity, null, null, EntityManager.class);
    final var identifier = identifiers.getFirst();
    return new ContainerCopy.Reference(entity, identifier.getKey(), boxed(identifier.getValue()), EntityManager.class);
  }

  /**
   * Whether {@code member} carries Hibernate's {@code @Cascade} naming a cascade that creates what
   * the association is handed. The annotation's {@code value} is read reflectively, since Hibernate
   * is never linked.
   */
  private static boolean hibernateCascadeCreates(final AnnotatedElement member) {
    for (final Annotation annotation : member.getAnnotations()) {
      if (!annotation.annotationType().getName().equals(HIBERNATE_CASCADE)) continue;
      try {
        final var values = (Object[]) annotation.annotationType().getMethod("value").invoke(annotation);
        for (final var value : values) if (CREATING.contains(((Enum<?>) value).name())) return true;
      } catch (final ReflectiveOperationException unreadable) {
        return false;
      }
    }
    return false;
  }

  /**
   * The identifier properties of {@code entity}, each with its class as {@code entity} gives it:
   * {@link Id} or {@link EmbeddedId} on a field or a getter of the class or of a superclass. A
   * bridge method, which javac copies a getter's annotations onto with an erased return type, is
   * not one.
   */
  private static List<Map.Entry<String, Class<?>>> identifiersOf(final Class<?> entity) {
    final var bindings = bindingsOf(entity);
    final var found = new ArrayList<Map.Entry<String, Class<?>>>();
    final var names = new HashSet<String>();
    for (var c = entity; c != null && c != Object.class; c = c.getSuperclass()) {
      for (final Field field : c.getDeclaredFields()) {
        if (Modifier.isStatic(field.getModifiers()) || !identifies(field) || !names.add(field.getName())) continue;
        found.add(Map.entry(field.getName(), resolved(field.getGenericType(), field.getType(), bindings)));
      }
      for (final Method method : c.getDeclaredMethods()) {
        if (Modifier.isStatic(method.getModifiers()) || method.isBridge() || method.isSynthetic()) continue;
        if (method.getParameterCount() != 0 || !identifies(method)) continue;
        final var name = Beans.propertyOf(method.getName());
        if (names.add(name)) found.add(
          Map.entry(name, resolved(method.getGenericReturnType(), method.getReturnType(), bindings))
        );
      }
    }
    return found;
  }

  /**
   * What each type variable of a superclass of {@code type} stands for in {@code type}, read from
   * the type arguments each class gives its superclass.
   */
  private static Map<TypeVariable<?>, Type> bindingsOf(final Class<?> type) {
    final var bindings = new HashMap<TypeVariable<?>, Type>();
    for (var c = type; c != null && c != Object.class; c = c.getSuperclass()) {
      if (!(c.getGenericSuperclass() instanceof ParameterizedType parameterized)) continue;
      final var variables = c.getSuperclass().getTypeParameters();
      final var arguments = parameterized.getActualTypeArguments();
      for (var i = 0; i < variables.length; i++) bindings.put(variables[i], arguments[i]);
    }
    return bindings;
  }

  /** The class {@code generic} stands for under {@code bindings}, else {@code erased}. */
  private static Class<?> resolved(
    final Type generic,
    final Class<?> erased,
    final Map<TypeVariable<?>, Type> bindings
  ) {
    var type = generic;
    while (type instanceof TypeVariable<?> variable && bindings.containsKey(variable)) type = bindings.get(variable);
    if (type instanceof Class<?> cls) return cls;
    if (
      type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw
    ) return raw;
    return erased;
  }

  private static boolean identifies(final AnnotatedElement member) {
    return member.isAnnotationPresent(Id.class) || member.isAnnotationPresent(EmbeddedId.class);
  }

  /** {@code type}, or its wrapper where it is primitive. */
  private static Class<?> boxed(final Class<?> type) {
    return MethodType.methodType(type).wrap().returnType();
  }
}

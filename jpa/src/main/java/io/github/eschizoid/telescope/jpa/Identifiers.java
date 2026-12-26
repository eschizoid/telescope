package io.github.eschizoid.telescope.jpa;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The properties of an entity class whose values its persistence mapping generates, as it declares
 * them: an identifier, {@link Id} or {@link EmbeddedId}, with a generator, and a {@link Version},
 * on a field or a getter of the class or of a superclass. Found once per class.
 *
 * <p>An identifier is generated where it is {@link GeneratedValue}, or carries an annotation that
 * Hibernate's {@code org.hibernate.annotations.IdGeneratorType} marks as an identifier generator,
 * such as {@code @UuidGenerator}; that type is matched by name and never linked, so the module
 * needs no Hibernate. A generator another provider declares in an annotation of its own, and that
 * names no {@code @GeneratedValue}, is not seen, and its identifier is taken for an assigned one.
 *
 * <p>Touched only once {@link LoadStates#AVAILABLE} holds, since it links against the persistence
 * annotations.
 */
final class Identifiers {

  /** Hibernate's mark on an annotation that declares an identifier generator. */
  private static final String ID_GENERATOR_TYPE = "org.hibernate.annotations.IdGeneratorType";

  private Identifiers() {}

  /** The properties of each class whose value its persistence mapping generates. */
  private static final ClassValue<Set<String>> GENERATED = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(final Class<?> type) {
      final var names = new LinkedHashSet<String>();
      for (
        var declaring = type;
        declaring != null && declaring != Object.class;
        declaring = declaring.getSuperclass()
      ) {
        for (final var field : sorted(declaring.getDeclaredFields())) {
          if (!Modifier.isStatic(field.getModifiers()) && generatedValue(field)) names.add(field.getName());
        }
        for (final var method : sorted(declaring.getDeclaredMethods())) {
          if (Modifier.isStatic(method.getModifiers()) || !generatedValue(method)) continue;
          final var name = propertyOf(method);
          if (name != null) names.add(name);
        }
      }
      return Set.copyOf(names);
    }
  };

  /**
   * Whether property {@code property} of {@code type} holds a value its persistence mapping
   * generates: an identifier, {@link Id} or {@link EmbeddedId}, with a generator, or a {@link
   * Version}, declared on the field of its name or on its getter, in the class or a superclass.
   */
  static boolean generated(final Class<?> type, final String property) {
    return GENERATED.get(type).contains(property);
  }

  /** The properties of each class its persistence mapping declares a {@link Version}. */
  private static final ClassValue<Set<String>> VERSIONS = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(final Class<?> type) {
      final var names = new LinkedHashSet<String>();
      for (
        var declaring = type;
        declaring != null && declaring != Object.class;
        declaring = declaring.getSuperclass()
      ) {
        for (final var field : declaring.getDeclaredFields())
          if (!Modifier.isStatic(field.getModifiers()) && field.isAnnotationPresent(Version.class)) names.add(
            field.getName()
          );
        for (final var method : declaring.getDeclaredMethods()) {
          if (Modifier.isStatic(method.getModifiers()) || !method.isAnnotationPresent(Version.class)) continue;
          final var name = propertyOf(method);
          if (name != null) names.add(name);
        }
      }
      return Set.copyOf(names);
    }
  };

  /**
   * Whether property {@code property} of {@code type} is its {@link Version}, declared on the field
   * of its name or on its getter, in the class or a superclass.
   */
  static boolean version(final Class<?> type, final String property) {
    return VERSIONS.get(type).contains(property);
  }

  /** Whether {@code type} declares a {@link Version}, in the class or a superclass. */
  static boolean versioned(final Class<?> type) {
    return !VERSIONS.get(type).isEmpty();
  }

  private static boolean generatedValue(final AnnotatedElement member) {
    return member.isAnnotationPresent(Version.class) || (identifies(member) && generates(member));
  }

  private static boolean identifies(final AnnotatedElement member) {
    return member.isAnnotationPresent(Id.class) || member.isAnnotationPresent(EmbeddedId.class);
  }

  /**
   * Whether {@code member}'s value is generated: it is {@link GeneratedValue}, or carries an
   * annotation Hibernate marks as an identifier generator.
   */
  private static boolean generates(final AnnotatedElement member) {
    if (member.isAnnotationPresent(GeneratedValue.class)) return true;
    for (final var annotation : member.getAnnotations()) {
      for (final var mark : annotation.annotationType().getAnnotations())
        if (mark.annotationType().getName().equals(ID_GENERATOR_TYPE)) return true;
    }
    return false;
  }

  /** The members in name order, since reflection returns them in no specified order. */
  private static Field[] sorted(final Field[] fields) {
    Arrays.sort(fields, Comparator.comparing(Field::getName));
    return fields;
  }

  private static Method[] sorted(final Method[] methods) {
    Arrays.sort(methods, Comparator.comparing(Method::getName));
    return methods;
  }

  /** The bean property a getter reads, or null for a method that is no getter. */
  private static String propertyOf(final Method method) {
    if (method.getParameterCount() != 0) return null;
    final var name = method.getName();
    final var prefix = name.startsWith("get") ? 3 : name.startsWith("is") ? 2 : 0;
    if (prefix == 0 || name.length() == prefix) return null;
    final var rest = name.substring(prefix);
    if (
      rest.length() > 1 && Character.isUpperCase(rest.charAt(1)) && Character.isUpperCase(rest.charAt(0))
    ) return rest;
    return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
  }
}

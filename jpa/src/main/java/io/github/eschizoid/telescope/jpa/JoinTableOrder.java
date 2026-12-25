package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.internal.Beans;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;

/**
 * The lists a persistence provider cannot reorder where they are: a {@code @OneToMany} held in a
 * join table, with no {@code mappedBy} and no {@code @JoinColumn}, kept in order by an
 * {@code @OrderColumn}. The join table holds each element once, so the provider, updating the rows
 * one place at a time, meets an element at two places and breaks that key. Read once per class.
 */
final class JoinTableOrder {

  private static final ClassValue<Set<String>> OF = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(final Class<?> type) {
      return discover(type);
    }
  };

  private JoinTableOrder() {}

  /** Whether collection {@code property} of {@code owner} is such a list. */
  static boolean of(final Class<?> owner, final String property) {
    return OF.get(owner).contains(property);
  }

  private static Set<String> discover(final Class<?> owner) {
    final var found = new HashSet<String>();
    final var seen = new HashSet<String>();
    for (var c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
      for (final Field field : c.getDeclaredFields()) {
        if (Modifier.isStatic(field.getModifiers()) || !seen.add(field.getName())) continue;
        if (joinTableOrdered(field)) found.add(field.getName());
      }
    }
    for (final var name : Beans.propertyNames(owner)) {
      if (found.contains(name)) continue;
      final var getter = Beans.propertyGetter(owner, name);
      if (getter != null && joinTableOrdered(getter)) found.add(name);
    }
    return Set.copyOf(found);
  }

  private static boolean joinTableOrdered(final AnnotatedElement element) {
    final var many = element.getAnnotation(OneToMany.class);
    return (
      many != null &&
      many.mappedBy().isEmpty() &&
      element.getAnnotation(OrderColumn.class) != null &&
      element.getAnnotation(JoinColumn.class) == null
    );
  }
}

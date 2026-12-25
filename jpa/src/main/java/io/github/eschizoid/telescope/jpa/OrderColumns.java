package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.internal.Beans;
import jakarta.persistence.OrderColumn;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;

/**
 * The lists whose order the persistence mapping stores, by an {@code @OrderColumn} on the field of
 * the property's name or on its getter, the first found walking from the class up its superclasses.
 * Read once per class.
 */
final class OrderColumns {

  private static final ClassValue<Set<String>> OF = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(final Class<?> type) {
      return discover(type);
    }
  };

  private OrderColumns() {}

  /** Whether the order of list {@code property} of {@code owner} is stored. */
  static boolean of(final Class<?> owner, final String property) {
    return OF.get(owner).contains(property);
  }

  private static Set<String> discover(final Class<?> owner) {
    final var found = new HashSet<String>();
    final var seen = new HashSet<String>();
    for (var c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
      for (final Field field : c.getDeclaredFields()) {
        if (Modifier.isStatic(field.getModifiers()) || !seen.add(field.getName())) continue;
        if (field.getAnnotation(OrderColumn.class) != null) found.add(field.getName());
      }
    }
    for (final var name : Beans.propertyNames(owner)) {
      if (found.contains(name)) continue;
      final var getter = Beans.propertyGetter(owner, name);
      if (getter != null && getter.getAnnotation(OrderColumn.class) != null) found.add(name);
    }
    return Set.copyOf(found);
  }
}

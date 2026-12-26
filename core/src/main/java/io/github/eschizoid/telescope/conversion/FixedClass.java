package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.FixedCheck;
import io.github.eschizoid.telescope.internal.ResultCheck;

/**
 * The check a conversion makes of a value handed across unchanged into a property whose class fixes
 * the type variable the property is declared with, where the other side passes that variable
 * through. A chain on the runtime path makes it for such a property, and the code generated for a
 * chain calls it where it casts the value to the fixed class, so the two paths refuse the same
 * value in the same words.
 *
 * <p>Public so generated code in any package can call it; not meant to be called directly.
 */
public final class FixedClass {

  private FixedClass() {}

  /**
   * {@code value} itself, when it is null or an instance of {@code fixed}.
   *
   * @param value the value handed across
   * @param fixed the class the receiving side fixes the variable to
   * @param owner the class whose property is written
   * @param property the name of the property written
   * @param <V> the type the value is held as
   * @return {@code value}
   * @throws ClassCastException naming the property, the value's class and {@code fixed} when the
   *     value is of another class
   */
  public static <V> V checked(final V value, final Class<?> fixed, final Class<?> owner, final String property) {
    return FixedCheck.checked(value, fixed, owner, property);
  }

  /**
   * {@code value} itself, when it is null or an instance of {@code expected}: the check a generated
   * class makes of a conversion's result before it writes it through the member the property's type
   * chooses, which takes {@code expected}, where the conversion is typed wider than that.
   *
   * @param value the conversion's result
   * @param expected the class the member takes, its wrapper where that is primitive
   * @param owner the class whose property is written
   * @param property the name of the property written
   * @param <V> the type the value is held as
   * @return {@code value}
   * @throws ClassCastException naming the property, the value's class and {@code expected} when the
   *     value is of another class
   */
  public static <V> V result(final V value, final Class<?> expected, final Class<?> owner, final String property) {
    return ResultCheck.checked(value, expected, owner, property);
  }

  /**
   * {@code value} itself, when it is null or an instance of {@code expected}: the check a generated
   * class makes of a value read from a property declared with a type variable before it hands it to
   * a conversion that takes {@code expected}, a class narrower than the variable's bound.
   *
   * @param value the value read
   * @param expected the class the conversion takes
   * @param owner the class whose property is read
   * @param property the name of the property read
   * @param <V> the type the value is held as
   * @return {@code value}
   * @throws ClassCastException naming the property, the value's class and {@code expected} when the
   *     value is of another class
   */
  public static <V> V argument(final V value, final Class<?> expected, final Class<?> owner, final String property) {
    return ResultCheck.argument(value, expected, owner, property);
  }

  /**
   * {@link #result}, with {@code fallback} in place of a null {@code value}: what a constructor or
   * builder argument of a primitive type takes for a result that is null.
   *
   * @param value the conversion's result
   * @param expected the wrapper of the primitive the member takes
   * @param owner the class whose property is written
   * @param property the name of the property written
   * @param fallback the primitive's default, boxed
   * @return {@code value}, or {@code fallback} when it is null
   * @throws ClassCastException naming the property, the value's class and {@code expected} when the
   *     value is of another class
   */
  public static Object resultOr(
    final Object value,
    final Class<?> expected,
    final Class<?> owner,
    final String property,
    final Object fallback
  ) {
    return value == null ? fallback : ResultCheck.checked(value, expected, owner, property);
  }
}

package io.github.eschizoid.telescope.internal.pairing;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.OffsetTime;
import java.time.Period;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.UUID;

/**
 * The words of {@code check}: the reason a value is refused, worded by the type the property
 * wanted, and the words around a refusal of several values. A reason never holds the value that was
 * sent, so it can go into a log and into an answer whatever was typed into the field.
 */
public final class CheckWording {

  private CheckWording() {}

  /**
   * Why a value could not become a {@code wanted}: {@code not a number} for any number, {@code not
   * a date} for a {@code LocalDate}, {@code not one of DE, ES, US} for an enum, {@code not a UUID},
   * for any other class of the JDK {@code not a} and its name, and {@code not a valid value} for
   * text, for any object, and for a class of the application, whose name a client has no use for.
   */
  public static String reason(final Class<?> wanted) {
    final var type = boxed(wanted);
    if (type.isEnum()) {
      final var names = new ArrayList<String>();
      for (final var constant : type.getEnumConstants()) names.add(((Enum<?>) constant).name());
      return "not one of " + String.join(", ", names);
    }
    if (Number.class.isAssignableFrom(type) || type == BigDecimal.class || type == BigInteger.class) {
      return "not a number";
    }
    if (type == Boolean.class) return "not true or false";
    if (type == Character.class) return "not one character";
    if (type == LocalDate.class) return "not a date";
    if (type == LocalTime.class || type == OffsetTime.class) return "not a time";
    if (
      type == LocalDateTime.class ||
      type == OffsetDateTime.class ||
      type == ZonedDateTime.class ||
      type == Instant.class
    ) return "not a date and time";
    if (type == Duration.class) return "not a duration";
    if (type == Period.class) return "not a period";
    if (type == UUID.class) return "not a UUID";
    // Text, any object and a class of the application are no value a client knows by name, so the
    // reason names none.
    if (
      type == Object.class || type == String.class || type == CharSequence.class || !type.getName().startsWith("java.")
    ) return "not a valid value";
    final var name = type.getSimpleName();
    return "not " + ("AEIOU".indexOf(Character.toUpperCase(name.charAt(0))) >= 0 ? "an " : "a ") + name;
  }

  /**
   * The reason for a value refused as not being {@code what}, the type with its article as {@link
   * PairingMessages#scalarPhrase} writes it, in the words {@link #reason} gives a type.
   */
  public static String whatNot(final String what) {
    final var type = what.replaceFirst("^(an?|the) ", "");
    return switch (type) {
      case
        "byte",
        "short",
        "int",
        "long",
        "float",
        "double",
        "Byte",
        "Short",
        "Integer",
        "Long",
        "Float",
        "Double",
        "BigInteger",
        "BigDecimal",
        "number" -> "not a number";
      case "boolean", "Boolean" -> "not true or false";
      case "char", "Character" -> "not one character";
      case "String" -> "not text";
      default -> type.startsWith("constant of ") ? "not one of the constants of " + type.substring(12) : "not " + what;
    };
  }

  /** Where a refusal of text in {@link PairingMessages#notAValue}'s words was read, and why. */
  public record TextRefused(String field, String reason) {}

  /**
   * The place and reason of {@code message}, a refusal of text a built-in conversion gives in
   * {@link PairingMessages#notAValue}'s words, {@code 'qty' got "x", not an int}, never the value;
   * null for any other message.
   */
  public static TextRefused textRefused(final String message) {
    if (message == null || !message.startsWith("'")) return null;
    final var first = message.lines().findFirst().orElse("");
    final var close = first.indexOf("' got ");
    final var not = first.lastIndexOf(", not ");
    if (close < 1 || not < close) return null;
    final var named = first.substring(1, close);
    final var renamed = named.indexOf(" → ");
    return new TextRefused(renamed < 0 ? named : named.substring(0, renamed), whatNot(first.substring(not + 6)));
  }

  /** Why a null was refused for a property that cannot hold one, a primitive. */
  public static String valueNeeded() {
    return "a value is needed here";
  }

  /**
   * How a refusal of {@code count} values, more than one, sums itself up: {@code 3 values were
   * refused}.
   */
  public static String refusedCount(final int count) {
    return count + " values were refused";
  }

  /**
   * The line {@code map} adds under its refusal of a value a client may have sent, which {@code
   * check} names in an answer instead of failing.
   */
  public static String clientSent() {
    return "If a client sent this value, call check in place of map: it names the field in a 422";
  }

  /**
   * What {@code map} throws for a value of {@code place} refused for {@code reason}, by the mapper
   * {@code mapper} making a {@code made}: the words {@code trace} leads with, and a line saying
   * that {@code check} gives every problem at once.
   */
  public static String couldNotMake(final String mapper, final String made, final String place, final String reason) {
    final var article = "AEIOU".indexOf(Character.toUpperCase(made.charAt(0))) >= 0 ? "an " : "a ";
    return (
      mapper +
      " could not make " +
      article +
      made +
      ": " +
      (place == null || place.isEmpty() ? reason : place + " (" + reason + ")") +
      "\n\n    check(value), in place of map(value), gives every problem at once, each with its place"
    );
  }

  private static Class<?> boxed(final Class<?> type) {
    if (!type.isPrimitive()) return type;
    if (type == int.class) return Integer.class;
    if (type == long.class) return Long.class;
    if (type == double.class) return Double.class;
    if (type == float.class) return Float.class;
    if (type == short.class) return Short.class;
    if (type == byte.class) return Byte.class;
    if (type == char.class) return Character.class;
    if (type == boolean.class) return Boolean.class;
    return type;
  }
}

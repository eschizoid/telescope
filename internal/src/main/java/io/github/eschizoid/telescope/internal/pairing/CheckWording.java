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
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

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
   * {@link PairingMessages#notAValue}'s words, {@code 'qty' is not a number}; null for any other
   * message.
   */
  public static TextRefused textRefused(final String message) {
    if (message == null || !message.startsWith("'")) return null;
    final var first = message.lines().findFirst().orElse("");
    final var close = first.indexOf("' is not ");
    if (close < 1) return null;
    final var named = first.substring(1, close);
    final var renamed = named.indexOf(" → ");
    return new TextRefused(renamed < 0 ? named : named.substring(0, renamed), first.substring(close + 5));
  }

  /** Why a null was refused for a property that cannot hold one, a primitive. */
  public static String missing() {
    return "missing";
  }

  /**
   * How a refusal of {@code count} values, more than one, sums itself up: {@code 3 values are
   * wrong}.
   */
  public static String wrongCount(final int count) {
    return count + " values are wrong";
  }

  /**
   * Whether {@code reason} is one of telescope's own, which says what the value is not, that it is
   * missing, unknown or already taken, or that it was sent twice, and so follows {@code is}; a
   * reason an application wrote follows {@code was refused,}. A reason of the application's that
   * says what the value is not reads as telescope's does.
   */
  public static boolean own(final String reason) {
    return (
      reason.startsWith("not ") ||
      reason.startsWith("missing") ||
      reason.startsWith("sent twice") ||
      reason.equals(unknown()) ||
      reason.equals(alreadyTaken())
    );
  }

  /** Why a key that names nothing held was refused. */
  public static String unknown() {
    return "unknown";
  }

  /** Why a value another object already holds, where one may hold it, was refused. */
  public static String alreadyTaken() {
    return "already taken";
  }

  /**
   * The sentence naming the value at {@code place} refused for {@code reason}: {@code
   * lines[1].quantity is not a number} for a reason of telescope's own, {@code lines[1].sku was
   * refused, no product with SKU BAG-99} for one an application wrote. With no place, telescope's
   * own reason is said of {@code the value}, and an application's is the sentence alone, as {@code
   * the order cannot be priced}.
   */
  public static String said(final String place, final String reason) {
    final var placed = place != null && !place.isEmpty();
    if (own(reason)) return (placed ? place : "the value") + " is " + reason;
    return placed ? place + " was refused, " + reason : reason;
  }

  /**
   * A refusal of the values at {@code places}, each refused for the reason at its position in
   * {@code reasons}, on one line, as a 422 says it with no mapper's name: {@link #said} for one
   * value, a line break in its reason read as a space, and for several how many and where, the
   * first {@code named} places and an ellipsis after them: {@code 3 values are wrong:
   * lines[1].quantity, lines[3].quantity, deliverOn}. A value with no place is not named among
   * them.
   */
  public static String detail(final List<String> places, final List<String> reasons, final int named) {
    if (places.size() == 1) return said(places.getFirst(), oneLine(reasons.getFirst()));
    final var shown = new ArrayList<String>();
    for (final var place : places) if (place != null && shown.size() <= named) shown.add(place);
    if (shown.isEmpty()) return wrongCount(places.size());
    final var more = shown.size() > named;
    return (
      wrongCount(places.size()) + ": " + String.join(", ", more ? shown.subList(0, named) : shown) + (more ? ", …" : "")
    );
  }

  /** A line break, with the spaces around it. */
  private static final Pattern LINE_BREAK = Pattern.compile("\\s*\\R\\s*");

  /** {@code reason} on one line: each line break, with the spaces around it, is one space. */
  private static String oneLine(final String reason) {
    return LINE_BREAK.matcher(reason).replaceAll(" ");
  }

  /**
   * A refusal of the values at {@code places}, led by {@code lead}, the mapper and what it could
   * not do: {@link #said} after it for one value, in one line, and for several how many, then a
   * table of a row for each, its {@code FIELD} and its {@code REASON}: {@code 3 values are wrong}
   * and {@code lines[1].quantity not a number}.
   */
  public static String led(final String lead, final List<String> places, final List<String> reasons) {
    return lead + ": " + unled(places, reasons);
  }

  /**
   * The values at {@code places} refused for {@code reasons}, as {@code check} prints them where no
   * mapper is named: {@link #said} for one value, and for several how many, then the table {@link
   * #led} gives them.
   */
  public static String unled(final List<String> places, final List<String> reasons) {
    if (places.size() == 1) return said(places.getFirst(), reasons.getFirst());
    final var rows = new ArrayList<Columns.Row>(places.size() + 1);
    rows.add(Columns.Row.of(Columns.Mark.NONE, "FIELD", "REASON"));
    for (var i = 0; i < places.size(); i++) {
      rows.add(Columns.Row.of(Columns.Mark.NONE, shown(places.get(i)), reasons.get(i)));
    }
    return wrongCount(places.size()) + "\n\n" + String.join("\n", Columns.lay(rows, 2, false));
  }

  /** {@code place} as a row of several refused values shows it: {@code (the whole)} for none. */
  private static String shown(final String place) {
    return place == null || place.isEmpty() ? "(the whole)" : place;
  }

  /**
   * What an updater {@code updater} could not do with a {@code held}: {@code could not change the
   * Order}.
   */
  public static String couldNotChange(final String updater, final String held) {
    return updater + " could not change the " + held;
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
    return (
      couldNotMake(mapper, made) +
      ": " +
      said(place, reason) +
      "\n\n  check(value), in place of map(value), gives every problem at once, each with its place"
    );
  }

  /** What the mapper {@code mapper} could not do: {@code could not make an Order}. */
  public static String couldNotMake(final String mapper, final String made) {
    final var article = "AEIOU".indexOf(Character.toUpperCase(made.charAt(0))) >= 0 ? "an " : "a ";
    return mapper + " could not make " + article + made;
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

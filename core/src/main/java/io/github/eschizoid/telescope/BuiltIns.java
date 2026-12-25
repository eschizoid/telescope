package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.Scalar;
import java.io.Serial;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.function.Function;

/**
 * The runtime side of the conversions the shared pairing spec builds in between two scalars: the
 * {@code Iso} a property of one scalar takes into a property of another, each direction calling the
 * JDK method the generated bridge calls for the same pair, so both paths parse, write and widen a
 * value alike and fail on the same values with the same message.
 *
 * <p>A null converts to null, or to the default of a primitive it is written into, but in a chain,
 * which refuses that null where it is written. A {@code String} is parsed by the number's own
 * {@code parseX} or {@code String} constructor, an enum's {@code valueOf}, and for a boolean as
 * {@code true} or {@code false} in any case; a {@code String} none of these accepts fails with the
 * property and the value named. A value is written as text by {@code String.valueOf}, which for an
 * enum constant is its name.
 */
final class BuiltIns {

  private BuiltIns() {}

  /**
   * Text a built-in conversion of the conversion {@code check} runs cannot read as the {@code
   * wanted} it parses into, which {@code check} records as a problem worded by that type. The
   * conversion {@code map} runs throws a plain {@link IllegalArgumentException} instead.
   */
  static final class NotAValue extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient Class<?> wanted;

    NotAValue(final String message, final Throwable cause, final Class<?> wanted) {
      super(message, cause);
      this.wanted = wanted;
    }

    /** Why the text was refused, worded by the type it was to become, without the text. */
    String reason() {
      return CheckWording.reason(wanted);
    }
  }

  /**
   * The conversion between a property of {@code source}, the scalar {@code from}, and one of {@code
   * target}, the scalar {@code to}. A pair the spec converts forward only, a widening, has a
   * backward that refuses, which no forward-only mapper calls. {@code enumName} is the name in
   * source of the enum on either side, or null where neither is one. Where {@code nullStays}, a
   * null converts to null into a primitive too, for a chain, which refuses it where it is written.
   * Where {@code clientValues}, as in the mapper of a chain, a refusal of text says under it that
   * {@code check} names the value's field instead. Where {@code checks}, as in the conversion
   * {@code check} runs, it is a {@link NotAValue}.
   */
  static Iso<Object, Object> iso(
    final Class<?> source,
    final Class<?> target,
    final Scalar from,
    final Scalar to,
    final String componentName,
    final String enumName,
    final boolean nullStays,
    final boolean clientValues,
    final boolean checks
  ) {
    final var forward = direction(source, target, from, to, componentName, enumName, nullStays, clientValues, checks);
    if (from != Scalar.STRING && to != Scalar.STRING) {
      return Iso.of(forward, value -> {
        throw new UnsupportedOperationException(
          PairingMessages.wideningOneWay(componentName, source.getTypeName(), target.getTypeName())
        );
      });
    }
    return Iso.of(
      forward,
      direction(target, source, to, from, componentName, enumName, nullStays, clientValues, checks)
    );
  }

  /** One direction: from a value of {@code in}, the scalar {@code from}, to {@code out}'s. */
  private static Function<Object, Object> direction(
    final Class<?> in,
    final Class<?> out,
    final Scalar from,
    final Scalar to,
    final String componentName,
    final String enumName,
    final boolean nullStays,
    final boolean clientValues,
    final boolean checks
  ) {
    final Object onNull = out.isPrimitive() && !nullStays ? Placeholders.primitiveDefault(out) : null;
    final Function<Object, Object> convert;
    if (from == Scalar.STRING) {
      convert = parse(
        out,
        to,
        componentName,
        PairingMessages.scalarPhrase(to, out.isPrimitive(), enumName),
        clientValues,
        checks
      );
    } else if (to == Scalar.STRING) {
      convert = from == Scalar.ENUM ? value -> ((Enum<?>) value).name() : String::valueOf;
    } else {
      convert = widen(from, to);
    }
    return value -> value == null ? onNull : convert.apply(value);
  }

  /** The parse of a {@code String} into {@code to}, held in the class {@code out}. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Function<Object, Object> parse(
    final Class<?> out,
    final Scalar to,
    final String componentName,
    final String what,
    final boolean clientValues,
    final boolean checks
  ) {
    final Function<String, Object> parse = switch (to) {
      case BYTE -> Byte::parseByte;
      case SHORT -> Short::parseShort;
      case INT -> Integer::parseInt;
      case LONG -> Long::parseLong;
      case FLOAT -> Float::parseFloat;
      case DOUBLE -> Double::parseDouble;
      case BIG_INTEGER -> BigInteger::new;
      case BIG_DECIMAL -> BigDecimal::new;
      case BOOLEAN -> BuiltIns::parseBoolean;
      case ENUM -> text -> Enum.valueOf((Class) out, text);
      case CHAR, STRING -> throw new IllegalStateException("no built-in parse into " + to);
    };
    return value -> {
      final var text = (String) value;
      try {
        return parse.apply(text);
      } catch (final IllegalArgumentException e) {
        // NumberFormatException is one, and so is what Enum.valueOf throws for an unknown name.
        final var refusal = PairingMessages.notAValue(componentName, text, what);
        if (checks) throw new NotAValue(refusal, e, out);
        throw new IllegalArgumentException(clientValues ? refusal + "\n    " + CheckWording.clientSent() : refusal, e);
      }
    };
  }

  /** {@code true} or {@code false} in any case, and nothing else. */
  private static Boolean parseBoolean(final String text) {
    if (text.equalsIgnoreCase("true")) return Boolean.TRUE;
    if (text.equalsIgnoreCase("false")) return Boolean.FALSE;
    throw new IllegalArgumentException(text);
  }

  /** The widening of a value of the number {@code from} into {@code to}. */
  private static Function<Object, Object> widen(final Scalar from, final Scalar to) {
    final Function<Object, Number> number =
      from == Scalar.CHAR ? value -> (int) (Character) value : value -> (Number) value;
    return switch (to) {
      case SHORT -> value -> number.apply(value).shortValue();
      case INT -> value -> number.apply(value).intValue();
      case LONG -> value -> number.apply(value).longValue();
      case FLOAT -> value -> number.apply(value).floatValue();
      case DOUBLE -> value -> number.apply(value).doubleValue();
      case BIG_INTEGER -> value -> BigInteger.valueOf(number.apply(value).longValue());
      case BIG_DECIMAL -> from == Scalar.BIG_INTEGER
        ? value -> new BigDecimal((BigInteger) value)
        : value -> BigDecimal.valueOf(number.apply(value).longValue());
      default -> throw new IllegalStateException("no built-in widening from " + from + " to " + to);
    };
  }
}

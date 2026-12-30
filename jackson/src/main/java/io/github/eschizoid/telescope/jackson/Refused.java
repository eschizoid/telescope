package io.github.eschizoid.telescope.jackson;

import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.BiFunction;
import tools.jackson.core.JsonParser;

/**
 * A value the binder refuses, on its way out of the nested readers. Each level it passes through
 * adds where it is, a property or an element position, so the innermost reader needs no path and a
 * value that binds pays nothing for one. A property is added by its Java name and by the JSON key
 * it reads, so a message can point at both the code and the payload. {@link JsonBinder} turns it
 * into the {@link IllegalArgumentException} a caller sees, with the message rendered once the path
 * is complete.
 */
final class Refused extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient ArrayDeque<String> names = new ArrayDeque<>();
  private final transient ArrayDeque<String> keys = new ArrayDeque<>();

  /** The message, given the path by Java names and the path by JSON keys. */
  private final transient BiFunction<String, String, String> message;

  private Refused(final BiFunction<String, String, String> message, final Throwable cause) {
    super(null, cause, false, false);
    this.message = message;
  }

  /**
   * The value under the parser's current token, which is not {@code what}: a value the property's
   * type does not take, or one it takes but cannot hold, such as an integer past its range.
   */
  static Refused value(final JsonParser parser, final String what, final Throwable cause) {
    return because(parser, CheckWording.whatNot(what), cause);
  }

  /**
   * The value under the parser's current token, which is no {@code wanted}, in the words {@link
   * CheckWording#reason} gives the class.
   */
  static Refused wanted(final JsonParser parser, final Class<?> wanted, final Throwable cause) {
    return because(parser, CheckWording.reason(wanted), cause);
  }

  /** The value under the parser's current token, refused for {@code reason}, never shown. */
  private static Refused because(final JsonParser parser, final String reason, final Throwable cause) {
    final var at = parser.currentTokenLocation();
    final var line = at.getLineNr();
    final var column = at.getColumnNr();
    return new Refused((path, jsonPath) -> PairingMessages.jsonNotAValue(path, jsonPath, reason, line, column), cause);
  }

  /**
   * The object under the parser, on its {@code END_OBJECT}, which carries no value for the required
   * keys {@code missing}.
   */
  static Refused missing(final JsonParser parser, final List<String> missing) {
    final var at = parser.currentTokenLocation();
    final var line = at.getLineNr();
    final var column = at.getColumnNr();
    return new Refused(
      (path, jsonPath) -> PairingMessages.jsonMissingRequired(path, jsonPath, missing, line, column),
      null
    );
  }

  /** The refusal, now inside the property {@code name}, read from the JSON key {@code key}. */
  Refused under(final String name, final String key) {
    names.addFirst(name);
    keys.addFirst(key);
    return this;
  }

  /** The refusal, now inside the element at {@code position} of a list, a set or an object. */
  Refused at(final Object position) {
    final var segment = PairingMessages.elementPosition(position);
    names.addFirst(segment);
    keys.addFirst(segment);
    return this;
  }

  /** The exception a caller sees. */
  IllegalArgumentException toException() {
    return new IllegalArgumentException(getMessage(), getCause());
  }

  @Override
  public String getMessage() {
    return message.apply(path(names), path(keys));
  }

  /**
   * The path the levels added, properties joined by a dot and positions written after what holds
   * them: {@code lines[1].quantity}.
   */
  private static String path(final ArrayDeque<String> segments) {
    final var path = new StringBuilder();
    for (final var segment : segments) {
      if (!segment.startsWith("[") && !path.isEmpty()) path.append('.');
      path.append(segment);
    }
    return path.toString();
  }
}

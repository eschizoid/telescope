package io.github.eschizoid.telescope.internal.pairing;

import java.io.Serial;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * A value an untyped map holds that its declared type does not take, or a map without a value its
 * target requires, on its way out of the nested conversions. Each level it passes through adds
 * where it is, a property or an element position, so the innermost conversion needs no path and a
 * value that converts pays nothing for one. The message is rendered from the complete path when it
 * is read, in the words {@link CheckWording#said} and {@link PairingMessages#mapMissingRequired}
 * give.
 *
 * <p>It is the {@link IllegalArgumentException} a caller of {@code Telescope.fromMap} or of a
 * generated {@code @FromMap} binder sees, and the one a {@code map(...).to(...)} mapper throws for
 * a null it would have to write into a primitive or for text a built-in conversion could not take,
 * its path named by the source properties and positions it was read through.
 */
public final class ValueRefused extends IllegalArgumentException {

  @Serial
  private static final long serialVersionUID = 1L;

  private final transient ArrayDeque<String> segments = new ArrayDeque<>();

  /** The message, given the path. */
  private final transient Function<String, String> message;

  /** Whether it refuses a null a primitive would have to take. */
  private final boolean needed;

  /** Whether it refuses text a built-in conversion could not take, which {@link #text} makes. */
  private boolean textual;

  /** The keys a map carries no value for, where {@link #missing} made it; null otherwise. */
  private transient List<String> missingKeys;

  private ValueRefused(final Function<String, String> message, final Throwable cause) {
    this(message, cause, false);
  }

  private ValueRefused(final Function<String, String> message, final Throwable cause, final boolean needed) {
    super((String) null, cause);
    this.message = message;
    this.needed = needed;
  }

  /** Why the value is refused, in words that never hold it, as {@code check} names it. */
  private String reason = CheckWording.missing();

  /** Why the value is refused, in words that never hold the value that was sent. */
  public String reason() {
    return reason;
  }

  /** Whether this refuses a null a primitive would have to take, as {@link #needed} makes one. */
  public boolean isNeeded() {
    return needed;
  }

  /**
   * The refusal of a value that is not {@code what}: a value of a kind the declared type does not
   * take, or one it takes but cannot hold, such as an integer past its range. It reads as {@code
   * check} words it, {@code lines[1].quantity is not a number}, and never shows the value.
   *
   * @param what the declared type with its article, as {@link PairingMessages#scalarPhrase} writes
   *     a scalar
   */
  public static ValueRefused value(final String what, final Throwable cause) {
    return because(CheckWording.whatNot(what), cause);
  }

  /**
   * The refusal of a value that is no {@code wanted}, in the words {@link CheckWording#reason}
   * gives the class: {@code not one of NEW, PAID} for an enum, {@code not a date} for a {@code
   * LocalDate}.
   */
  public static ValueRefused wanted(final Class<?> wanted, final Throwable cause) {
    return because(CheckWording.reason(wanted), cause);
  }

  /** The refusal of a value for {@code reason}, after its place. */
  private static ValueRefused because(final String reason, final Throwable cause) {
    final var refused = new ValueRefused(path -> CheckWording.said(path, reason), cause);
    refused.reason = reason;
    return refused;
  }

  /**
   * The refusal of a map that carries no value for the required keys {@code missing}.
   *
   * @param missing the keys the map carries no value for
   */
  public static ValueRefused missing(final List<String> missing) {
    final var named = List.copyOf(missing);
    final var refused = new ValueRefused(path -> PairingMessages.mapMissingRequired(path, named), null);
    refused.missingKeys = named;
    return refused;
  }

  /**
   * The refusal of a null that would have to be written into {@code property}, a primitive of type
   * {@code type}, in the words {@link PairingMessages#missing} gives, after the path where there is
   * one: {@code items[1].quantity is missing (Item.quantity is an int)}.
   *
   * @param property the primitive property, as {@code Item.quantity}
   * @param type the primitive, as {@code int}
   */
  public static ValueRefused needed(final String property, final String type) {
    final var reason = PairingMessages.missing(property, type);
    return new ValueRefused(path -> CheckWording.said(path, reason), null, true);
  }

  /**
   * {@code failure} as a refusal the levels around it add their place to, where it is telescope's
   * refusal of text a built-in conversion could not take, in {@link PairingMessages#notAValue}'s
   * words with the line {@code map} adds under them; null for anything else, as what a step of the
   * developer's own throws. Its place opens with the property the text names, with any position in
   * it, as {@code counts[1]}, and its message is the text's, naming the whole place.
   */
  public static ValueRefused text(final RuntimeException failure) {
    if (!(failure instanceof IllegalArgumentException) || failure instanceof ValueRefused) return null;
    final var message = failure.getMessage();
    if (message == null || !message.contains(CheckWording.clientSent())) return null;
    final var text = CheckWording.textRefused(message);
    if (text == null) return null;
    final var rest = message.substring(message.indexOf("' is not "));
    final var refused = new ValueRefused(path -> "'" + path + rest, failure.getCause());
    refused.segments.add(text.field());
    refused.reason = text.reason();
    refused.textual = true;
    refused.setStackTrace(failure.getStackTrace());
    return refused;
  }

  /**
   * {@code refused}, a value telescope's own conversions refuse, as the chain {@code mapper} making
   * a {@code made} refuses it on either path: in {@code check}'s words with its place, led by the
   * mapper and what it could not make; null for anything else, as what a step of the developer's
   * own throws, which is thrown as it is.
   */
  public static ValueRefused worded(final IllegalArgumentException refused, final String mapper, final Class<?> made) {
    final String place;
    final String reason;
    if (refused instanceof ValueRefused value) {
      place = value.path();
      final var constants = value.textual ? enumOf(value.getCause(), made.getClassLoader()) : null;
      reason = constants == null ? value.reason() : CheckWording.reason(constants);
    } else {
      final var message = refused.getMessage();
      final var text =
        message == null || !message.contains(CheckWording.clientSent()) ? null : CheckWording.textRefused(message);
      if (text == null) return null;
      place = text.field();
      final var constants = enumOf(refused.getCause(), made.getClassLoader());
      reason = constants == null ? text.reason() : CheckWording.reason(constants);
    }
    final var worded = couldNotMake(mapper, made.getSimpleName(), place, reason, refused.getCause());
    worded.setStackTrace(refused.getStackTrace());
    return worded;
  }

  /**
   * The enum {@code cause} names, what {@code Enum.valueOf} throws for a name it lacks, as {@code
   * No enum constant shop.Status.SHIPPED}, found through {@code loader}; null for any other cause
   * or a class not found.
   */
  private static Class<?> enumOf(final Throwable cause, final ClassLoader loader) {
    final var prefix = "No enum constant ";
    if (!(cause instanceof IllegalArgumentException) || cause.getMessage() == null) return null;
    final var message = cause.getMessage();
    if (!message.startsWith(prefix) || message.lastIndexOf('.') <= prefix.length()) return null;
    final var name = message.substring(prefix.length(), message.lastIndexOf('.'));
    try {
      final var found = Class.forName(name, false, loader);
      return found.isEnum() ? found : null;
    } catch (final ClassNotFoundException | LinkageError __) {
      return null;
    }
  }

  /**
   * The refusal a chain's mapper {@code mapper}, making a {@code made}, gives for the value at
   * {@code place} refused for {@code reason}, in {@link CheckWording#couldNotMake}'s words, which a
   * chain converting through it names again from its own source, the levels around adding where it
   * is.
   */
  public static ValueRefused couldNotMake(
    final String mapper,
    final String made,
    final String place,
    final String reason,
    final Throwable cause
  ) {
    final var refused = new ValueRefused(path -> CheckWording.couldNotMake(mapper, made, path, reason), cause);
    if (place != null && !place.isEmpty()) refused.segments.add(place);
    refused.reason = reason;
    return refused;
  }

  /**
   * The refusal, now inside the property {@code name}; unchanged for a null {@code name}, which is
   * an element whose container adds its position.
   */
  public ValueRefused under(final String name) {
    if (name != null) segments.addFirst(name);
    return this;
  }

  /** The refusal, now inside the element at {@code position} of a list, a set or a map. */
  public ValueRefused at(final Object position) {
    segments.addFirst(PairingMessages.elementPosition(position));
    return this;
  }

  /**
   * The path the levels added, properties joined by a dot and positions written after what holds
   * them: {@code lines[1].quantity}. Empty before any level has added one.
   */
  public String path() {
    final var path = new StringBuilder();
    for (final var segment : segments) {
      if (!segment.startsWith("[") && !path.isEmpty()) path.append('.');
      path.append(segment);
    }
    return path.toString();
  }

  /**
   * The place of each value refused, each refused for {@link #reason()}: every key a map carries no
   * value for, inside the path, and otherwise the path alone, or null where no level added one.
   */
  public List<String> places() {
    final var path = path();
    if (missingKeys == null) return Collections.singletonList(path.isEmpty() ? null : path);
    final var places = new ArrayList<String>(missingKeys.size());
    for (final var key : missingKeys) places.add(path.isEmpty() ? key : path + "." + key);
    return places;
  }

  @Override
  public String getMessage() {
    return message == null ? super.getMessage() : message.apply(path());
  }
}

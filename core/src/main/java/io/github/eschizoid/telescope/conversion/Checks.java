package io.github.eschizoid.telescope.conversion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * <b>Module-internal seam — NOT public API.</b> The problems one {@link Mapper#check} has found so
 * far, and where its conversion is, held for the thread running it. The conversion {@code check}
 * runs is a second one built from the mapper's words, whose every property, element and word
 * records a value it cannot take here and goes on, so one pass finds every problem and asks each
 * bean once. The conversion {@code map} runs never reads it.
 *
 * <p>A place is a property of the source, by its name, or the position of an element: its index in
 * a list, its key in a map. An element of a set or of an {@code Optional} has none. A problem's
 * field is the places entered when it was found, written as {@link
 * RefusedValueException#getField()} writes them.
 */
public final class Checks {

  private static final ThreadLocal<Checks> OPEN = new ThreadLocal<>();

  private final ArrayDeque<Object> places = new ArrayDeque<>();
  private final List<Problem> problems = new ArrayList<>();
  private final Set<String> fields = new HashSet<>();
  // The failures that came after a value was refused, which the refusal keeps as suppressed.
  private final List<RuntimeException> failures = new ArrayList<>();
  // The failure a place threw on as a bug, so every place around it throws it on too.
  private RuntimeException bug;

  private Checks() {}

  /** Whether a check runs on this thread, so a step's failure on text is a refused value. */
  public static boolean isOpen() {
    return OPEN.get() != null;
  }

  /** The check running on this thread, which every place of a checking conversion records into. */
  public static Checks current() {
    final var open = OPEN.get();
    if (open == null) throw new IllegalStateException("a checking conversion ran outside Mapper.check");
    return open;
  }

  /**
   * What {@code conversion} makes of {@code source}, checked: every problem its places record, or
   * the value where they record none. A failure that is no problem is thrown on, as {@code map}
   * throws it, unless a value was refused before it.
   */
  static <A, B> Checked<B> run(final Function<? super A, ? extends B> conversion, final A source) {
    final var previous = OPEN.get();
    final var checks = new Checks();
    OPEN.set(checks);
    try {
      final B made;
      try {
        made = conversion.apply(source);
      } catch (final RefusedValueException refused) {
        checks.refused(refused, null);
        return checks.refusal();
      } catch (final RuntimeException failure) {
        if (checks.problems.isEmpty() || failure == checks.bug) throw failure;
        checks.suppress(failure);
        return checks.refusal();
      }
      return checks.problems.isEmpty() ? new Checked.Accepted<>(made) : checks.refusal();
    } finally {
      if (previous == null) OPEN.remove();
      else OPEN.set(previous);
    }
  }

  /**
   * {@link #run} for each of {@code sources}, as one check: a problem's field starts with the
   * position of its source, and the list made is given only where no source has a problem.
   */
  static <A, B> Checked<List<B>> runEach(
    final Function<? super A, ? extends B> conversion,
    final List<? extends A> sources
  ) {
    final var previous = OPEN.get();
    final var checks = new Checks();
    OPEN.set(checks);
    try {
      final var made = new ArrayList<B>(sources.size());
      for (var i = 0; i < sources.size(); i++) {
        final var source = sources.get(i);
        final var mark = checks.problems.size();
        checks.enterPosition(i);
        try {
          made.add(source == null ? null : conversion.apply(source));
        } catch (final RefusedValueException refused) {
          checks.refused(refused, null);
          made.add(null);
        } catch (final RuntimeException failure) {
          if (checks.problems.size() == mark || failure == checks.bug) throw failure;
          checks.suppress(failure);
          made.add(null);
        } finally {
          checks.leave();
        }
      }
      return checks.problems.isEmpty() ? new Checked.Accepted<>(made) : checks.refusal();
    } finally {
      if (previous == null) OPEN.remove();
      else OPEN.set(previous);
    }
  }

  /**
   * What a checking conversion converts a value through {@code mapper} with: the conversion its
   * {@code check} runs, which records into the check running on the thread, where it is a chain's,
   * and its {@code map} for any other, whose refusal the place around it records.
   */
  public static <A, B> Function<A, B> converting(final Mapper<A, B> mapper) {
    return mapper.checking();
  }

  /** The refusal of every problem found, keeping the failures that came after one. */
  private <B> Checked<B> refusal() {
    return new Checked.Refused<>(new CheckedProblems(problems, failures));
  }

  /**
   * Keeps {@code failure}, which came after a value was refused, for the refusal to carry as a
   * suppressed exception, as {@link KeptFailures#kept} keeps it.
   */
  public void suppress(final RuntimeException failure) {
    for (final var kept : failures) if (KeptFailures.keeps(kept, failure)) return;
    failures.add(KeptFailures.kept(failure, field(null)));
  }

  /**
   * Logs that {@code failure} was taken for a value refused at {@code field} below the current
   * place, as {@link KeptFailures#taken} logs it.
   */
  public void taken(final RuntimeException failure, final String field) {
    KeptFailures.taken(failure, field(field));
  }

  /** {@code below} after the current place, as a problem names its field. */
  public String fieldAt(final String below) {
    return field(below);
  }

  /** How many problems this check has found so far. */
  public int count() {
    return problems.size();
  }

  /** The conversion enters the property {@code name} of the source. */
  public void enter(final String name) {
    places.addLast(name);
  }

  /**
   * The conversion enters the element at {@code position}: its index in a list, its key in a map.
   */
  public void enterPosition(final Object position) {
    places.addLast(new Position(position));
  }

  /**
   * The conversion enters an element with no position, of a set or an {@code Optional}: named by
   * what holds it, and a value refused in two of them is two problems, not one.
   */
  public void enterUnnamed() {
    places.addLast(UNNAMED);
  }

  /** The conversion leaves the place it last entered. */
  public void leave() {
    places.removeLast();
  }

  /** Records that the value at the current place is refused for {@code reason}. */
  public void refuse(final String reason) {
    refuse(null, reason);
  }

  /**
   * Records that the value at {@code field}, a path below the current place, or the current place
   * where it is null, is refused for {@code reason}. A place already refused is recorded once.
   */
  public void refuse(final String field, final String reason) {
    final var at = field(field);
    if (at != null && !places.contains(UNNAMED) && !fields.add(at)) return;
    problems.add(new Problem(at, reason));
  }

  /**
   * Records every value {@code refused} names, below the current place; one naming no place of its
   * own is named by {@code fallback}, a path below the current place, where that is not null.
   */
  public void refused(final RefusedValueException refused, final String fallback) {
    for (final var problem : refused.problems())
      refuse(problem.field() == null ? fallback : problem.field(), problem.reason());
    // A failure the refusal keeps, as an updater's refusal keeps one met beside it, stays kept.
    for (final var kept : refused.getSuppressed()) if (KeptFailures.isKept(kept)) suppress((RuntimeException) kept);
  }

  /** Whether {@code failure} was thrown on as a bug by a place inside the one asking. */
  public boolean isBug(final RuntimeException failure) {
    return failure == bug;
  }

  /** Marks {@code failure} as a bug, which every place around the one throwing it throws on. */
  public RuntimeException bug(final RuntimeException failure) {
    bug = failure;
    return failure;
  }

  /**
   * The current place with {@code below} after it, as a problem's field; null where both are none.
   */
  private String field(final String below) {
    final var path = new StringBuilder();
    for (final var place : places) append(path, place);
    if (below != null) {
      if (path.isEmpty()) return below;
      return below.startsWith("[") ? path + below : path + "." + below;
    }
    return path.isEmpty() ? null : path.toString();
  }

  private static void append(final StringBuilder path, final Object place) {
    if (place == UNNAMED) return;
    if (place instanceof String name) {
      if (!path.isEmpty()) path.append('.');
      path.append(name);
    } else {
      path.append('[').append(((Position) place).at()).append(']');
    }
  }

  /** The place of an element with no position, which names nothing. */
  private static final Object UNNAMED = new Object();

  /** The position of an element among the places, told from a property's name. */
  private record Position(Object at) {}
}

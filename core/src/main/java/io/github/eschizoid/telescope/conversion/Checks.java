package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
  // What a trace records of each place of what it makes, by the place's path; null for a check.
  private final Recording recording;
  private final ArrayDeque<String> targets = new ArrayDeque<>();

  private Checks() {
    this(null);
  }

  private Checks(final Recording recording) {
    this.recording = recording;
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> What a trace saw at each place of what a mapper
   * makes, by the place's path in it, as {@code lines[0].sku}: the value it gave, the value it was
   * handed, the step that gave null, and what it refused or what failed. It holds the values only
   * for the length of the call that made it, and never logs one.
   */
  public static final class Recording {

    private final Map<String, Seen> seen = new LinkedHashMap<>();
    private RuntimeException escaped;
    private Object result;
    private Object source;
    private List<Problem> problems = List.of();

    private Recording() {}

    /** What was seen at {@code path}, or null where nothing was. */
    public Seen at(final String path) {
      return seen.get(path);
    }

    /** The paths seen, in the order first seen. */
    public Set<String> paths() {
      return seen.keySet();
    }

    /** Every value refused, as {@code check} would name them, in the order they were met. */
    public List<Problem> problems() {
      return problems;
    }

    /** The value traced, for the length of the call that traces it. */
    public Object source() {
      return source;
    }

    /** What the conversion gave: the object made, the mark of a refusal, or null. */
    public Object result() {
      return result;
    }

    /** A failure no place caught, which stopped the conversion, or null. */
    public RuntimeException escaped() {
      return escaped;
    }

    private Seen seen(final String path) {
      return seen.computeIfAbsent(path, __ -> new Seen());
    }
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> What a trace saw at one place: the value given,
   * where one was; the value handed to it, where known; the step of a {@code from} that gave null,
   * or -1, and whether an {@code orElse} filled it then; each reason a value was refused; and the
   * failure that refused it or that was a bug.
   */
  public static final class Seen {

    private Object value;
    private boolean given;
    private Object input;
    private boolean handed;
    private int nullStep = -1;
    private boolean orElse;
    private final List<Problem> problems = new ArrayList<>();
    private RuntimeException failure;
    private boolean bug;
    private String thrower;
    private int failedStep = -1;

    private Seen() {}

    public Object value() {
      return value;
    }

    public boolean given() {
      return given;
    }

    public Object input() {
      return input;
    }

    public boolean handed() {
      return handed;
    }

    public int nullStep() {
      return nullStep;
    }

    public boolean orElse() {
      return orElse;
    }

    /** Each value refused here, as {@code check} names it. */
    public List<Problem> problems() {
      return problems;
    }

    public RuntimeException failure() {
      return failure;
    }

    /** The method that threw the failure, as {@code Order::getNumber}, or null where unknown. */
    public String thrower() {
      return thrower;
    }

    /** The step of a {@code from} that threw, or -1. */
    public int failedStep() {
      return failedStep;
    }

    public boolean bug() {
      return bug;
    }

    /** Whether a value was refused here, or a failure stood in its place. */
    public boolean failed() {
      return failure != null || !problems.isEmpty();
    }
  }

  /**
   * <b>Module-internal seam — NOT public API.</b> What {@code conversion}, the conversion {@code
   * check} runs, sees of {@code source}, place by place: nothing it refuses and no failure of a
   * step or a bean is thrown, each stands at its place, and nothing is logged.
   */
  public static Recording record(final Function<?, ?> conversion, final Object source) {
    final var previous = OPEN.get();
    final var recording = new Recording();
    final var checks = new Checks(recording);
    OPEN.set(checks);
    try {
      @SuppressWarnings("unchecked")
      final var converting = (Function<Object, Object>) conversion;
      recording.source = source;
      recording.result = converting.apply(source);
    } catch (final RuntimeException failure) {
      recording.escaped = failure;
    } finally {
      recording.problems = List.copyOf(checks.problems);
      if (previous == null) OPEN.remove();
      else OPEN.set(previous);
    }
    return recording;
  }

  /** The most characters of a text a trace shows, and the most elements of a container. */
  private static final int TEXT = 60;

  private static final int ELEMENTS = 10;

  /**
   * <b>Module-internal seam — NOT public API.</b> {@code value} as a trace shows it: a text in
   * quotes, a character between apostrophes, a container's elements in brackets, anything else as
   * its {@code toString()}; a text past {@value #TEXT} characters and a container past {@value
   * #ELEMENTS} elements cut, with how much was left out.
   */
  public static String shown(final Object value) {
    return switch (value) {
      case null -> "null";
      case CharSequence text -> quoted(text.toString(), '"');
      case Character character -> quoted(String.valueOf(character), '\'');
      case Collection<?> collection -> "[" + elements(collection, collection.size()) + "]";
      case Map<?, ?> map -> "{" + elements(map.entrySet(), map.size()) + "}";
      case Map.Entry<?, ?> entry -> shown(entry.getKey()) + "=" + shown(entry.getValue());
      case Optional<?> optional -> optional.isEmpty() ? "Optional.empty" : "Optional[" + shown(optional.get()) + "]";
      default -> cut(String.valueOf(value));
    };
  }

  /**
   * The first {@value #ELEMENTS} of {@code elements}, of {@code size} in all, with how many more.
   */
  private static String elements(final Iterable<?> elements, final int size) {
    final var shown = new ArrayList<String>();
    for (final var element : elements) {
      if (shown.size() == ELEMENTS) break;
      shown.add(shown(element));
    }
    final var more = size - shown.size();
    return String.join(", ", shown) + (more > 0 ? ", … " + more + " more" : "");
  }

  /** {@code text} cut after {@value #TEXT} characters, with how many were left out. */
  public static String cut(final String text) {
    return text.length() <= TEXT ? text : text.substring(0, TEXT) + "… " + (text.length() - TEXT) + " more";
  }

  /** {@code text} between {@code quote}s, escaped as Java writes it, cut as {@link #cut} cuts. */
  private static String quoted(final String text, final char quote) {
    final var kept = text.length() <= TEXT ? text : text.substring(0, TEXT);
    final var out = new StringBuilder().append(quote);
    for (var i = 0; i < kept.length(); i++) {
      final var c = kept.charAt(i);
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\t' -> out.append("\\t");
        case '\r' -> out.append("\\r");
        default -> {
          if (c == quote) out.append('\\');
          out.append(c);
        }
      }
    }
    out.append(quote);
    if (kept.length() < text.length()) out.append("… ").append(text.length() - TEXT).append(" more");
    return out.toString();
  }

  /** Whether this is a trace, whose places record what they see and throw nothing. */
  public boolean tracing() {
    return recording != null;
  }

  /** A trace enters the property {@code name} of what is made. */
  public void enterTarget(final String name) {
    if (recording != null) targets.addLast(targets.isEmpty() ? name : "." + name);
  }

  /** A trace enters the element at {@code position}: an index, a key, or a set's count. */
  public void enterTargetPosition(final Object position) {
    if (recording != null) targets.addLast("[" + position + "]");
  }

  /** A trace leaves the place of what is made it last entered. */
  public void leaveTarget() {
    if (recording != null) targets.removeLast();
  }

  /**
   * A trace records that the current place of what is made, handed {@code input} where {@code
   * handed}, gave {@code value}, unless {@code refused}.
   */
  public void gave(final boolean handed, final Object input, final Object value, final boolean refused) {
    if (recording == null) return;
    final var seen = recording.seen(target());
    if (handed && !seen.handed) {
      seen.handed = true;
      seen.input = input;
    }
    if (!refused) {
      seen.given = true;
      seen.value = value;
    }
  }

  /**
   * A trace records that step {@code step} of a {@code from} gave null at the current place, and
   * whether an {@code orElse} then filled it.
   */
  public void gaveNull(final int step, final boolean orElse) {
    if (recording == null) return;
    final var seen = recording.seen(target());
    seen.nullStep = step;
    seen.orElse = orElse;
  }

  /**
   * A trace records that {@code failure}, thrown at the current place when it was handed {@code
   * input} where {@code handed}, stands there: a refused value, or a bug where {@code bug}.
   */
  public void failed(final boolean handed, final Object input, final RuntimeException failure, final boolean bug) {
    if (recording == null) return;
    final var seen = recording.seen(target());
    if (seen.failure == null) seen.failure = failure;
    seen.bug |= bug;
    if (handed && !seen.handed) {
      seen.handed = true;
      seen.input = input;
    }
  }

  /**
   * A trace records that {@code thrower}, a getter or a step, as {@code Order::getNumber}, threw
   * the failure standing at the current place, step {@code step} of a {@code from} where it is not
   * negative.
   */
  public void threw(final String thrower, final int step) {
    if (recording == null) return;
    final var seen = recording.seen(target());
    seen.thrower = thrower;
    seen.failedStep = step;
  }

  /** The current place of what is made, as {@code lines[0].sku}. */
  private String target() {
    return String.join("", targets);
  }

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
      } catch (final ValueRefused refused) {
        checks.refused(refused);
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
        } catch (final ValueRefused refused) {
          checks.refused(refused);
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
    // A trace shows the failure at its place, and logs nothing.
    if (recording != null) {
      failed(false, null, failure, true);
      return;
    }
    for (final var kept : failures) if (KeptFailures.keeps(kept, failure)) return;
    failures.add(KeptFailures.kept(failure, field(null)));
  }

  /**
   * Logs that {@code failure} was taken for a value refused at {@code field} below the current
   * place, as {@link KeptFailures#taken} logs it.
   */
  public void taken(final RuntimeException failure, final String field) {
    if (recording == null) KeptFailures.taken(failure, field(field));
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
    // A trace keeps each problem at its place, as check names it.
    if (recording != null) recording.seen(target()).problems.add(new Problem(at, reason));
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

  /**
   * Records every value {@code refused} names, below the current place: a value of an untyped map,
   * or a key it lacks, that a mapper which records no place of its own, as {@code fromMap}'s,
   * refuses.
   */
  private void refused(final ValueRefused refused) {
    for (final var place : refused.places()) refuse(place, refused.reason());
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
   * Whether a place records {@code failure}, which it would throw on as a bug, in its place and
   * goes on: in a trace, which throws nothing.
   */
  public boolean keepsBug(final RuntimeException failure) {
    if (recording == null) return false;
    failed(false, null, failure, true);
    return true;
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

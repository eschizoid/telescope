package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Which mapper of a {@code from(FIRST, SECOND, ...)} takes each case of a sealed source, decided
 * once for the runtime path and the processor. Every case of the source, through every sealed type
 * below it, is taken by exactly one mapper; a mapper takes the case whose class it maps, or a
 * sealed type below the source and with it every case of that type. A class that is no sealed type
 * is one case, whatever extends it: a {@code non-sealed} case is taken by a mapper of that case,
 * which takes every class below it, never by one of a class below it, which takes only some.
 *
 * @param <T> the world's type handle
 */
public final class KindRules<T> {

  private final PropertySystem<T> props;

  public KindRules(final PropertySystem<T> props) {
    this.props = props;
  }

  /**
   * A mapper the word names: {@code name} as the word names it, as {@code PLACED}; {@code key} what
   * tells two names of one mapper apart, its field or itself; the class it maps from and the one it
   * makes; and {@code declared}, the source as its declaration gives it, type arguments included,
   * as {@code Wrapped<String>}, or null where no declaration is known.
   */
  public record Taker<T>(String name, Object key, T source, T target, T declared) {}

  /**
   * The word of the chain {@code field} filling property {@code property} of {@code target}, which
   * holds {@code type}, from the sealed {@code source} through {@code takers}, as the word is
   * written, as {@code .set(Message::payload).from(PLACED, SHIPPED, FAILED)}.
   */
  public record Word<T>(String field, T source, T target, String property, T type, String written) {}

  /**
   * The refusal of {@code takers} as the mappers of {@code word}, or null where each case of the
   * source is taken by exactly one of them, each a mapper of a case or of a sealed type below the
   * source making a value the property holds. The first of these is refused: a source that is no
   * sealed type, a mapper named twice, one of no case, one of a generic case given type arguments,
   * one making a value the property does not hold, cases no mapper takes, all together, and a case
   * two take.
   */
  public String refusal(final Word<T> word, final List<Taker<T>> takers) {
    final var source = props.rawType(word.source());
    final var sourceName = props.simpleName(source);
    if (!props.isSealedType(source)) return KindWording.notSealed(
      word.field(),
      word.property(),
      sourceName,
      props.isInterfaceType(source),
      setFrom(word)
    );
    final var keys = new LinkedHashSet<Object>();
    for (final var taker : takers) {
      if (!keys.add(taker.key())) return KindWording.namedTwice(
        word.field(),
        taker.name(),
        word.property(),
        without(word, takers, taker)
      );
    }
    final var cases = cases(source);
    final var caseNames = names(cases);
    final var nodes = nodes(source);
    for (final var taker : takers) {
      final var taken = props.rawType(taker.source());
      if (!props.isAssignable(taken, source)) return KindWording.noCase(
        word.field(),
        taker.name(),
        word.property(),
        props.simpleName(taken),
        sourceName,
        caseNames
      );
      if (nodes.stream().noneMatch(node -> props.sameType(node, taken))) {
        final var whole = caseAbove(taken, cases);
        return KindWording.partOfCase(
          word.field(),
          taker.name(),
          word.property(),
          props.simpleName(taken),
          whole == null ? sourceName : props.simpleName(whole),
          sourceName,
          caseNames
        );
      }
      final var typed = typed(taker.declared());
      if (typed != null) return KindWording.typedCase(
        word.field(),
        taker.name(),
        word.property(),
        typed,
        props.simpleName(taken),
        sourceName
      );
      final var made = props.rawType(taker.target());
      if (!fits(made, word.type())) return KindWording.misfit(
        word.field(),
        taker.name(),
        props.simpleName(word.target()),
        word.property(),
        props.simpleName(made),
        props.simpleName(props.rawType(word.type()))
      );
    }
    final var missing = new ArrayList<String>();
    for (final var each : cases) {
      final var taking = takersOf(each, takers);
      if (taking.isEmpty()) missing.add(props.simpleName(each));
    }
    if (!missing.isEmpty()) {
      final var names = new ArrayList<String>(takers.size());
      for (final var taker : takers) names.add(taker.name());
      return KindWording.missing(
        word.field(),
        props.simpleName(word.target()),
        word.property(),
        word.written(),
        sourceName,
        caseNames,
        missing,
        names,
        props.simpleName(props.rawType(word.type()))
      );
    }
    for (final var each : cases) {
      final var taking = takersOf(each, takers);
      if (taking.size() < 2) continue;
      final var shown = new ArrayList<String>(taking.size());
      final var lines = new ArrayList<String>(taking.size());
      for (final var taker : taking) {
        final var taken = props.simpleName(props.rawType(taker.source()));
        shown.add(taken);
        lines.add(without(word, takers, taker));
      }
      final var names = new ArrayList<String>(taking.size());
      for (final var taker : taking) names.add(taker.name());
      return KindWording.twoTake(word.field(), word.property(), props.simpleName(each), names, shown, lines);
    }
    return null;
  }

  /**
   * The index among {@code takers}, which {@link #refusal} accepts, of the one that takes {@code
   * type}, the class of a value of the source, or -1 where none does, as for a case the source
   * gained after the mapper was checked.
   */
  public int takerOf(final T type, final List<Taker<T>> takers) {
    for (var i = 0; i < takers.size(); i++) {
      if (props.isAssignable(props.rawType(type), props.rawType(takers.get(i).source()))) return i;
    }
    return -1;
  }

  /**
   * The cases of the sealed {@code source}, through every sealed type below it, in the order they
   * are permitted: a class that is no sealed type, and a sealed class that is not abstract, which a
   * value may be itself.
   */
  public List<T> cases(final T source) {
    final var cases = new ArrayList<T>();
    collect(props.rawType(source), cases, new ArrayList<>());
    return List.copyOf(cases);
  }

  /**
   * The sealed {@code source} and every type below it a mapper may take: the cases and the sealed
   * types between.
   */
  private List<T> nodes(final T source) {
    final var nodes = new ArrayList<T>();
    collect(props.rawType(source), new ArrayList<>(), nodes);
    return nodes;
  }

  private void collect(final T type, final List<T> cases, final List<T> nodes) {
    if (nodes.stream().anyMatch(each -> props.sameType(each, type))) return;
    nodes.add(type);
    if (!props.isSealedType(type)) {
      if (cases.stream().noneMatch(each -> props.sameType(each, type))) cases.add(type);
      return;
    }
    if (!props.isAbstractType(type) && cases.stream().noneMatch(each -> props.sameType(each, type))) cases.add(type);
    for (final var each : props.permittedSubclasses(type)) collect(props.rawType(each), cases, nodes);
  }

  /** The case among {@code cases} {@code type} is a class below, or null. */
  private T caseAbove(final T type, final List<T> cases) {
    for (final var each : cases) if (props.isAssignable(type, each)) return each;
    return null;
  }

  /** The takers that take the case {@code type}: those whose class it is or is below. */
  private List<Taker<T>> takersOf(final T type, final List<Taker<T>> takers) {
    final var taking = new ArrayList<Taker<T>>();
    for (final var taker : takers) {
      if (props.isAssignable(type, props.rawType(taker.source()))) taking.add(taker);
    }
    return taking;
  }

  /**
   * {@code declared} as a refusal shows it, as {@code Wrapped<String>}, where it gives a type
   * argument other than {@code ?}: a mapper of it takes only some values of its class. Null where
   * it gives none, or each is {@code ?}.
   */
  private String typed(final T declared) {
    if (declared == null) return null;
    final var arguments = props.typeArguments(declared);
    var open = true;
    final var shown = new ArrayList<String>(arguments.size());
    for (final var argument : arguments) {
      final var wildcard = props.isWildcard(argument);
      final var upper = wildcard ? props.upperBound(argument) : null;
      final var unbounded =
        wildcard &&
        props.lowerBound(argument) == null &&
        (upper == null || props.typeName(props.rawType(upper)).equals("java.lang.Object"));
      open &= unbounded;
      final var lower = wildcard ? props.lowerBound(argument) : null;
      shown.add(
        unbounded
          ? "?"
          : upper != null
            ? "? extends " + props.simpleName(props.rawType(upper))
            : lower != null
              ? "? super " + props.simpleName(props.rawType(lower))
              : props.isTypeVariable(argument)
                ? props.typeName(argument)
                : props.simpleName(props.rawType(argument))
      );
    }
    if (open) return null;
    return props.simpleName(props.rawType(declared)) + "<" + String.join(", ", shown) + ">";
  }

  /** Whether a value of class {@code made} is one the property's type {@code type} holds. */
  private boolean fits(final T made, final T type) {
    if (props.isTypeVariable(type) || props.isWildcard(type)) return true;
    return props.isAssignable(props.boxed(made), props.boxed(props.rawType(type)));
  }

  private List<String> names(final List<T> types) {
    final var names = new ArrayList<String>(types.size());
    for (final var each : types) names.add(props.simpleName(each));
    return names;
  }

  /** The head of the word: {@code .set(Message::payload).from(}. */
  private static String setFrom(final Word<?> word) {
    final var at = word.written().indexOf(".from(");
    return at < 0 ? word.written() : word.written().substring(0, at);
  }

  /**
   * The word written without {@code taker}, as {@code .set(Message::payload).from(SHIPPED,
   * FAILED)}.
   */
  private static <T> String without(final Word<T> word, final List<Taker<T>> takers, final Taker<T> taker) {
    final var kept = new ArrayList<String>(takers.size());
    for (final var each : takers) if (each != taker) kept.add(each.name());
    return setFrom(word) + ".from(" + String.join(", ", kept) + ")";
  }
}

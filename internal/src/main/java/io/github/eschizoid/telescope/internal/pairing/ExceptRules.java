package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a mapper's {@code except(...)} may name: a property of a class its source reaches, at any
 * depth, that the mapper does not read, named once. "Sent, and not read here on purpose": a mapper
 * that insists every source property is read, and an {@code apply} chain that changes an object
 * from what was sent, both take the word, and both refuse the same three mistakes in the same
 * words, which this class decides for the runtime path and the processor alike.
 *
 * @param <T> the world's type handle
 */
public final class ExceptRules<T> {

  private final PropertySystem<T> props;
  private final PairingRules<T> rules;

  public ExceptRules(final PropertySystem<T> props) {
    this.props = props;
    this.rules = new PairingRules<>(props);
  }

  /**
   * A property an {@code except} names: the class {@code owner} its accessor is a method of, the
   * property's name, and the accessor as written, as {@code Signup::captchaToken}.
   */
  public record Named<T>(T owner, String property, String written) {}

  /**
   * A property the mapper reads, of the class {@code owner}, and the word that reads it as written,
   * as {@code set(Account::email).from(Signup::email)}.
   */
  public record Read<T>(T owner, String property, String word) {}

  /**
   * The refusal of the {@code except} of the mapper {@code field}, whose source is {@code source},
   * naming {@code named}, where the mapper reads {@code read}; or null where it names what it may:
   * a property that exists, of a class the source reaches, read by no word, and named once.
   */
  public String refusal(final String field, final T source, final List<Named<T>> named, final List<Read<T>> read) {
    final var reached = reached(source);
    final var seen = new HashSet<String>();
    for (final var each : named) {
      final var owner = props.rawType(each.owner());
      if (!hasProperty(owner, each.property())) {
        return ChainWording.exceptNoProperty(field, each.written(), props.simpleName(owner));
      }
      if (!reached.contains(props.typeName(owner))) {
        return ChainWording.exceptUnreached(field, each.written(), props.simpleName(owner), props.simpleName(source));
      }
      if (!seen.add(props.typeName(owner) + "#" + each.property())) {
        return ChainWording.exceptTwice(field, each.written());
      }
      for (final var reading : read) {
        if (
          props.typeName(props.rawType(reading.owner())).equals(props.typeName(owner)) &&
          reading.property().equals(each.property())
        ) {
          return ChainWording.exceptRead(field, each.written(), reading.word());
        }
      }
    }
    return null;
  }

  /** Whether {@code owner} has a property named {@code property}. */
  private boolean hasProperty(final T owner, final String property) {
    for (final var each : props.properties(owner)) if (each.name().equals(property)) return true;
    return false;
  }

  /**
   * The classes {@code source} reaches through its properties, at any depth, itself included, the
   * elements of a collection, an array, a map's values and an {@code Optional} included, by name.
   */
  public Set<String> reached(final T source) {
    final var reached = new HashSet<String>();
    final var queue = new ArrayDeque<T>();
    queue.add(props.rawType(source));
    while (!queue.isEmpty()) {
      final var at = props.rawType(queue.poll());
      if (!reached.add(props.typeName(at))) continue;
      if (!props.isRecordType(at) && props.properties(at).isEmpty()) continue;
      if (props.packageName(at).startsWith("java")) continue;
      for (final var property : props.properties(at)) {
        final var member = property.member();
        final var view = rules.containerViewOf(member);
        final var held = view != null && view.elementType() != null ? view.elementType() : member;
        if (props.isArrayType(held)) queue.add(props.componentType(held));
        else if (!props.isPrimitive(held) && !props.isTypeVariable(held)) queue.add(held);
      }
    }
    return reached;
  }

  /**
   * The properties of {@code source} and of every class it reaches, by class, in the order met:
   * what a mapper that reads everything must read or name in its {@code except}.
   */
  public Map<String, List<String>> everyProperty(final T source) {
    final var every = new LinkedHashMap<String, List<String>>();
    final var queue = new ArrayDeque<T>();
    queue.add(props.rawType(source));
    final var seen = new HashSet<String>();
    while (!queue.isEmpty()) {
      final var at = props.rawType(queue.poll());
      if (!seen.add(props.typeName(at))) continue;
      if (props.packageName(at).startsWith("java")) continue;
      final var names = new ArrayList<String>();
      for (final var property : props.properties(at)) {
        names.add(property.name());
        final var member = property.member();
        final var view = rules.containerViewOf(member);
        final var held = view != null && view.elementType() != null ? view.elementType() : member;
        if (props.isArrayType(held)) queue.add(props.componentType(held));
        else if (!props.isPrimitive(held) && !props.isTypeVariable(held)) queue.add(held);
      }
      if (!names.isEmpty()) every.put(props.typeName(at), names);
    }
    return every;
  }
}

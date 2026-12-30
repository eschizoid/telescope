package io.github.eschizoid.telescope.internal.pairing;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * What a mapper's {@code ignoring(...)} may name: a property of a class its source reaches, at any
 * depth, that the mapper does not read, named once. "Sent, and not read here on purpose": a mapper
 * that insists every source property is read, and an {@code apply} chain that changes an object
 * from what was sent, both take the word, and both refuse the same three mistakes in the same
 * words, which this class decides for the runtime path and the processor alike.
 *
 * @param <T> the world's type handle
 */
public final class IgnoringRules<T> {

  private final PropertySystem<T> props;
  private final PairingRules<T> rules;

  public IgnoringRules(final PropertySystem<T> props) {
    this.props = props;
    this.rules = new PairingRules<>(props);
  }

  /**
   * A property an {@code ignoring} names: the class {@code owner} its accessor is a method of, the
   * property's name, and the accessor as written, as {@code Signup::captchaToken}.
   */
  public record Named<T>(T owner, String property, String written) {}

  /**
   * A property the mapper reads, of the class {@code owner}, and what reads it: the word as
   * written, as {@code set(Account::email).from(Signup::email)}, or, where {@code byName}, the
   * property of its name it is written into, as {@code Account.email}.
   */
  public record Read<T>(T owner, String property, String word, boolean byName) {
    /** A property a word reads. */
    public Read(final T owner, final String property, final String word) {
      this(owner, property, word, false);
    }
  }

  /**
   * The refusal of the {@code ignoring} of the mapper {@code field}, whose source is {@code
   * source}, naming {@code named}, where the mapper reads {@code read}; or null where it names what
   * it may: a property that exists, of a class the source reaches, read by no word, and named once.
   */
  public String refusal(final String field, final T source, final List<Named<T>> named, final List<Read<T>> read) {
    // The classes below the source are walked only for a property named on another class: a
    // property of the source itself is known to be reached without opening what it holds.
    List<T> reached = null;
    final var seen = new HashSet<String>();
    for (final var each : named) {
      final var owner = props.rawType(each.owner());
      if (!hasProperty(owner, each.property())) {
        return ChainWording.exceptNoProperty(field, each.written(), props.simpleName(owner));
      }
      // A property named on a class the source reaches, or on a class such a class extends.
      if (!props.isAssignable(props.rawType(source), owner)) {
        if (reached == null) reached = reachedClasses(source);
        if (reached.stream().noneMatch(at -> props.isAssignable(at, owner))) {
          return ChainWording.exceptUnreached(field, each.written(), props.simpleName(owner), props.simpleName(source));
        }
      }
      if (!seen.add(props.typeName(owner) + "#" + each.property())) {
        return ChainWording.exceptTwice(field, each.written());
      }
      for (final var reading : read) {
        if (props.isAssignable(props.rawType(reading.owner()), owner) && reading.property().equals(each.property())) {
          return reading.byName()
            ? ChainWording.exceptReadByName(field, each.written(), reading.word())
            : ChainWording.exceptRead(field, each.written(), reading.word());
        }
      }
    }
    return null;
  }

  /**
   * Whether {@code named}, what an {@code ignoring} names, holds {@code property} of {@code owner}:
   * named on {@code owner} or on a class it extends.
   */
  public boolean names(final List<Named<T>> named, final T owner, final String property) {
    final var raw = props.rawType(owner);
    for (final var each : named) {
      if (each.property().equals(property) && props.isAssignable(raw, props.rawType(each.owner()))) return true;
    }
    return false;
  }

  /**
   * Whether property {@code name} of {@code target} cannot be written, so an {@code ignoring} of
   * its source namesake may leave it alone: no setter, constructor parameter or builder method
   * writes it, which {@code noWriteMember} answers, and it holds no collection or map, which a
   * mapper writes through an adder or into the one its getter hands out.
   */
  public boolean cannotBeWritten(final T target, final String name, final BiPredicate<T, String> noWriteMember) {
    if (!noWriteMember.test(target, name)) return false;
    for (final var property : props.properties(props.rawType(target))) {
      if (!property.name().equals(name)) continue;
      final var held = props.rawType(property.member());
      return (
        !props.isSubtypeOf(held, PropertySystem.WellKnown.COLLECTION) &&
        !props.isSubtypeOf(held, PropertySystem.WellKnown.MAP)
      );
    }
    return true;
  }

  /** Whether {@code owner} has a property named {@code property}. */
  private boolean hasProperty(final T owner, final String property) {
    for (final var each : propertiesOf(owner)) if (each.name().equals(property)) return true;
    return false;
  }

  /** The properties of {@code type}: a record's or bean's, or an interface's readers. */
  private List<Property<T>> propertiesOf(final T type) {
    final var listed = props.properties(type);
    return listed.isEmpty() && props.isInterfaceType(type) ? props.interfaceReaders(type) : listed;
  }

  /**
   * The classes {@code source} reaches through its properties, at any depth, itself included, by
   * name, as {@link #reachedClasses} finds them.
   */
  public Set<String> reached(final T source) {
    final var reached = new LinkedHashSet<String>();
    for (final var at : reachedClasses(source)) reached.add(props.typeName(at));
    return reached;
  }

  /**
   * The classes {@code source} reaches through its properties, at any depth, itself included,
   * through the elements of a collection, an array, a map's values and an {@code Optional}, nested
   * or not, the readers of an interface, and every case of a sealed interface.
   */
  public List<T> reachedClasses(final T source) {
    final var reached = new ArrayList<T>();
    final var names = new HashSet<String>();
    final var queue = new ArrayDeque<T>();
    queue.add(props.rawType(source));
    while (!queue.isEmpty()) {
      final var at = props.rawType(queue.poll());
      if (!names.add(props.typeName(at))) continue;
      reached.add(at);
      if (jdk(at)) continue;
      if (props.isSealedInterfaceType(at)) queue.addAll(props.permittedSubclasses(at));
      for (final var property : propertiesOf(at)) {
        final var held = held(property.member());
        if (held != null) queue.add(held);
      }
    }
    return reached;
  }

  /**
   * The class a property of type {@code member} holds, through containers at any depth; or null.
   */
  private T held(final T member) {
    if (member == null) return null;
    var held = member;
    for (
      var view = rules.containerViewOf(held);
      view != null && view.elementType() != null;
      view = rules.containerViewOf(held)
    ) {
      held = view.elementType();
    }
    // A wildcard with no bound, as in List<?>, holds nothing a mapStrict asks about.
    if (props.isWildcard(held)) held = props.upperBound(held);
    if (held == null) return null;
    if (props.isArrayType(held)) return held(props.componentType(held));
    return props.isPrimitive(held) || props.isTypeVariable(held) ? null : held;
  }

  /** Whether {@code type} is a class of the JDK. */
  private boolean jdk(final T type) {
    final var name = props.packageName(type);
    return name.equals("java") || name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.");
  }
}

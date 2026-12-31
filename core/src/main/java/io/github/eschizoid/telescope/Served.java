package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.MappedAt;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The function a {@code fromService} word holds, made from a {@link ServiceCall} or a {@link
 * ServiceSupplier}: the service function, the service it is bound to or none, and the word's own
 * accessors, which name the word in a refusal. Each kind implements the functional interface a
 * plain word holds, so the engine writes a service word through the same path as a plain one; a
 * mapper binds its service words by building itself again from steps holding bound copies.
 *
 * <p>An unbound copy is never called: every operation of a mapper holding one refuses before it
 * reads anything. Calling one anyway throws the refusal that names the word.
 *
 * <p>Internal: users build these with {@code fromService(...)} and never name this type.
 */
abstract sealed class Served implements Serializable {

  @Serial
  private static final long serialVersionUID = 1L;

  private final Serializable function;
  private final transient Object service;
  private final String row;
  private final Serializable[] accessors;

  Served(final Serializable function, final Object service, final String row, final Serializable... accessors) {
    this.function = Objects.requireNonNull(function, "function");
    this.service = service;
    this.row = row;
    this.accessors = accessors.clone();
  }

  /** The function, which takes the service first. */
  public final Serializable function() {
    return function;
  }

  /** The class of service the function takes. */
  public final Class<?> serviceClass() {
    return LambdaIntrospection.serviceOf(function).service();
  }

  /** The service this copy is bound to, or null. */
  public final Object service() {
    return service;
  }

  /** A copy of this function bound to {@code service}. */
  public abstract Served bind(Object service);

  /**
   * The word as it is written, with each accessor and the function named, as {@code
   * set(OrderLine::getUnitPrice).fromService(Catalog::price)}.
   */
  public final String describe() {
    if (row.equals("fromService")) {
      return "set(" + named(accessors[accessors.length - 1]) + ").fromService(" + functionName() + ")";
    }
    final var out = new StringBuilder(row).append('(');
    for (final var accessor : accessors) out.append(named(accessor)).append(", ");
    out.append("service(").append(functionName()).append(')');
    return out.append(')').toString();
  }

  /**
   * What {@code explain()} says the word does: the target property and the call, as {@code
   * OrderLine.unitPrice: computed by Catalog.price(LineDto)}.
   */
  public final String explain() {
    final String takes;
    try {
      final var read = LambdaIntrospection.serviceOf(function).takes();
      takes = read == null ? "" : PairingMessages.className(read);
    } catch (final RuntimeException unreadable) {
      return describe();
    }
    final var name = functionName();
    final var call = name.contains("::") ? name.replace("::", ".") + "(" + takes + ")" : name;
    return property(accessors[accessors.length - 1]) + ": computed by " + call;
  }

  /** A target accessor as {@code OrderLine.unitPrice}. */
  private static String property(final Serializable accessor) {
    try {
      final var owner = LambdaIntrospection.receiverClassOf(accessor);
      final var method = LambdaIntrospection.methodNameOf(accessor);
      return PairingMessages.className(owner) + "." + (owner.isRecord() ? method : PropertyNames.property(method));
    } catch (final RuntimeException unreadable) {
      return "a property";
    }
  }

  /** The function as {@code Owner::method}, or {@code a lambda}. */
  public final String functionName() {
    final String name;
    try {
      name = LambdaIntrospection.serviceOf(function).name();
    } catch (final RuntimeException unreadable) {
      return "a function of " + function.getClass().getName();
    }
    return name == null ? "a lambda" : name;
  }

  private static String named(final Serializable accessor) {
    try {
      final var owner = LambdaIntrospection.receiverClassOf(accessor);
      return PairingMessages.className(owner) + "::" + LambdaIntrospection.methodNameOf(accessor);
    } catch (final RuntimeException unreadable) {
      return "an accessor";
    }
  }

  /** The bound service, or the refusal naming the word where there is none. */
  final Object bound() {
    if (service == null) throw new IllegalStateException(PairingMessages.serviceRowUnbound(describe()));
    return service;
  }

  /** The function of a {@code fromService} word whose method takes the value it hands on. */
  public static final class Value extends Served implements MapChain.FromSource<Object, Object> {

    @Serial
    private static final long serialVersionUID = 1L;

    // What a chain's orElse gives where the service gives null, or null where it says none.
    private final transient Supplier<?> orElse;

    // Where a failure of the call happened, as a chain names its word, or null.
    private final transient String place;

    Value(final Serializable function, final Object service, final String row, final Serializable... accessors) {
      this(function, service, null, null, row, accessors);
    }

    private Value(
      final Serializable function,
      final Object service,
      final Supplier<?> orElse,
      final String place,
      final String row,
      final Serializable... accessors
    ) {
      super(function, service, row, accessors);
      this.orElse = orElse;
      this.place = place;
    }

    @Override
    public Value bind(final Object service) {
      return new Value(function(), Objects.requireNonNull(service, "service"), orElse, place, rowName(), accessors());
    }

    /** A copy of this function giving what {@code fallback} gives where the service gives null. */
    public Value orElse(final Supplier<?> fallback) {
      return new Value(
        function(),
        service(),
        Objects.requireNonNull(fallback, "fallback"),
        place,
        rowName(),
        accessors()
      );
    }

    /**
     * A copy of this function named as a chain's {@code set(...).fromService(...)}, which it stands
     * for.
     */
    public Value fromService() {
      return new Value(function(), service(), orElse, place, "fromService", accessors());
    }

    /** A copy of this function whose failure says it happened at {@code place}. */
    public Value at(final String place) {
      return new Value(function(), service(), orElse, place, rowName(), accessors());
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object apply(final Object value) {
      try {
        final var given = ((BiFunction<Object, Object, Object>) function()).apply(bound(), value);
        return given != null || orElse == null ? given : orElse.get();
      } catch (final RuntimeException failure) {
        throw place == null ? failure : MappedAt.at(failure, place);
      }
    }
  }

  /** The supplier of a {@code fromService} word whose method takes the service alone. */
  public static final class Supply extends Served implements Supplier<Object> {

    @Serial
    private static final long serialVersionUID = 1L;

    // What a chain's orElse gives where the service gives null, or null where it says none.
    private final transient Supplier<?> orElse;

    // Where a failure of the call happened, as a chain names its word, or null.
    private final transient String place;

    Supply(final Serializable function, final Object service, final String row, final Serializable... accessors) {
      this(function, service, null, null, row, accessors);
    }

    private Supply(
      final Serializable function,
      final Object service,
      final Supplier<?> orElse,
      final String place,
      final String row,
      final Serializable... accessors
    ) {
      super(function, service, row, accessors);
      this.orElse = orElse;
      this.place = place;
    }

    @Override
    public Supply bind(final Object service) {
      return new Supply(function(), Objects.requireNonNull(service, "service"), orElse, place, rowName(), accessors());
    }

    /** A copy of this supplier giving what {@code fallback} gives where the service gives null. */
    public Supply orElse(final Supplier<?> fallback) {
      return new Supply(
        function(),
        service(),
        Objects.requireNonNull(fallback, "fallback"),
        place,
        rowName(),
        accessors()
      );
    }

    /**
     * A copy of this supplier named as a chain's {@code set(...).fromService(...)}, which it stands
     * for.
     */
    public Supply fromService() {
      return new Supply(function(), service(), orElse, place, "fromService", accessors());
    }

    /** A copy of this supplier whose failure says it happened at {@code place}. */
    public Supply at(final String place) {
      return new Supply(function(), service(), orElse, place, rowName(), accessors());
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object get() {
      try {
        final var given = ((Function<Object, Object>) function()).apply(bound());
        return given != null || orElse == null ? given : orElse.get();
      } catch (final RuntimeException failure) {
        throw place == null ? failure : MappedAt.at(failure, place);
      }
    }
  }

  final String rowName() {
    return row;
  }

  final Serializable[] accessors() {
    return accessors.clone();
  }
}

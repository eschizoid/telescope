package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * <b>Module-internal seam — NOT public API.</b> The services a mapper's rows call, its own and
 * those of the mappers it converts through, whether it is bound to them, and how a copy bound to
 * other ones is built. A mapper whose rows call no service holds none.
 *
 * <p>An unbound mapper refuses every operation before it reads anything, naming the first row that
 * calls a service; {@code with(...)} returns a copy bound to the services given, refusing a null, a
 * value no service accepts, two values for one service, a service not given, and a service a
 * reference to another entity is made through that does not manage that entity.
 */
public final class ServiceNeeds {

  /**
   * One service a mapper needs: its class, the row that calls it, as it is written, the mapper that
   * row belongs to where it is not the mapper itself, by its field's name or its type, and what
   * {@code explain()} says the row does, as {@code OrderLine.unitPrice: computed by
   * Catalog.price(LineDto)}, and, for a reference to another entity the service makes, the class of
   * that entity, which the service bound for it has to manage.
   */
  public record Need(Class<?> service, String row, String in, String explain, Class<?> referenced) {
    public Need {
      Objects.requireNonNull(service, "service");
      Objects.requireNonNull(row, "row");
    }

    /** A need of a row that calls {@code service}, which makes no reference. */
    public Need(final Class<?> service, final String row, final String in, final String explain) {
      this(service, row, in, explain, null);
    }

    /**
     * The node {@code explain()} reports for this row, saying whether a service is bound, and
     * naming the mapper the row belongs to where it is not the mapper explained.
     */
    public OpticNode node(final boolean bound) {
      return new OpticNode.ServiceCall(
        (explain == null ? row : explain) + (in == null ? "" : " in " + in),
        service,
        bound
      );
    }
  }

  /**
   * What a binder builds a bound copy from: the needs the copy holds, bound, and the value of each
   * class of service.
   */
  public record Binding(ServiceNeeds needs, Map<Class<?>, Object> services) {}

  private final Supplier<List<Need>> needs;
  private volatile List<Need> known;
  private final Function<Object, String> name;
  private final String type;
  private final Object[] bound;
  private final Function<Binding, Object> binder;

  private ServiceNeeds(
    final Supplier<List<Need>> needs,
    final Function<Object, String> name,
    final String type,
    final Object[] bound,
    final Function<Binding, Object> binder
  ) {
    this.needs = needs;
    this.name = name;
    this.type = type;
    this.bound = bound;
    this.binder = binder;
  }

  /**
   * The services of an unbound mapper. {@code needs} lists them, read the first time they are asked
   * for, since a mapper converting through another one declared after it reads that one only once
   * its class has initialised. {@code name} names the mapper given it, {@code type} is its declared
   * type, and {@code binder} builds the copy bound to the values in the order {@link #classes()}
   * lists them, handed them also by class.
   */
  public static ServiceNeeds unbound(
    final Supplier<List<Need>> needs,
    final Function<Object, String> name,
    final String type,
    final Function<Binding, Object> binder
  ) {
    return new ServiceNeeds(needs, name, type, null, binder);
  }

  /**
   * These services, bound to {@code values}, which are in the order {@link #classes()} lists, for a
   * copy of the mapper {@code who} names, which keeps that name.
   */
  public ServiceNeeds bound(final Object[] values, final String who) {
    Objects.requireNonNull(who, "who");
    return new ServiceNeeds(this::needs, held -> who, type, values.clone(), binder);
  }

  /**
   * These services, for a mapper {@code again} builds from {@code original}, which holds them:
   * bound or not as they are, named as {@code original} is, and binding it as {@code again} over
   * the copy of {@code original} bound as they bind.
   */
  public ServiceNeeds rebuilt(final Object original, final Function<Object, Object> again) {
    Objects.requireNonNull(again, "again");
    return new ServiceNeeds(
      this::needs,
      held -> name.apply(original),
      type,
      bound,
      binding -> again.apply(binder.apply(binding))
    );
  }

  /** Whether these services are bound. */
  public boolean isBound() {
    return bound != null;
  }

  /** Every need, in the order the rows and the mappers they convert through list them. */
  public List<Need> needs() {
    var list = known;
    if (list == null) {
      list = List.copyOf(needs.get());
      known = list;
    }
    return list;
  }

  /**
   * {@code trail} followed by the node of each need of a mapper this one converts through, whose
   * rows the trail does not list, saying whether these services are bound.
   */
  public static List<OpticNode> withNested(final List<OpticNode> trail, final ServiceNeeds needs) {
    if (needs == null) return trail;
    final var all = new ArrayList<>(trail);
    for (final var need : needs.needs()) if (need.in() != null) all.add(need.node(needs.isBound()));
    return all.size() == trail.size() ? trail : all;
  }

  /** The classes of service, each once, in the order {@link #needs()} first names them. */
  public List<Class<?>> classes() {
    final var classes = new ArrayList<Class<?>>();
    for (final var need : needs()) if (!classes.contains(need.service())) classes.add(need.service());
    return List.copyOf(classes);
  }

  /** Whether this is bound, or needs nothing. */
  public boolean satisfied() {
    return bound != null || needs().isEmpty();
  }

  /** The bound values, in the order {@link #classes()} lists them; null when unbound. */
  public Object[] values() {
    return bound == null ? null : bound.clone();
  }

  /** The value bound for {@code service}, or null. */
  public Object valueOf(final Class<?> service) {
    if (bound == null) return null;
    final var classes = classes();
    final var at = classes.indexOf(service);
    return at < 0 ? null : bound[at];
  }

  /** The type the mapper is declared as, as {@code EditMapper<OrderChanges, Order>}. */
  public String type() {
    return type;
  }

  /**
   * Refuses a call on {@code mapper} while it is not bound and needs a service, naming the first
   * row that calls one.
   *
   * @throws IllegalStateException when the mapper is not bound
   */
  public void requireBound(final Object mapper) {
    if (bound != null) return;
    final var all = needs();
    if (all.isEmpty()) return;
    final var first = all.getFirst();
    throw new IllegalStateException(
      PairingMessages.serviceUnbound(
        name.apply(mapper),
        type,
        PairingMessages.className(first.service()),
        first.row(),
        first.in()
      )
    );
  }

  /** The name a message gives {@code mapper}: its field, or its type. */
  public String nameOf(final Object mapper) {
    return name.apply(mapper);
  }

  /**
   * A copy of {@code mapper} bound to {@code values}, each matched to the service it is an instance
   * of.
   *
   * @throws IllegalArgumentException for a null, a value no service accepts, two values for one
   *     service, a service not given, or a service a reference is made through that does not manage
   *     the entity it refers to
   */
  public Object bind(final Object mapper, final Object... values) {
    Objects.requireNonNull(values, "values");
    final var classes = classes();
    final var who = name.apply(mapper);
    if (classes.isEmpty()) {
      refuseAny(who, values);
      return mapper;
    }
    final var names = classes.stream().map(PairingMessages::className).toList();
    final var ordered = new Object[classes.size()];
    for (var i = 0; i < values.length; i++) {
      final var value = values[i];
      if (value == null) throw new IllegalArgumentException(PairingMessages.serviceWithNull(who, i + 1, names));
      var taken = false;
      for (var c = 0; c < classes.size(); c++) {
        if (!classes.get(c).isInstance(value)) continue;
        taken = true;
        if (ordered[c] != null && ordered[c] != value) throw new IllegalArgumentException(
          PairingMessages.serviceWithRepeated(
            who,
            names.get(c),
            PairingMessages.className(ordered[c].getClass()),
            PairingMessages.className(value.getClass())
          )
        );
        ordered[c] = value;
      }
      if (!taken) throw new IllegalArgumentException(
        PairingMessages.serviceWithUnneeded(who, PairingMessages.className(value.getClass()), names)
      );
    }
    for (var c = 0; c < classes.size(); c++) {
      if (ordered[c] != null) continue;
      final var service = classes.get(c);
      final var need = needs()
        .stream()
        .filter(n -> n.service() == service)
        .findFirst()
        .orElseThrow();
      throw new IllegalArgumentException(PairingMessages.serviceWithMissing(who, names.get(c), need.row(), need.in()));
    }
    for (final var need : needs()) {
      if (need.referenced() == null) continue;
      final var c = classes.indexOf(need.service());
      if (!ContainerCopy.manages(ordered[c], need.referenced())) throw new IllegalArgumentException(
        PairingMessages.referenceUnmanaged(who, need.referenced().getSimpleName(), names.get(c))
      );
    }
    return binder.apply(new Binding(bound(ordered, who), byClass(classes, ordered)));
  }

  /**
   * A copy of {@code mapper}, which holds {@code needs}, bound to the values {@code services} holds
   * for each of its classes; {@code mapper} itself where it needs none or is bound already.
   */
  public static Object bindFrom(final Object mapper, final ServiceNeeds needs, final Map<Class<?>, Object> services) {
    if (needs == null || needs.isBound() || needs.needs().isEmpty()) return mapper;
    final var classes = needs.classes();
    final var ordered = new Object[classes.size()];
    for (var c = 0; c < classes.size(); c++) {
      ordered[c] = services.get(classes.get(c));
      if (ordered[c] == null) throw new IllegalStateException(
        "No " + PairingMessages.className(classes.get(c)) + " was handed on to " + needs.nameOf(mapper)
      );
    }
    return needs.binder.apply(new Binding(needs.bound(ordered, needs.nameOf(mapper)), byClass(classes, ordered)));
  }

  /**
   * Refuses {@code values} handed to {@code with(...)} on {@code who}, a mapper whose rows call no
   * service: a null and any other value alike.
   *
   * @throws IllegalArgumentException for the first value
   */
  public static void refuseAny(final String who, final Object... values) {
    Objects.requireNonNull(values, "values");
    if (values.length == 0) return;
    if (values[0] == null) throw new IllegalArgumentException(PairingMessages.serviceWithNull(who, 1, List.of()));
    throw new IllegalArgumentException(
      PairingMessages.serviceWithUnneeded(who, PairingMessages.className(values[0].getClass()), List.of())
    );
  }

  private static Map<Class<?>, Object> byClass(final List<Class<?>> classes, final Object[] values) {
    final var map = new LinkedHashMap<Class<?>, Object>();
    for (var c = 0; c < classes.size(); c++) map.put(classes.get(c), values[c]);
    return map;
  }

  /**
   * The needs of the mappers {@code nested} lists, each by the name its own needs give it, after
   * {@code own}; a mapper listed twice counts once, and a bound one needs nothing more.
   */
  public static List<Need> joined(final List<Need> own, final List<?> nested) {
    final var all = new ArrayList<>(own);
    final var seen = new IdentityHashMap<Object, Boolean>();
    for (final var mapper : nested) {
      if (seen.put(mapper, Boolean.TRUE) != null) continue;
      final var their = of(mapper);
      if (their == null || their.isBound()) continue;
      final var in = their.nameOf(mapper);
      for (final var need : their.needs()) {
        all.add(
          new Need(need.service(), need.row(), need.in() == null ? in : need.in(), need.explain(), need.referenced())
        );
      }
    }
    return all;
  }

  /**
   * {@code mapper}, a {@code Mapper}, {@code ForwardMapper} or {@code EditMapper}, bound to {@code
   * values} through its {@code with}, which a container integration calls with its beans.
   *
   * @throws IllegalArgumentException as {@code with} refuses, or for a value that is not a mapper
   */
  public static Object withServices(final Object mapper, final Object... values) {
    return switch (mapper) {
      case Mapper<?, ?> m -> m.with(values);
      case ForwardMapper<?, ?> m -> m.with(values);
      case EditMapper<?, ?> m -> m.with(values);
      case null, default -> throw new IllegalArgumentException("not a mapper: " + mapper);
    };
  }

  /**
   * The {@code forward} of {@code mapper}, a {@code Mapper}, {@code ForwardMapper} or {@code
   * EditMapper}, which a container integration converts a body through.
   *
   * @throws IllegalArgumentException for a value that is not a mapper
   */
  @SuppressWarnings("unchecked")
  public static Function<Object, Object> forwardOf(final Object mapper) {
    return switch (mapper) {
      case Mapper<?, ?> m -> ((Mapper<Object, Object>) m)::forward;
      case ForwardMapper<?, ?> m -> ((ForwardMapper<Object, Object>) m)::forward;
      case EditMapper<?, ?> m -> ((EditMapper<Object, Object>) m)::forward;
      case null, default -> throw new IllegalArgumentException("not a mapper: " + mapper);
    };
  }

  /** The first need of {@code mapper} for {@code service}, or null where it has none. */
  public static Need needOf(final Object mapper, final Class<?> service) {
    final var needs = of(mapper);
    if (needs == null) return null;
    for (final var need : needs.needs()) if (need.service() == service) return need;
    return null;
  }

  /** The needs {@code mapper} holds, or null for a value that is not a mapper or needs none. */
  public static ServiceNeeds of(final Object mapper) {
    return switch (mapper) {
      case Mapper<?, ?> m -> m.serviceNeeds();
      case ForwardMapper<?, ?> m -> m.serviceNeeds();
      case EditMapper<?, ?> m -> m.serviceNeeds();
      case null, default -> null;
    };
  }
}

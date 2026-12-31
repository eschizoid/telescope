package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The words of a mapper that call a service: which services they call, the steps rebuilt bound to
 * given services, and the name a refusal gives a mapper. A mapper binds by building itself again
 * from the bound steps, so a bound mapper converts through the same composition, and writes through
 * the same writers, as one whose words call static methods.
 */
final class ServiceRows {

  private ServiceRows() {}

  /** The function {@code row} holds that calls a service, or null. */
  static Served servedOf(final Mapping<?, ?> row) {
    return switch (row) {
      case ComputeFromSource<?, ?, ?> c -> c.function() instanceof Served s ? s : null;
      case Compute<?, ?, ?> c -> c.supplier() instanceof Served s ? s : null;
      default -> null;
    };
  }

  /**
   * The services {@code steps} call: each word's own, in the words' order, then those of each
   * mapper a word names.
   */
  static List<ServiceNeeds.Need> needs(final MapStep[] steps) {
    return needs(steps, List.of());
  }

  /**
   * As {@link #needs(MapStep[])}, with {@code references}, the service each reference to another
   * entity the mapper makes is made through, after its own words' and before those of the mappers
   * it converts through.
   */
  static List<ServiceNeeds.Need> needs(final MapStep[] steps, final List<ServiceNeeds.Need> references) {
    final var own = new ArrayList<ServiceNeeds.Need>();
    final var nested = new ArrayList<Object>();
    for (final var step : steps) {
      if (!(step instanceof Mapping<?, ?> row)) continue;
      final var served = servedOf(row);
      if (served != null) own.add(need(served));
      if (row instanceof Each<?, ?> each) nested.add(each.mapper());
      if (row instanceof ComputeFromSource<?, ?, ?> c && c.function() instanceof ChainWord.Whole whole) {
        nested.add(whole.mapper());
      }
      final var kinds = kindsOf(row);
      if (kinds != null) nested.addAll(kinds.mappers());
    }
    own.addAll(references);
    return ServiceNeeds.joined(own, nested);
  }

  /**
   * The function of a {@code from(first, second, more...)} {@code row} fills its property with, as
   * it is or as a place a failure names; null for any other word.
   */
  private static ChainWord.Kinds kindsOf(final Mapping<?, ?> row) {
    if (!(row instanceof ComputeFromSource<?, ?, ?> c)) return null;
    if (c.function() instanceof ChainWord.Kinds kinds) return kinds;
    return c.function() instanceof ChainWord.Placed placed && placed.function() instanceof ChainWord.Kinds kinds
      ? kinds
      : null;
  }

  /**
   * The nodes {@code explain()} reports for the words of {@code steps} that call a service, each
   * saying whether the word is bound.
   */
  static List<OpticNode> nodes(final MapStep[] steps) {
    final var nodes = new ArrayList<OpticNode>();
    for (final var step : steps) {
      if (!(step instanceof Mapping<?, ?> row)) continue;
      final var served = servedOf(row);
      if (served != null) nodes.add(need(served).node(served.service() != null));
    }
    return nodes;
  }

  /** {@code trail} followed by the nodes of the words of {@code steps} that call a service. */
  static List<OpticNode> withNodes(final List<OpticNode> trail, final MapStep[] steps) {
    final var nodes = nodes(steps);
    if (nodes.isEmpty()) return trail;
    final var all = new ArrayList<>(trail);
    all.addAll(nodes);
    return all;
  }

  private static ServiceNeeds.Need need(final Served served) {
    return new ServiceNeeds.Need(served.serviceClass(), served.describe(), null, served.explain());
  }

  /** Whether any of {@code steps} calls a service, itself or through a mapper it names. */
  static boolean any(final MapStep[] steps) {
    for (final var step : steps) {
      if (!(step instanceof Mapping<?, ?> row)) continue;
      if (servedOf(row) != null) return true;
      if (
        row instanceof ComputeFromSource<?, ?, ?> c &&
        c.function() instanceof ChainWord.Whole whole &&
        !ServiceNeeds.joined(List.of(), List.of(whole.mapper())).isEmpty()
      ) return true;
      if (
        row instanceof Each<?, ?> each && !ServiceNeeds.joined(List.of(), List.of(each.mapper())).isEmpty()
      ) return true;
      final var kinds = kindsOf(row);
      if (
        kinds != null && !ServiceNeeds.joined(List.of(), new ArrayList<Object>(kinds.mappers())).isEmpty()
      ) return true;
    }
    return false;
  }

  /** {@code steps}, each word calling a service bound to the one {@code services} holds for it. */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  static MapStep[] bind(final MapStep[] steps, final Map<Class<?>, Object> services) {
    final var bound = new MapStep[steps.length];
    for (var i = 0; i < steps.length; i++) {
      bound[i] = steps[i] instanceof Mapping<?, ?> row ? bindRow((Mapping) row, services) : steps[i];
    }
    return bound;
  }

  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Mapping<?, ?> bindRow(final Mapping<?, ?> row, final Map<Class<?>, Object> services) {
    return switch (row) {
      case ComputeFromSource c when c.function() instanceof ChainWord.Whole whole -> new ComputeFromSource(
        c.targetTelescope(),
        new ChainWord.Whole(
          (Mapper<Object, Object>) ServiceNeeds.bindFrom(whole.mapper(), ServiceNeeds.of(whole.mapper()), services),
          whole.orElse()
        )
      );
      case ComputeFromSource c when kindsOf(c) != null -> {
        final var kinds = kindsOf(c).with(mapper ->
          (Mapper<Object, Object>) ServiceNeeds.bindFrom(mapper, ServiceNeeds.of(mapper), services)
        );
        yield new ComputeFromSource(
          c.targetTelescope(),
          c.function() instanceof ChainWord.Placed placed ? new ChainWord.Placed(kinds, placed.place()) : kinds
        );
      }
      case ComputeFromSource c when c.function() instanceof Served s -> new ComputeFromSource(
        c.targetTelescope(),
        (MapChain.FromSource) bound(s, services)
      );
      case Compute c when c.supplier() instanceof Served s -> new Compute(
        c.targetTelescope(),
        (Supplier) bound(s, services)
      );
      case Each each -> new Each(
        each.source(),
        each.sourceProperty(),
        each.tgt(),
        (Mapper<?, ?>) ServiceNeeds.bindFrom(each.mapper(), ServiceNeeds.of(each.mapper()), services),
        each.orElse()
      );
      default -> row;
    };
  }

  private static Served bound(final Served served, final Map<Class<?>, Object> services) {
    return served.bind(services.get(served.serviceClass()));
  }

  /**
   * The name a refusal gives {@code mapper}: the static field of {@code owner} holding it, as
   * {@code OrderMappers.EDITS}, and {@code type} where none does. Read only when a refusal is
   * worded.
   */
  static String nameOf(final Class<?> owner, final Object mapper, final String type) {
    if (owner == null) return type;
    for (final var field : owner.getDeclaredFields()) {
      if (!Modifier.isStatic(field.getModifiers())) continue;
      final var kind = field.getType();
      if (kind != Mapper.class && kind != MapChain.class) continue;
      try {
        field.trySetAccessible();
        if (field.get(null) == mapper) return owner.getSimpleName() + "." + field.getName();
      } catch (final IllegalAccessException | RuntimeException unreadable) {
        // A field that cannot be read names nothing; the type names the mapper instead.
      }
    }
    return type;
  }

  /**
   * The declared type of a mapper of {@code kind} between the two classes, as a message names it.
   */
  static String typeOf(final String kind, final Class<?> source, final Class<?> target) {
    return kind + "<" + source.getSimpleName() + ", " + target.getSimpleName() + ">";
  }
}

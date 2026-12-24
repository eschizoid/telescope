package io.github.eschizoid.telescope.internal.pairing;

import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.BridgeHolderProbe;
import io.github.eschizoid.telescope.internal.Reflective;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Set;

/**
 * Which mapper a mapped REST endpoint converts its body through, decided the same way by every
 * container integration: the {@code Mapper} bean registered for the pair, else the bean of the
 * {@code @Bridge} field declaring it, else {@code Telescope.mapperForward}. A pair the fallback
 * would map by name alone is refused when no property of the target pairs with one of the source.
 * The container finds the beans; this class words every refusal, and what a client is told of an
 * edit refused as stale.
 */
public final class EndpointMappers {

  private static final PairingRules<Type> RULES = new PairingRules<>(new ReflectionProps());

  private EndpointMappers() {}

  /**
   * The {@code detail} of the problem both starters answer a write refused for breaking a unique
   * constraint with: the property, and the kind of {@code entity}.
   *
   * @param entity the class of the entity the constraint is on
   * @param property the property it covers
   * @return the detail
   */
  public static String duplicateDetail(final Class<?> entity, final String property) {
    return PairingMessages.duplicateDetail(entity.getSimpleName(), property);
  }

  /**
   * The {@code detail} of the problem both starters answer an edit refused as stale with: the kind
   * of {@code entity}, its class as the persistence provider maps it, and both versions.
   *
   * @param entity the entity the edit wrote into, or null where it is not known
   * @param held the version the entity holds
   * @param sent the version the edit sends
   * @return the detail
   */
  public static String staleVersionDetail(final Object entity, final Object held, final Object sent) {
    return PairingMessages.staleVersionDetail(
      entity == null ? null : Beans.persistentClassOf(entity).getSimpleName(),
      held,
      sent
    );
  }

  /**
   * The refusal of the bean of the {@code @Bridge} field {@code field}, whose {@code row}, in the
   * mapper {@code in} where that is not the field's own, calls the service {@code service}, a
   * binary name, of which the application declares no bean. {@code quarkus} adds that a bean only
   * something built at run time looks up is one Quarkus removes unless it is marked unremovable.
   */
  public static String serviceBeanMissing(
    final String field,
    final String service,
    final String row,
    final String in,
    final boolean quarkus
  ) {
    return (
      "The bean of the @Bridge field " +
      field +
      " needs a bean of " +
      service +
      rowOf(row, in) +
      ", and the application declares none. Declare one" +
      (quarkus ? ", or, if only a mapper built at run time looks it up, mark it @Unremovable." : ".")
    );
  }

  /**
   * The refusal of the bean of the {@code @Bridge} field {@code field}, whose {@code row} calls the
   * service {@code service}, of which the application declares the beans {@code names} and none is
   * primary.
   */
  public static String serviceBeansAmbiguous(
    final String field,
    final String service,
    final String row,
    final String in,
    final List<String> names
  ) {
    return (
      "The bean of the @Bridge field " +
      field +
      " needs one bean of " +
      service +
      rowOf(row, in) +
      ", and the application declares " +
      names.size() +
      ", " +
      String.join(" and ", names) +
      ", with none primary. Mark one primary, or keep one bean of that type."
    );
  }

  /**
   * The refusal of the bean of the mapper {@code field}, declared as {@code map(...).to(...)},
   * whose word {@code row}, in the mapper {@code in} where that is not the field's own, calls the
   * service {@code service}, a binary name, of which the application declares no bean. {@code
   * quarkus} adds that a bean Quarkus removed as unused is kept by marking it unremovable.
   */
  public static String chainServiceBeanMissing(
    final String field,
    final String service,
    final String row,
    final String in,
    final boolean quarkus
  ) {
    return (
      "The mapper " +
      field +
      " needs a bean of " +
      simpleName(service) +
      wordOf(row, in) +
      ", and the application declares none. Declare a bean of " +
      service +
      (quarkus ? ", or, if the application declares one that Quarkus removed as unused, mark it @Unremovable." : ".")
    );
  }

  /**
   * The refusal of the bean of the mapper {@code field}, declared as {@code map(...).to(...)},
   * whose word {@code row} calls the service {@code service}, of which the application declares the
   * beans {@code names} and none is primary.
   */
  public static String chainServiceBeansAmbiguous(
    final String field,
    final String service,
    final String row,
    final String in,
    final List<String> names
  ) {
    return (
      "The mapper " +
      field +
      " needs one bean of " +
      simpleName(service) +
      wordOf(row, in) +
      ", and the application declares " +
      names.size() +
      ", " +
      String.join(" and ", names) +
      ", with none primary. Mark one primary, or keep one bean of " +
      service +
      "."
    );
  }

  private static String wordOf(final String row, final String in) {
    if (row == null) return "";
    return ", for " + row + (in == null ? "" : " in " + in);
  }

  private static String simpleName(final String binaryName) {
    return binaryName.substring(Math.max(binaryName.lastIndexOf('.'), binaryName.lastIndexOf('$')) + 1);
  }

  /**
   * The refusal of a mapped body whose pair two {@code @Bridge} fields, {@code first} and {@code
   * second}, each named by its class's binary name, declare, compiled apart so that neither
   * compilation saw the other.
   */
  public static String fieldsDeclareOnePair(
    final Class<?> source,
    final Class<?> target,
    final String first,
    final String second
  ) {
    return (
      "Two @Bridge fields declare " +
      source.getSimpleName() +
      " -> " +
      target.getSimpleName() +
      ", " +
      first +
      " and " +
      second +
      ", so the endpoint cannot tell which maps it. Keep one field for the pair, or declare a Mapper bean for it," +
      " which the endpoint takes first."
    );
  }

  /**
   * The refusal of an endpoint whose mapper, {@code mapper}, calls {@code service} for {@code row}
   * and is bound to none.
   */
  public static String endpointMapperUnbound(
    final String mapper,
    final String service,
    final String row,
    final String in
  ) {
    return (
      mapper +
      " needs a " +
      service +
      rowOf(row, in) +
      ", and is not bound. Inject the @Bridge field's bean, or bind the mapper with with(...) before declaring" +
      " it as a bean."
    );
  }

  private static String rowOf(final String row, final String in) {
    if (row == null) return "";
    return " for " + row + (in == null ? "" : " in " + in);
  }

  /**
   * Checks that {@code Telescope.mapperForward}, on a pair with no {@code Mapper} bean and no
   * {@code @Bridge} field's bean, fills some property of {@code target}. A generated bridge for the
   * pair, held beside the source or registered by a provider, maps it as its rows say and is not
   * checked; neither is a pair of two sealed interfaces, which the runtime mapper converts case by
   * case. Every other pair the runtime mapper walks by property, a non-sealed interface source by
   * its getters, so its two sides' properties are paired by name as the runtime mapper matches a
   * pair no row configures, and a pair where no target property pairs with a source property is
   * refused: the mapping would leave every property of each value at its default. A pair where some
   * property pairs is taken, whatever the others hold.
   *
   * @param registeredBridge whether a provider registers a generated bridge for the pair
   * @throws IllegalArgumentException when no property of {@code target} pairs with one of {@code
   *     source}
   */
  public static void checkForwardPairs(final Class<?> source, final Class<?> target, final boolean registeredBridge) {
    if (registeredBridge || BridgeHolderProbe.probeFor(source, target).isPresent()) return;
    if (RULES.decidePair(source, target, "", true) instanceof PairDecision.DispatchCases) return;
    final var sourceNames = List.of(Reflective.of(source).names(source));
    final var targetNames = List.of(Reflective.of(target).names(target));
    final var match = PairingRules.matchFields(sourceNames, targetNames, Set.of(), Set.of());
    if (match.matched().isEmpty() && !match.unmatchedTargets().isEmpty()) throw new IllegalArgumentException(
      PairingMessages.endpointNothingPairs(source, sourceNames, target, targetNames)
    );
  }
}

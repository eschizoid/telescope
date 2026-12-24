package io.github.eschizoid.telescope.internal.pairing;

import io.github.eschizoid.telescope.internal.Beans;
import java.util.List;

/**
 * The words both container integrations use: the refusal of a mapper field's bean whose service has
 * no bean or two, and what a client is told of an edit refused as stale or a write refused as a
 * duplicate.
 */
public final class EndpointMappers {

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

  private static String rowOf(final String row, final String in) {
    if (row == null) return "";
    return " for " + row + (in == null ? "" : " in " + in);
  }
}

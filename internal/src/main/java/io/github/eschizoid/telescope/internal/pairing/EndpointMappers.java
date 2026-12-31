package io.github.eschizoid.telescope.internal.pairing;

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
   * constraint with: the property, and that its value is taken, naming no class.
   *
   * @param property the property it covers
   * @return the detail
   */
  public static String duplicateDetail(final String property) {
    return PairingMessages.duplicateDetail(property);
  }

  /**
   * The {@code detail} of the problem both starters answer a change refused as stale with: what to
   * do, naming no class, no identifier and no version.
   *
   * @return the detail
   */
  public static String staleVersionDetail() {
    return PairingMessages.staleVersionDetail();
  }

  /**
   * The refusal of the bean {@code bean}, the mapper of the field {@code field}, a binary name,
   * whose word {@code row}, in the mapper {@code in} where that is not the field's own, calls the
   * service {@code service}, a binary name, of which the container holds no bean. Both starters
   * refuse with these words; {@code quarkus} adds that a bean Quarkus removed as unused is kept by
   * marking it unremovable, which is true of Quarkus alone.
   */
  public static String serviceBeanMissing(
    final String bean,
    final String field,
    final String service,
    final String row,
    final String in,
    final boolean quarkus
  ) {
    final var layout = RefusalLayout.of(
      "The bean " +
        bean +
        " cannot be made: " +
        caller(row, in, field) +
        " calls " +
        ApplyWording.article(simpleName(service)) +
        ", and the container holds no bean of " +
        service
    ).write("a bean of " + service, "in the application: a class the container finds, or a method that makes one");
    if (quarkus) layout.write(
      "@Unremovable on " + simpleName(service),
      "where it is declared: Quarkus removed it as unused"
    );
    return layout.text();
  }

  /**
   * The refusal of the bean {@code bean}, the mapper of the field {@code field}, whose word {@code
   * row} calls the service {@code service}, of which the container holds the beans {@code names}
   * and marks none as the one to use. Both starters refuse with these words, but for the annotation
   * that marks a bean as the one to use, which is each container's own.
   */
  public static String serviceBeansAmbiguous(
    final String bean,
    final String field,
    final String service,
    final String row,
    final String in,
    final List<String> names,
    final boolean quarkus
  ) {
    return RefusalLayout.of(
      "The bean " +
        bean +
        " cannot be made: " +
        caller(row, in, field) +
        " calls one " +
        simpleName(service) +
        ", and the container holds " +
        names.size() +
        " beans of " +
        service +
        ", " +
        String.join(" and ", names) +
        ", and marks none as the one to use"
    )
      .write(quarkus ? "@Alternative @Priority(1)" : "@Primary", "on the one to use")
      .write("one bean of " + service, "keep one, and take the others out")
      .text();
  }

  /**
   * The refusal of the bean of the mapper of the field {@code field}, a binary name, whose
   * generated code the class path does not hold. Both starters refuse with these words.
   */
  public static String generatedCodeMissing(final String field) {
    return (
      "The generated code of " +
      field +
      " is not on the class path. Compile its module again with telescope-codegen on the annotation processor path."
    );
  }

  /** Who calls a service: word {@code row} of the mapper {@code in}, else the field's mapper. */
  private static String caller(final String row, final String in, final String field) {
    if (row == null) return "the mapper " + field;
    return row + " of the mapper " + (in == null ? field : in);
  }

  private static String simpleName(final String binaryName) {
    return binaryName.substring(Math.max(binaryName.lastIndexOf('.'), binaryName.lastIndexOf('$')) + 1);
  }
}

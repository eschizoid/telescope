package io.github.eschizoid.telescope.internal.pairing;

/**
 * How an edit mapper treats a source property that has the name of the target's version, the
 * property the persistence provider increments: it is never written, and where the edit writes into
 * an entity it holds, the value sent is compared with the version that entity holds and a mismatch
 * refuses the edit before anything is written. A null value sends no version, so nothing is
 * compared. The source property is the version's type, boxed, so the two compare as equal values; a
 * primitive one is refused, since it is always sent and would refuse an edit that sends none, and
 * so is one of any other type, and one checked against a version whose type the target's class
 * leaves a type variable. A row writing the version is refused, since only the provider writes it.
 * The runtime mapper, the processor and the verifier take this one decision.
 */
public final class VersionChecks {

  private VersionChecks() {}

  /**
   * The names a refusal gives the two properties.
   *
   * @param owner the simple name of the class holding the version
   * @param property the version property
   * @param source the simple name of the class holding the source property
   * @param sourceProperty the source property
   */
  public record Names(String owner, String property, String source, String sourceProperty) {}

  /**
   * The refusal of the source property {@code names} names, of type {@code sourceType}, as the
   * value an edit checks against a version of type {@code versionType}; null where it is checked.
   *
   * @param names how the two properties are named
   * @param sourceType the source property's qualified type, boxed where primitive
   * @param sourcePrimitive whether the source property's type is primitive
   * @param versionType the version's qualified type, boxed where primitive, or null where the
   *     target's class leaves it a type variable
   * @return the refusal, or null
   */
  public static String refusal(
    final Names names,
    final String sourceType,
    final boolean sourcePrimitive,
    final String versionType
  ) {
    if (versionType == null) return PairingMessages.versionUnresolved(names);
    if (!sourceType.equals(versionType)) return PairingMessages.versionType(
      names,
      simple(sourceType),
      simple(versionType)
    );
    if (sourcePrimitive) return PairingMessages.versionPrimitive(names, unboxed(sourceType), simple(versionType));
    return null;
  }

  /**
   * The refusal of the source property {@code names} names, sent for a version its target declares
   * on a field with no getter, whose held value an edit cannot read to compare.
   *
   * @param names how the two properties are named
   * @return the refusal
   */
  public static String noGetter(final Names names) {
    return PairingMessages.versionNoGetter(names);
  }

  /**
   * The refusal of a row writing {@code owner}'s version {@code property}: only the provider writes
   * a version, and the one way to send it is under its own name, which the edit checks.
   *
   * @param owner the simple name of the class holding the version
   * @param property the version property
   * @return the refusal
   */
  public static String writtenByRow(final String owner, final String property) {
    return PairingMessages.versionWrittenByRow(owner, property);
  }

  /**
   * Whether {@code sent}, the version an edit sends, leaves the edit free to write into an entity
   * holding version {@code held}: nothing is sent, or what is sent equals what is held.
   *
   * @param held the version the entity holds
   * @param sent the version the edit sends, or null
   * @return whether the edit proceeds
   */
  public static boolean current(final Object held, final Object sent) {
    return sent == null || sent.equals(held);
  }

  private static String unboxed(final String boxed) {
    return switch (boxed) {
      case "java.lang.Long" -> "long";
      case "java.lang.Integer" -> "int";
      case "java.lang.Short" -> "short";
      case "java.lang.Byte" -> "byte";
      case "java.lang.Character" -> "char";
      case "java.lang.Boolean" -> "boolean";
      case "java.lang.Float" -> "float";
      case "java.lang.Double" -> "double";
      default -> simple(boxed);
    };
  }

  private static String simple(final String qualified) {
    final var dot = qualified.lastIndexOf('.');
    return dot < 0 ? qualified : qualified.substring(dot + 1);
  }
}

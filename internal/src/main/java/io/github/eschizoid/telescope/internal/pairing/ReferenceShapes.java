package io.github.eschizoid.telescope.internal.pairing;

import java.util.function.Function;

/**
 * How a chain writes a target property that refers to another entity, as the persistence mapping
 * declares it, from the source property paired with it: as a reference to the entity the source
 * names by identifier, made without reading it, either because the source is that identifier or
 * because it is a value carrying the identifier under its name. A source of the entity's own class
 * is handed across as any value is. Every other source is refused, since an edit would otherwise
 * build a new entity a reference was meant to name.
 *
 * <p>A back-reference, the property a collection of the entity's owner sets on each element, is
 * never written by an edit into an element it is handed, so an identifier sent for one would be
 * lost: that is refused too, and any other source of it converts as it did before. A primitive
 * identifier is refused, since it is always sent and cannot say that no entity is named. The
 * runtime mapper and the processor take this one decision.
 */
public final class ReferenceShapes {

  private ReferenceShapes() {}

  /** What the source of a reference is. */
  public sealed interface Shape permits Sent, Carried, Refused {}

  /** The source is the identifier itself. */
  public record Sent() implements Shape {}

  /** The source is a value carrying the identifier as its property {@code property}. */
  public record Carried(String property) implements Shape {}

  /** The pair cannot make a reference, for the reason {@code message} gives. */
  public record Refused(String message) implements Shape {}

  /**
   * The names a decision and its refusals give the two properties.
   *
   * @param owner the simple name of the class holding the target property
   * @param property the target property
   * @param source the simple name of the class holding the source property
   * @param sourceProperty the source property
   * @param entity the simple name of the entity referred to
   */
  public record Names(String owner, String property, String source, String sourceProperty, String entity) {}

  /**
   * The source property a reference is written from.
   *
   * @param type its type's qualified name, boxed where primitive
   * @param name its type as a refusal names it
   * @param primitive whether its type is primitive
   * @param carried the boxed type of the source type's readable property of a name, or null where
   *     it has none
   */
  public record Source(String type, String name, boolean primitive, Function<String, String> carried) {}

  /**
   * The back-reference the target property is: what sets it, as {@code POrder.lines}, the owner's
   * collection whose {@code mappedBy} names it, or null where it is named for the element, which no
   * word of a chain does.
   */
  public record BackReference(String collection) {}

  /**
   * The shape of a reference written from {@code source}, or null where the source is a value of
   * the entity's own class, which is handed across, or where the target is a back-reference the
   * source does not name by identifier.
   *
   * @param names how the two properties are named
   * @param entityAssignable whether the source's type is the entity's class or a subclass of it
   * @param identifier the entity's identifier property, or null where it has several
   * @param identifierType the identifier's qualified type, boxed, or null where {@code identifier}
   *     is
   * @param source the source property
   * @param backReference the back-reference the target property is, or null where it is none
   * @return the shape, or null
   */
  public static Shape decide(
    final Names names,
    final boolean entityAssignable,
    final String identifier,
    final String identifierType,
    final Source source,
    final BackReference backReference
  ) {
    if (entityAssignable) return null;
    final var shape = shape(names, identifier, identifierType, source);
    if (backReference != null) return shape instanceof Refused
      ? null
      : new Refused(PairingMessages.referenceBackReference(names, backReference.collection()));
    if (shape instanceof Sent && source.primitive()) return new Refused(
      PairingMessages.referencePrimitive(names, source.name(), simple(identifierType))
    );
    return shape;
  }

  private static Shape shape(
    final Names names,
    final String identifier,
    final String identifierType,
    final Source source
  ) {
    if (identifier == null) return new Refused(PairingMessages.referenceComposite(names));
    if (source.type().equals(identifierType)) return new Sent();
    final var held = source.carried().apply(identifier);
    if (held == null) return new Refused(
      PairingMessages.referenceNotCarried(names, source.name(), identifier, simple(identifierType))
    );
    if (!held.equals(identifierType)) return new Refused(
      PairingMessages.referenceIdentifierType(names, source.name(), identifier, simple(identifierType), simple(held))
    );
    return new Carried(identifier);
  }

  /**
   * What {@code explain()} reports for a reference, the words both paths use: {@code
   * OrderLine.product: reference to Product by id}, and for a value carrying the identifier, {@code
   * OrderLine.product: reference to Product by id, from ProductRef, whose other properties are not
   * read}.
   *
   * @param carrier the simple name of the class carrying the identifier, or null where the source
   *     is the identifier
   */
  public static String explain(final Names names, final String identifier, final String carrier) {
    return (
      names.owner() +
      "." +
      names.property() +
      ": reference to " +
      names.entity() +
      " by " +
      identifier +
      (carrier == null ? "" : ", from " + carrier + ", whose other properties are not read")
    );
  }

  /**
   * What a refusal of an unbound mapper names in place of a word, for a reference: {@code
   * OrderLine.product, a reference to Product by id}.
   */
  public static String row(final Names names, final String identifier) {
    return names.owner() + "." + names.property() + ", a reference to " + names.entity() + " by " + identifier;
  }

  private static String simple(final String qualified) {
    final var dot = qualified.lastIndexOf('.');
    return dot < 0 ? qualified : qualified.substring(dot + 1);
  }
}

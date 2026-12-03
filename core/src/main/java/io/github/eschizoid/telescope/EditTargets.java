package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.pairing.GeneratedProperties;
import io.github.eschizoid.telescope.internal.pairing.ReferenceShapes;
import io.github.eschizoid.telescope.internal.pairing.VersionChecks;
import java.lang.invoke.MethodType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The target properties of an edit mapper that no edit writes without a row saying so: those whose
 * persistence mapping generates their value, as the registered container policy answers, and the
 * back-reference of an element, which the write of the collection holding it sets.
 */
final class EditTargets {

  private EditTargets() {}

  /** The properties of {@code target} the registered container policy answers are generated. */
  static List<String> generated(final Class<?> target, final Reflective refl) {
    if (target.isRecord()) return List.of();
    final var names = new ArrayList<String>();
    for (final var name : refl.names(target)) if (ContainerCopy.generated(target, name)) names.add(name);
    return names;
  }

  /**
   * The generated properties of {@code target} that the conversion of a pair an edit mapper writes
   * never writes: every one but those a row writes, as {@code claimed} and {@code rowWritten} hold.
   */
  static List<String> unwritten(
    final Class<?> target,
    final Reflective refl,
    final Set<String> claimed,
    final Set<String> rowWritten
  ) {
    return GeneratedProperties.unwritten(
      generated(target, refl),
      name -> claimed.contains(name) || rowWritten.contains(name)
    );
  }

  /**
   * The refusal of {@code source}'s property {@code name} as the value an edit checks against
   * {@code target}'s version of that name, as {@link VersionChecks} decides it; null where it is
   * checked.
   */
  static String versionRefusal(
    final Class<?> source,
    final Reflective srcRefl,
    final Class<?> target,
    final Reflective tgtRefl,
    final String name
  ) {
    final var sent = rawClass(srcRefl.genericType(source, name));
    if (sent == null) return null;
    // A version a generic superclass declares is read as the type the target's class gives it.
    final var version = rawClass(
      target.isRecord() ? tgtRefl.genericType(target, name) : Beans.resolvedPropertyType(target, name)
    );
    return VersionChecks.refusal(
      new VersionChecks.Names(target.getSimpleName(), name, source.getSimpleName(), name),
      boxed(sent).getName(),
      sent.isPrimitive(),
      version == null ? null : boxed(version).getName()
    );
  }

  /**
   * The refusal of a row writing {@code target}'s version, which only the provider writes, as
   * {@code claimed} and {@code rowWritten} hold the properties rows write; null where none does.
   */
  static String versionRowRefusal(
    final Class<?> target,
    final Reflective refl,
    final Set<String> claimed,
    final Set<String> rowWritten
  ) {
    for (final var name : generated(target, refl)) {
      if (!ContainerCopy.version(target, name)) continue;
      if (claimed.contains(name) || rowWritten.contains(name)) return VersionChecks.writtenByRow(
        target.getSimpleName(),
        name
      );
    }
    return null;
  }

  private static Class<?> boxed(final Class<?> type) {
    return type.isPrimitive() ? MethodType.methodType(type).wrap().returnType() : type;
  }

  /**
   * The properties of {@code target} that point back at an owner holding a collection of {@code
   * target}: the one a {@code backReference} row given to this mapper names for {@code target}, and
   * each property of a class whose collection of {@code target} names it in what the registered
   * container policy answers, as {@code @OneToMany(mappedBy)} does with {@code telescope-jpa}.
   */
  static List<String> backReferences(
    final Class<?> target,
    final Reflective refl,
    final DeepMap.BackReferenceRows rows
  ) {
    if (target.isRecord()) return List.of();
    final var names = new ArrayList<String>();
    final var pinned = rows.ownedBy(target);
    if (pinned != null) names.add(pinned);
    for (final var name : refl.names(target)) {
      if (!names.contains(name) && backReferenceOf(target, name, refl, rows) != null) names.add(name);
    }
    return names;
  }

  /**
   * The back-reference property {@code name} of {@code target} is, as {@link #backReferences} finds
   * them: the owner's collection whose answer from the registered container policy names it, or one
   * with no collection where a {@code backReference} row given to this mapper names it; null where
   * it is no back-reference.
   */
  static ReferenceShapes.BackReference backReferenceOf(
    final Class<?> target,
    final String name,
    final Reflective refl,
    final DeepMap.BackReferenceRows rows
  ) {
    if (target.isRecord()) return null;
    if (name.equals(rows.ownedBy(target))) return new ReferenceShapes.BackReference(null);
    final var owner = rawClass(refl.genericType(target, name));
    if (
      owner == null || owner.isRecord() || owner.isEnum() || owner.isPrimitive() || owner.getName().startsWith("java.")
    ) return null;
    for (final var collection : Reflective.BEANS.names(owner)) {
      final var element = Beans.collectionElement(owner, collection);
      if (element == null || !element.isAssignableFrom(target)) continue;
      if (name.equals(ContainerCopy.backReference(owner, collection))) return new ReferenceShapes.BackReference(
        owner.getSimpleName() + "." + collection
      );
    }
    return null;
  }

  private static Class<?> rawClass(final Type type) {
    if (type instanceof Class<?> cls) return cls;
    if (type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw) {
      return raw;
    }
    return null;
  }
}

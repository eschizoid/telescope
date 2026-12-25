package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.internal.Reflective;
import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.ReferenceShapes;
import java.lang.invoke.MethodType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The target properties of an edit mapper that refer to another entity, as the registered container
 * policy answers: each is written as the entity its source names by identifier, made through the
 * service the policy names without reading it, rather than as a new entity the conversion builds.
 * The service is one the mapper needs, as a row's service is, so an unbound mapper refuses before
 * it reads anything and {@code with(...)} or a starter's bean binds it.
 */
final class EditReferences {

  private EditReferences() {}

  /**
   * The conversion of {@code sourceType}, the type of property {@code sourceProperty} of {@code
   * source}, into property {@code property} of {@code owner}, where the policy answers that the
   * target property is a reference; null where it is not one, or where the source is a value of the
   * entity's own class, or a back-reference's source names no entity by identifier. The service the
   * reference is made through is the one {@code services} holds, null where the mapper is not
   * bound; the need is added to {@code needs}.
   *
   * @param ownerRefl how {@code owner}'s properties are read
   * @param rows the {@code backReference} rows given to the mapper
   * @param ownPair whether the pair is a chain's own, where a back-reference is an ordinary
   *     reference
   * @throws IllegalArgumentException where the source cannot name the entity, as the shared rule
   *     refuses it
   */
  static Iso<Object, Object> conversion(
    final Class<?> owner,
    final String property,
    final Class<?> source,
    final String sourceProperty,
    final Type sourceType,
    final Reflective ownerRefl,
    final DeepMap.BackReferenceRows rows,
    final Map<Class<?>, Object> services,
    final List<ServiceNeeds.Need> needs,
    final boolean ownPair
  ) {
    final var reference = ContainerCopy.reference(owner, property);
    if (reference == null) return null;
    final var sourceClass = rawClassOf(sourceType);
    if (sourceClass == null) return null;
    final var entity = reference.entity();
    final var names = new ReferenceShapes.Names(
      owner.getSimpleName(),
      property,
      source.getSimpleName(),
      sourceProperty,
      entity.getSimpleName()
    );
    final var carrier = Reflective.of(sourceClass);
    final var shape = ReferenceShapes.decide(
      names,
      entity.isAssignableFrom(sourceClass),
      reference.identifier(),
      reference.identifierType() == null ? null : reference.identifierType().getName(),
      new ReferenceShapes.Source(
        boxed(sourceClass).getName(),
        sourceClass.getSimpleName(),
        sourceClass.isPrimitive(),
        name -> {
          if (!carries(sourceClass) || !List.of(carrier.names(sourceClass)).contains(name)) return null;
          final var held = rawClassOf(carrier.genericType(sourceClass, name));
          return held == null ? null : boxed(held).getName();
        }
      ),
      ownPair ? null : EditTargets.backReferenceOf(owner, property, ownerRefl, rows)
    );
    if (shape == null) return null;
    if (shape instanceof ReferenceShapes.Refused refused) throw new IllegalArgumentException(refused.message());
    final var carried = shape instanceof ReferenceShapes.Carried;
    needs.add(
      new ServiceNeeds.Need(
        reference.resolver(),
        ReferenceShapes.row(names, reference.identifier()),
        null,
        ReferenceShapes.explain(names, reference.identifier(), carried ? sourceClass.getSimpleName() : null),
        entity
      )
    );
    final var resolver = services == null ? null : services.get(reference.resolver());
    final Function<Object, Object> forward;
    if (shape instanceof ReferenceShapes.Carried(final var identifier)) {
      final var at = List.of(carrier.names(sourceClass)).indexOf(identifier);
      final var reader = carrier.positionalReaders(sourceClass, null)[at];
      final var refusal = PairingMessages.referenceSentWithoutIdentifier(
        names,
        sourceClass.getSimpleName(),
        identifier
      );
      forward = sent ->
        ContainerCopy.resolveCarried(resolver, entity, sent, sent == null ? null : reader.apply(sent), refusal);
    } else forward = sent -> ContainerCopy.resolve(resolver, entity, sent);
    final var row = ReferenceShapes.row(names, reference.identifier());
    return Iso.of(forward, value -> {
      throw new UnsupportedOperationException(row + ", converts forward only");
    });
  }

  /**
   * Whether values of {@code type} can carry an identifier as a property: a record or a bean, not a
   * primitive, an array, an enum or a class of the JDK's own.
   */
  private static boolean carries(final Class<?> type) {
    return !type.isPrimitive() && !type.isArray() && !type.isEnum() && !type.getName().startsWith("java.");
  }

  private static Class<?> rawClassOf(final Type type) {
    if (type instanceof Class<?> cls) return cls;
    if (
      type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw
    ) return raw;
    return null;
  }

  /** {@code type}, or its wrapper where it is primitive. */
  private static Class<?> boxed(final Class<?> type) {
    return MethodType.methodType(type).wrap().returnType();
  }
}

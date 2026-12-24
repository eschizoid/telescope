package io.github.eschizoid.telescope.mapping;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import java.util.function.Supplier;

/**
 * The row a chain's {@code each(Order::getItems, ITEM)} stands for: the elements of the target
 * collection {@code tgt} are what {@code mapper} makes of the elements of the source collection of
 * the same name, {@code sourceProperty} of {@code source}. The source side is named, not read
 * through a method reference, since the chain names only the target.
 *
 * <p>Internal: users write {@code each} on a chain and never name this type.
 *
 * @param source the class the source collection is a property of
 * @param sourceProperty the name of the source collection
 * @param tgt the target collection's accessor
 * @param mapper the mapper converting each element
 * @param orElse for a single value converted through {@code mapper}, what fills the target property
 *     where the value or what {@code mapper} makes of it is null; null for none
 * @param <A> the source
 * @param <B> the target
 */
public record Each<A, B>(
  Class<A> source,
  String sourceProperty,
  Accessor<B, ?> tgt,
  ForwardMapper<?, ?> mapper,
  Supplier<?> orElse
) implements Mapping<A, B> {
  /** The row with no {@code orElse}. */
  public Each(
    final Class<A> source,
    final String sourceProperty,
    final Accessor<B, ?> tgt,
    final ForwardMapper<?, ?> mapper
  ) {
    this(source, sourceProperty, tgt, mapper, null);
  }

  @Override
  public Class<A> sourceClass() {
    return source;
  }

  @Override
  public Class<B> targetClass() {
    return LambdaIntrospection.receiverClassOf(tgt);
  }

  @Override
  public String sourceField() {
    return sourceProperty;
  }

  @Override
  public String targetField() {
    return LambdaIntrospection.methodNameOf(tgt);
  }
}

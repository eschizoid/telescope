package io.github.eschizoid.telescope.mapping;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.TwoWayMapper;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import java.util.Map;

/**
 * Nested-mapper correspondence row from {@link Mapping#via(Accessor, Accessor, TwoWayMapper)}.
 * {@code DeepMap} reads the nested {@link TwoWayMapper}'s public {@code forward} / {@code backward}
 * / {@code sourceClass} / {@code targetClass} and assembles the lifted Iso itself, so no internal
 * optic type appears on this record's surface. The accessor / mapper type parameters are erased
 * ({@code ?}) because the same {@code via(...)} call can either supply a matching-shape mapper or
 * an element-level mapper that telescope lifts through the accessor's container shape at
 * row-processing time (see {@code DeepMap.fieldIsoOf}).
 *
 * <p>Internal — users construct via {@link Mapping#via(Accessor, Accessor, TwoWayMapper)} and never
 * see this type at the call site.
 *
 * <p>{@code editMapper} is the {@link EditMapper} whose mapper {@code nested} is, where the row
 * names one, which only {@code Telescope.edits} accepts: it converts forward alone. {@code oneWay}
 * is the {@link Mapper} {@code nested} runs, where the row names one, which a mapper converting
 * both ways refuses. Each is null otherwise.
 */
public record Via<A, B>(
  Accessor<A, ?> src,
  Accessor<B, ?> tgt,
  TwoWayMapper<?, ?> nested,
  EditMapper<?, ?> editMapper,
  Mapper<?, ?> oneWay
) implements Mapping<A, B> {
  /** A row converting through a two-way mapper. */
  public Via(final Accessor<A, ?> src, final Accessor<B, ?> tgt, final TwoWayMapper<?, ?> nested) {
    this(src, tgt, nested, null, null);
  }

  /** A row converting through the mapper an edit mapper runs. */
  public Via(
    final Accessor<A, ?> src,
    final Accessor<B, ?> tgt,
    final TwoWayMapper<?, ?> nested,
    final EditMapper<?, ?> editMapper
  ) {
    this(src, tgt, nested, editMapper, null);
  }

  /**
   * A row converting through {@code mapper}, one way: the two-way mapper the deep-mapping engine
   * lifts runs {@code mapper} forward and refuses backward.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public static <A, B> Via<A, B> oneWay(final Accessor<A, ?> src, final Accessor<B, ?> tgt, final Mapper<?, ?> mapper) {
    final Mapper<Object, Object> named = (Mapper<Object, Object>) mapper;
    final TwoWayMapper<?, ?> engine = TwoWayMapper.create(
      named::map,
      value -> {
        throw new UnsupportedOperationException("via(...) converts one way through a Mapper, which has no backward");
      },
      (Class) mapper.sourceClass(),
      (Class) mapper.targetClass(),
      Map.of()
    );
    return new Via<>(src, tgt, engine, null, mapper);
  }

  /** Whether the row names an edit mapper. */
  public boolean edits() {
    return editMapper != null;
  }

  /** The mapper the row names: an edit mapper, a one-way mapper or a two-way one. */
  public Object named() {
    return editMapper != null ? editMapper : oneWay != null ? oneWay : nested;
  }

  @Override
  public Class<A> sourceClass() {
    return LambdaIntrospection.receiverClassOf(src);
  }

  @Override
  public Class<B> targetClass() {
    return LambdaIntrospection.receiverClassOf(tgt);
  }

  @Override
  public String sourceField() {
    return LambdaIntrospection.methodNameOf(src);
  }

  @Override
  public String targetField() {
    return LambdaIntrospection.methodNameOf(tgt);
  }
}

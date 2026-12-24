package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.ForwardMapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.mapping.Mapping;
import java.io.Serial;
import java.io.Serializable;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * One word of a chain after {@code to}, as {@link MapChain} and {@link ApplyChain} hold it. {@code
 * set}, {@code from}, {@code using}, {@code to} and {@code orElse} mean the same in both chains and
 * are held as the same records; {@code each} names a forward mapper in one and an edit mapper in
 * the other, and {@code matching} and {@code protect} are words of {@code apply} alone.
 */
sealed interface ChainWord {
  /** The target property the word fills, or null for a word naming none. */
  Accessor<?, ?> target();

  /** {@code set(target).from(steps...)}, with its {@code orElse} or null. */
  record FromSource(Accessor<?, ?> target, List<Accessor<?, ?>> steps, Default orElse) implements ChainWord {}

  /**
   * {@code set(target).using(method)}, where {@code supplier} holds for a method taking nothing,
   * with its {@code orElse} or null.
   */
  record Using(Accessor<?, ?> target, Serializable method, boolean supplier, Default orElse) implements ChainWord {}

  /** {@code each(target, mapper)} of a {@code map} chain. */
  record EachOf(Accessor<?, ?> target, ForwardMapper<?, ?> mapper) implements ChainWord {}

  /** {@code each(target, mapper)} of an {@code apply} chain. */
  record EachEdit(Accessor<?, ?> target, Updater<?, ?> mapper) implements ChainWord {}

  /** {@code set(target).from(step, mapper)}, with its {@code orElse} or null. */
  record Through(
    Accessor<?, ?> target,
    Accessor<?, ?> step,
    ForwardMapper<?, ?> mapper,
    Default orElse
  ) implements ChainWord {}

  /** {@code set(target).to(value)}. */
  record Fixed(Accessor<?, ?> target, Object value) implements ChainWord {}

  /** {@code set(constant).from(sources...)}, which names constants rather than a property. */
  record Constants(Object constant, List<Object> sources) implements ChainWord {
    @Override
    public Accessor<?, ?> target() {
      return null;
    }
  }

  /**
   * {@code matching(held)}, and {@code from(sent)} after it, or null where the sent key is the
   * property of the held key's name.
   */
  record Matching(Accessor<?, ?> held, Accessor<?, ?> sent) implements ChainWord {
    @Override
    public Accessor<?, ?> target() {
      return null;
    }
  }

  /** {@code protect(properties...)}, of either side. */
  record Protect(List<Accessor<?, ?>> properties) implements ChainWord {
    @Override
    public Accessor<?, ?> target() {
      return null;
    }
  }

  /**
   * What an {@code orElse} gives: {@code value}, or what {@code supplier} gives where it is not
   * null. Both null is an {@code orElse(null)}.
   */
  record Default(Object value, MapChain.Fallback<?> supplier) {
    /** What the {@code orElse} was given: the value, or the supplier. */
    Object held() {
      return supplier != null ? supplier : value;
    }

    /** What fills the property where the word gives null. */
    Supplier<?> fallback() {
      if (supplier != null) return supplier;
      final var held = value;
      return () -> held;
    }
  }

  /**
   * The function a {@code from} of several steps, or of one with an {@code orElse}, fills its
   * property with: each step applied to what the one before gave, none to null, and {@code orElse}
   * where the last gave null.
   */
  record Steps(List<Accessor<?, ?>> steps, Supplier<?> orElse) implements Mapping.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    @SuppressWarnings("unchecked")
    public Object apply(final Object source) {
      Object at = source;
      for (final var step : steps) {
        if (at == null) break;
        at = ((Function<Object, Object>) step).apply(at);
      }
      return at != null || orElse == null ? at : orElse.get();
    }
  }
}

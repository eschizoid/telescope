package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.MappedAt;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.io.Serial;
import java.io.Serializable;
import java.lang.reflect.Type;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * One word of a chain after {@code to}, as {@link MapChain} and {@link ApplyChain} hold it. {@code
 * set}, {@code from}, {@code fromService}, {@code to} and {@code orElse} mean the same in both
 * chains and are held as the same records; {@code each} names a forward mapper in one and an edit
 * mapper in the other, and {@code matching} and {@code protect} are words of {@code apply} alone.
 */
sealed interface ChainWord {
  /** The target property the word fills, or null for a word naming none. */
  Accessor<?, ?> target();

  /** How a refusal names {@code word}: the method it is written with, as {@code protect(...)}. */
  static String written(final ChainWord word) {
    return switch (word) {
      case Once __ -> "setOnce(...)";
      case Protect __ -> "protect(...)";
      case Matching __ -> "matching(...)";
      case Except __ -> "ignoring(...)";
      case EachEdit __ -> "each(...) through an updater";
      case Updating __ -> "from(..., an updater)";
      default -> word.getClass().getSimpleName();
    };
  }

  /** {@code set(target).from(steps...)}, with its {@code orElse} or null. */
  record FromSource(Accessor<?, ?> target, List<Accessor<?, ?>> steps, Default orElse) implements ChainWord {}

  /**
   * {@code set(target).fromService(method)}, where {@code supplier} holds for a method taking
   * nothing, with its {@code orElse} or null.
   */
  record Using(Accessor<?, ?> target, Serializable method, boolean supplier, Default orElse) implements ChainWord {}

  /**
   * {@code each(target, mapper)} of a {@code map} chain; {@code named} is what the word names, the
   * mapper itself or the updater it builds each element through.
   */
  record EachOf(Accessor<?, ?> target, Mapper<?, ?> mapper, Object named) implements ChainWord {
    /** {@code each(target, mapper)}, naming {@code mapper} itself. */
    EachOf(final Accessor<?, ?> target, final Mapper<?, ?> mapper) {
      this(target, mapper, mapper);
    }
  }

  /** {@code each(target, mapper)} of an {@code apply} chain. */
  record EachEdit(Accessor<?, ?> target, Updater<?, ?> mapper) implements ChainWord {}

  /** {@code set(target).from(step, mapper)}, with its {@code orElse} or null. */
  record Through(
    Accessor<?, ?> target,
    Accessor<?, ?> step,
    Mapper<?, ?> mapper,
    Default orElse
  ) implements ChainWord {}

  /**
   * {@code set(target).from(first, second, more...)}, with its {@code orElse} or null: the source,
   * a sealed type, goes to the one of {@code mappers} that takes its case.
   */
  record ByKind(Accessor<?, ?> target, List<Mapper<?, ?>> mappers, Default orElse) implements ChainWord {}

  /**
   * {@code set(target).from(step, updater)} of an {@code apply} chain, with its {@code orElse} or
   * null: the nested object held is changed by {@code updater}, or made by it where none is held.
   */
  record Updating(
    Accessor<?, ?> target,
    Accessor<?, ?> step,
    Updater<?, ?> updater,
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

  /**
   * {@code setOnce(target)} and the word after it, {@code word}: a {@code from}, a {@code
   * fromService} or a {@code to} that writes only an object a change makes, never a held one.
   */
  record Once(ChainWord word) implements ChainWord {
    @Override
    public Accessor<?, ?> target() {
      return word.target();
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
   * {@code ignoring(properties...)}: sent properties, of the sent class or a class it reaches, not
   * read here on purpose.
   */
  record Except(List<Accessor<?, ?>> properties) implements ChainWord {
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
   * The function a {@code from(MAPPER)} stands for: what {@code mapper} makes of the whole source,
   * or what {@code orElse} gives where that is null.
   */
  record Whole(Mapper<Object, Object> mapper, Supplier<?> orElse) implements MapChain.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Object apply(final Object source) {
      final var made = source == null ? null : mapper.map(source);
      return made != null || orElse == null ? made : orElse.get();
    }
  }

  /**
   * The function a {@code from(first, second, more...)} stands for: what the one of {@code mappers}
   * taking the class of the source makes of it, or what {@code orElse} gives where that is null.
   * Which one takes a class is worked out once per class. A class none takes, a case the source
   * gained after the mapper was checked, is refused in {@code unknown}'s words. It is never
   * serialized: a function of a chain is {@code Serializable} for what a method reference says of
   * itself, and this is no method reference.
   */
  @SuppressWarnings("serial")
  static final class Kinds implements MapChain.FromSource<Object, Object> {

    @Serial
    private static final long serialVersionUID = 1L;

    private final List<Mapper<Object, Object>> mappers;
    private final Supplier<?> orElse;
    private final transient Function<Class<?>, String> unknown;
    private final transient ClassValue<Mapper<Object, Object>> taker = new ClassValue<>() {
      @Override
      protected Mapper<Object, Object> computeValue(final Class<?> type) {
        for (final var mapper : mappers) if (mapper.sourceClass().isAssignableFrom(type)) return mapper;
        return null;
      }
    };

    Kinds(
      final List<Mapper<Object, Object>> mappers,
      final Supplier<?> orElse,
      final Function<Class<?>, String> unknown
    ) {
      this.mappers = List.copyOf(mappers);
      this.orElse = orElse;
      this.unknown = unknown;
    }

    /** The mappers, in the order the word names them. */
    List<Mapper<Object, Object>> mappers() {
      return mappers;
    }

    /** What fills the property where the mapper gives null, or null. */
    Supplier<?> orElse() {
      return orElse;
    }

    /** These kinds, each mapper replaced by what {@code each} makes of it. */
    Kinds with(final Function<Mapper<Object, Object>, Mapper<Object, Object>> each) {
      final var replaced = new ArrayList<Mapper<Object, Object>>(mappers.size());
      for (final var mapper : mappers) replaced.add(each.apply(mapper));
      return new Kinds(replaced, orElse, unknown);
    }

    /** The mapper taking {@code value}'s class; refused where none takes it. */
    Mapper<Object, Object> takerOf(final Object value) {
      final var found = taker.get(value.getClass());
      if (found == null) throw new IllegalStateException(unknown.apply(value.getClass()));
      return found;
    }

    @Override
    public Object apply(final Object source) {
      final var made = source == null ? null : takerOf(source).map(source);
      return made != null || orElse == null ? made : orElse.get();
    }
  }

  /**
   * The function of a {@code from}, whose failure says where it happened, as {@code in
   * Clinic.EVENT, set(CalendarEvent::start)}.
   */
  record Placed(
    MapChain.FromSource<Object, Object> function,
    String place
  ) implements MapChain.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public Object apply(final Object source) {
      try {
        return function.apply(source);
      } catch (final Exception failure) {
        throw failedAt(failure, place);
      }
    }

    /**
     * {@code failure}, which a word's function threw, noted with {@code place}, to be thrown again:
     * itself, a checked exception the function throws without declaring it included, thrown here.
     */
    static RuntimeException failedAt(final Exception failure, final String place) {
      // Text a built-in conversion of the word's value refuses names the word's property already,
      // and the levels around it add theirs as it travels out.
      final var text = failure instanceof RuntimeException unchecked ? ValueRefused.text(unchecked) : null;
      if (text != null) return text;
      if (failure instanceof RuntimeException unchecked) return MappedAt.at(unchecked, place);
      throw Placed.<RuntimeException>thrownAsItIs(MappedAt.noted(failure, place));
    }

    /** Throws {@code e} as it is, a checked exception included, which the compiler cannot see. */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException thrownAsItIs(final Throwable e) throws T {
      throw (T) e;
    }
  }

  /**
   * The conversion a {@code from}'s value takes into {@code property} of {@code owner}, a reference
   * to another entity, where the value is of type {@code gives}, the last step of {@code source}
   * named {@code read}: a reference made through the service the persistence mapping names, which
   * the runtime mapper builds in its place once it knows the services it is bound to, and whose
   * refusal names {@code field}, the source property the first step reads. It is never applied
   * itself.
   */
  record Refer(
    Class<?> owner,
    String property,
    Class<?> source,
    String read,
    Type gives,
    String field
  ) implements Function<Object, Object> {
    @Override
    public Object apply(final Object value) {
      throw new IllegalStateException("a reference a from makes is converted by the mapper building it");
    }
  }

  /**
   * The function a {@code from} of several steps, or of one with an {@code orElse}, fills its
   * property with: each step applied to what the one before gave, none to null, the value converted
   * by {@code convert} where it has one, and {@code orElse} where the last gave null.
   */
  record Steps(
    List<Accessor<?, ?>> steps,
    Supplier<?> orElse,
    Function<Object, Object> convert
  ) implements MapChain.FromSource<Object, Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The steps with no conversion of the value they give. */
    Steps(final List<Accessor<?, ?>> steps, final Supplier<?> orElse) {
      this(steps, orElse, null);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object apply(final Object source) {
      Object at = source;
      for (final var step : steps) {
        if (at == null) break;
        at = ((Function<Object, Object>) step).apply(at);
      }
      return settled(at, orElse, convert);
    }

    /**
     * These steps as a change runs them: a step that throws an {@link IllegalArgumentException} or
     * a {@link DateTimeException} has refused the value, a problem at the field {@code fieldOf}
     * gives for its position, worded by what the step gives, else by {@code wanted}, what the
     * property holds.
     */
    @SuppressWarnings("unchecked")
    Function<Object, Object> refusing(final IntFunction<String> fieldOf, final Class<?> wanted) {
      return source -> {
        Object at = source;
        for (var k = 0; k < steps.size(); k++) {
          if (at == null) break;
          final var step = steps.get(k);
          try {
            at = ((Function<Object, Object>) step).apply(at);
          } catch (final IllegalArgumentException | DateTimeException failure) {
            throw ChainValues.stepRefused(failure, fieldOf.apply(k), gives(step, wanted));
          }
        }
        return settled(at, orElse, convert);
      };
    }

    /** The class {@code step} gives, or {@code wanted} where it does not say. */
    private static Class<?> gives(final Accessor<?, ?> step, final Class<?> wanted) {
      final var gives = LambdaIntrospection.givesOf(step);
      final var raw = gives == null ? null : CheckPlaces.raw(gives.gives());
      return raw == null || raw == Object.class ? wanted : raw;
    }

    /**
     * What the word fills its property with once the last step gave {@code at}: {@code at}
     * converted by {@code convert} where there is one, and {@code orElse} where that is nothing.
     * The conversion {@code check} runs settles the value through this too, with a conversion that
     * records what it refuses.
     */
    static Object settled(final Object at, final Supplier<?> orElse, final Function<Object, Object> convert) {
      // An empty Optional is nothing: the orElse answers it, whatever the property holds.
      if (orElse != null && at instanceof Optional<?> optional && optional.isEmpty()) return orElse.get();
      if (at != null) {
        // A value converting into nothing, as an empty Optional into an object, takes the orElse.
        final var converted = convert == null ? at : convert.apply(at);
        if (converted != null || orElse == null) return converted;
        return orElse.get();
      }
      if (orElse != null) return orElse.get();
      // A null into an Optional converts into an empty one, as a property of the same name does.
      return convert == null ? null : convert.apply(null);
    }
  }
}

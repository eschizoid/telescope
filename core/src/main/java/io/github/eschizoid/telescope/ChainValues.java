package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.KeptFailures;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.KindWording;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.DateTimeException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * <b>Codegen-support seam — NOT public API.</b> What the value a {@code from} of a {@code
 * map(...).to(...)} chain gives becomes in the target property, where Java does not assign it as it
 * is: the conversion a property of the same name takes, every element included, built by the same
 * per-component resolution a mapper builds for a property. The runtime path and the generated code
 * convert through this one class, so both parse, widen and refuse a value alike and in the same
 * words. Which pairs reach it is decided when the mapper is built, by {@code ChainRules.fromValue}.
 */
public final class ChainValues {

  private ChainValues() {}

  private static final Map<List<Object>, Function<Object, Object>> CONVERTERS = new ConcurrentHashMap<>();

  /**
   * The refusal of {@code value}, a case of the sealed source of the chain {@code field} that none
   * of the mappers of its {@code from(FIRST, SECOND, ...)} filling {@code property} takes, as for a
   * case the source gained after the chain was compiled: in the words the runtime path refuses it
   * in. The generated {@code switch} throws it from its {@code default}.
   *
   * @param field the chain field, as {@code Messages.MESSAGE}
   * @param property the property the word fills
   * @param value the value no mapper takes
   * @param mappers the mappers the word names, as it names them
   * @return the refusal, to be thrown
   */
  public static IllegalStateException noMapperTakes(
    final String field,
    final String property,
    final Object value,
    final String... mappers
  ) {
    return new IllegalStateException(
      KindWording.unknownCase(field, property, value.getClass().getSimpleName(), List.of(mappers))
    );
  }

  /**
   * The conversion of a value of {@code gives}, a full type, into target property {@code property},
   * of {@code holds}; it gives null for null.
   */
  public static Function<Object, Object> converter(final Type gives, final Type holds, final String property) {
    return CONVERTERS.computeIfAbsent(List.of(gives, holds, property), __ -> {
      final var converts = DeepMap.valueConverter(gives, holds, property);
      // A null lifts into an empty Optional, as a nullable property of the same name does.
      final var empty = optional(holds) && !optional(gives) ? Optional.empty() : null;
      return value -> value == null ? empty : converts.apply(value);
    });
  }

  /**
   * The conversion of the source container {@code read}, of {@code gives}, into the target property
   * {@code written}, of {@code holds}, each element through {@code mapper}, as the runtime path
   * converts an {@code each} or a {@code from(step, MAPPER)} giving several. The generated code
   * converts through this a source container a second word converts again through another mapper,
   * so both containers are built alike on both paths. It gives null for null.
   *
   * @param gives the source container's full type
   * @param holds the target property's full type
   * @param read the source property
   * @param written the target property
   * @param mapper the mapper converting one element
   * @return the conversion
   */
  public static Function<Object, Object> elements(
    final Type gives,
    final Type holds,
    final String read,
    final String written,
    final Mapper<?, ?> mapper
  ) {
    return CONVERTERS.computeIfAbsent(List.of(gives, holds, read, written, mapper), __ -> {
      final var converts = DeepMap.eachConverter(mapper, gives, holds, read, written);
      return value -> value == null ? null : converts.apply(value);
    });
  }

  /**
   * The refusal of a null that would have to be written into {@code property}, a primitive of type
   * {@code type}, thrown: the generated code writes it where a null would otherwise take the
   * primitive's default, so a value that converts pays only the test of a local. {@code field}
   * names where the value was read, the source property, or none where a level around it names it.
   *
   * @param property the primitive property, as {@code Item.quantity}
   * @param type the primitive, as {@code int}
   * @param field where the value was read, or null
   * @param <T> what the expression it stands in gives
   * @return nothing; it always throws
   * @throws IllegalArgumentException always, naming the property and where the null was read
   */
  public static <T> T needed(final String property, final String type, final String field) {
    final var refused = ValueRefused.needed(property, type);
    throw field == null ? refused : refused.under(field);
  }

  /**
   * {@code value}, refused where it is null as {@link #needed} refuses it: a value a word or a
   * conversion gives for a primitive property.
   *
   * @param value what is written into the property, or null
   * @param property the primitive property, as {@code Item.quantity}
   * @param type the primitive, as {@code int}
   * @param field where the value was read, or null
   * @param <T> the value's type
   * @return {@code value}, which is not null
   * @throws IllegalArgumentException where {@code value} is null
   */
  public static <T> T present(final T value, final String property, final String type, final String field) {
    return value != null ? value : needed(property, type, field);
  }

  /** Whether {@code type} is an {@code Optional}. */
  private static boolean optional(final Type type) {
    return (
      type == Optional.class ||
      (type instanceof ParameterizedType parameterized && parameterized.getRawType() == Optional.class)
    );
  }

  /**
   * The conversion a change of {@code apply(...).to(...)} writes a sent value of {@code gives} with
   * into held property {@code property}, of {@code holds}: the one {@link #converter} gives, so
   * {@code apply} converts what {@code map} converts and no more, a value that does not convert
   * refused with a {@link RefusedValueException} that names no place and says what the value is
   * not, never repeating it. The change names the property it was sent as. It gives null for null.
   */
  public static Function<Object, Object> applying(final Type gives, final Type holds, final String property) {
    final var converts = converter(gives, holds, property);
    final var reason = CheckWording.reason(wanted(holds));
    return value -> {
      try {
        return converts.apply(value);
      } catch (final IllegalArgumentException | DateTimeException refused) {
        KeptFailures.taken(refused, property);
        throw new RefusedValueException(reason);
      }
    };
  }

  /**
   * Codegen-support seam: the refusal of a change whose step or lambda threw {@code failure}, an
   * {@link IllegalArgumentException} or a {@link DateTimeException}, which stands for a value it
   * could not read: named {@code field}, and worded as {@link #stepReason} words it.
   */
  public static RefusedValueException stepRefused(
    final RuntimeException failure,
    final String field,
    final Class<?> gives
  ) {
    return new RefusedValueException(field, stepReason(failure, field, gives));
  }

  /**
   * Codegen-support seam: what {@code step} gives for {@code value}, a step after the sent property
   * that a generated change calls; one that throws an {@link IllegalArgumentException} or a {@link
   * DateTimeException} has refused the value, a problem at {@code field}, as {@link #stepRefused}
   * words it.
   */
  public static <A, B> B read(
    final A value,
    final Function<? super A, ? extends B> step,
    final String field,
    final Class<?> gives
  ) {
    try {
      return step.apply(value);
    } catch (final IllegalArgumentException | DateTimeException failure) {
      throw stepRefused(failure, field, gives);
    }
  }

  /**
   * The reason of a value refused at {@code field} because a step or a lambda giving a {@code
   * gives} threw {@code failure}: a refusal of telescope's own keeps its words, and any other is
   * worded by what was wanted, never with the failure's message, which repeats the value. Such a
   * failure may also be a bug, as a parse of a missing setting, so it is logged once at {@code
   * DEBUG}, its class and stack without its message.
   */
  public static String stepReason(final RuntimeException failure, final String field, final Class<?> gives) {
    if (failure instanceof ValueRefused refused) return refused.reason();
    final var text =
      failure instanceof IllegalArgumentException ? CheckWording.textRefused(failure.getMessage()) : null;
    if (text != null) return text.reason();
    KeptFailures.taken(failure, field);
    return CheckWording.reason(gives);
  }

  /** The class of the values {@code type} holds: itself, or what its containers hold, innermost. */
  private static Class<?> wanted(final Type type) {
    if (type instanceof ParameterizedType parameterized) {
      final var raw = (Class<?>) parameterized.getRawType();
      final var arguments = parameterized.getActualTypeArguments();
      if (Map.class.isAssignableFrom(raw) && arguments.length == 2) return wanted(arguments[1]);
      if ((Optional.class == raw || Iterable.class.isAssignableFrom(raw)) && arguments.length == 1) {
        return wanted(arguments[0]);
      }
      return raw;
    }
    if (type instanceof GenericArrayType array) return wanted(array.getGenericComponentType());
    if (type instanceof Class<?> raw && raw.isArray()) return wanted(raw.getComponentType());
    return type instanceof Class<?> raw ? raw : Object.class;
  }

  /**
   * As {@link #converter}, for the conversion {@code check} runs: text a built-in conversion cannot
   * read is recorded into the check running on the thread, at its element's position where it is
   * one.
   */
  static Function<Object, Object> checkingConverter(final Type gives, final Type holds, final String property) {
    return CHECKING.computeIfAbsent(List.of(gives, holds, property), __ -> {
      final var converts = DeepMap.valueConverter(gives, holds, property, true);
      return value -> value == null ? null : converts.apply(value);
    });
  }

  private static final Map<List<Object>, Function<Object, Object>> CHECKING = new ConcurrentHashMap<>();

  /**
   * Builds the chain {@code chain} holds, which hands its generated class the functions of its
   * lambda steps; a generated class another one calls directly asks it on its first call.
   */
  public static void build(final Mapper<?, ?> chain) {
    if (chain instanceof MapChain<?, ?> words) words.built();
  }

  /**
   * The failure of the generated class {@code generated} whose chain {@code field} was built and
   * gave it no function for a lambda step: the class was generated from another version of the
   * chain.
   */
  public static IllegalStateException unbuilt(final String generated, final String field) {
    return new IllegalStateException(stale(field));
  }

  /**
   * That the generated code of the mapper {@code field}, as {@code OrderMappers.RECEIPT}, is older
   * than the mapper, and what to do.
   */
  static String stale(final String field) {
    final var dot = field.lastIndexOf('.');
    final var declaring = dot < 0 ? field : field.substring(0, dot);
    return (
      field + ": its generated code is older than the mapper. Compile " + declaring + " again, with a clean build."
    );
  }

  /**
   * The failure of the generated class {@code generated}, which belongs to the chain {@code field},
   * handed the functions of another chain: a defect of telescope.
   */
  public static IllegalStateException handedTwice(final String generated, final String field) {
    return new IllegalStateException(
      generated +
        ": the class generated for " +
        field +
        " was handed the functions of another chain; it takes those of its own field's chain once, and this is a" +
        " defect of telescope"
    );
  }

  /** The parameterized type {@code raw<arguments>}, as the generated code names a full type. */
  public static Type type(final Class<?> raw, final Type... arguments) {
    return ReflectionProps.parameterized(raw, List.of(arguments));
  }
}

package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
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

  /** Whether {@code type} is an {@code Optional}. */
  private static boolean optional(final Type type) {
    return (
      type == Optional.class ||
      (type instanceof ParameterizedType parameterized && parameterized.getRawType() == Optional.class)
    );
  }

  /**
   * Builds the chain {@code chain} holds, which hands its generated class the functions of its
   * lambda steps; a generated class another one calls directly asks it on its first call.
   */
  public static void build(final Mapper<?, ?> chain) {
    if (chain instanceof MapChain<?, ?> words) words.explain();
  }

  /**
   * The failure of the generated class {@code generated} whose chain {@code field} was built and
   * handed it no function for a lambda step: the chain ran on the runtime path instead.
   */
  public static IllegalStateException unbuilt(final String generated, final String field) {
    return new IllegalStateException(
      generated +
        ": the chain " +
        field +
        " was built without handing this class the functions of its lambda steps, so it runs on the runtime" +
        " path, as when the code on the class path was generated from another version of the chain; re-run the" +
        " annotation processor where " +
        field +
        " is compiled"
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

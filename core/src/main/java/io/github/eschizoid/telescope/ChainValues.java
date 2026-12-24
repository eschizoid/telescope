package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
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
      return value -> value == null ? null : converts.apply(value);
    });
  }

  /** The parameterized type {@code raw<arguments>}, as the generated code names a full type. */
  public static Type type(final Class<?> raw, final Type... arguments) {
    return ReflectionProps.parameterized(raw, List.of(arguments));
  }
}

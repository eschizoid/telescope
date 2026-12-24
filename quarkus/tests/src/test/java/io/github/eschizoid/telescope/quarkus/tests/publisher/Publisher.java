package io.github.eschizoid.telescope.quarkus.tests.publisher;

import io.github.eschizoid.telescope.conversion.Mapper;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Singleton;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The extension guide's publisher, which turns an event into its message by the event's class. */
@Singleton
public class Publisher {

  private final Map<Class<?>, Mapper<?, ?>> bySource;

  Publisher(@Any final Instance<Mapper<?, ?>> mappers) {
    bySource = mappers
      .stream()
      .filter(mapper -> Message.class.isAssignableFrom(mapper.targetClass()))
      .collect(Collectors.toMap(Mapper::sourceClass, Function.identity()));
  }

  public Message messageOf(final Object event) {
    final var mapper = bySource.get(event.getClass());
    if (mapper == null) throw new IllegalArgumentException("No message from " + event.getClass().getName());
    return Message.class.cast(forward(mapper, event));
  }

  private static <A> Object forward(final Mapper<A, ?> mapper, final Object event) {
    return mapper.map(mapper.sourceClass().cast(event));
  }
}

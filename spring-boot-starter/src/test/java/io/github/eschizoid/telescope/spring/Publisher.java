package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** The starter guide's publisher, which turns an event into its message by the event's class. */
@Component
class Publisher {

  private final Map<Class<?>, ForwardMapper<?, ?>> bySource;

  Publisher(final List<ForwardMapper<?, ?>> mappers) {
    bySource = mappers
      .stream()
      .filter(mapper -> Message.class.isAssignableFrom(mapper.targetClass()))
      .collect(Collectors.toMap(ForwardMapper::sourceClass, Function.identity()));
  }

  Message messageOf(final Object event) {
    final var mapper = bySource.get(event.getClass());
    if (mapper == null) throw new IllegalArgumentException("No message from " + event.getClass().getName());
    return Message.class.cast(forward(mapper, event));
  }

  private static <A> Object forward(final ForwardMapper<A, ?> mapper, final Object event) {
    return mapper.forward(mapper.sourceClass().cast(event));
  }
}

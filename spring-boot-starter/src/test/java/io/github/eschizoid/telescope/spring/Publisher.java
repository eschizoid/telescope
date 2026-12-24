package io.github.eschizoid.telescope.spring;

import io.github.eschizoid.telescope.conversion.ForwardMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** The starter guide's publisher, which finds the mapper of an event by the event's class. */
@Component
class Publisher {

  private final Map<Class<?>, ForwardMapper<?, ?>> bySource;

  Publisher(final List<ForwardMapper<?, ?>> mappers) {
    bySource = mappers.stream().collect(Collectors.toMap(ForwardMapper::sourceClass, Function.identity()));
  }

  Object wireOf(final Object event) {
    final var mapper = bySource.get(event.getClass());
    if (mapper == null) throw new IllegalArgumentException("No mapper from " + event.getClass().getName());
    return forward(mapper, event);
  }

  private static <A> Object forward(final ForwardMapper<A, ?> mapper, final Object event) {
    return mapper.forward(mapper.sourceClass().cast(event));
  }
}

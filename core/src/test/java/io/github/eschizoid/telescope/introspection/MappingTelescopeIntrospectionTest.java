package io.github.eschizoid.telescope.introspection;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.Telescope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract tests for {@code explain()} / {@code trace()} on a declarative conversion: the mapper
 * reports the field {@link OpticNode.Row rows} and renders their values.
 */
class MappingTelescopeIntrospectionTest {

  record Source(String name, String city) {}

  record Target(String name, String city) {}

  @Test
  @DisplayName("a path of one conversion (empty trail) traces the executed output, not the input")
  void isoBackedTraceShowsExecutedOutput() {
    final Telescope<String, Integer> number = Telescope.of(String.class).as(Integer::parseInt, Object::toString);
    // Empty trail: trace must render the converted focus (42), not the raw input ("42" quoted).
    assertEquals("42", number.trace("42").toString());
  }
}

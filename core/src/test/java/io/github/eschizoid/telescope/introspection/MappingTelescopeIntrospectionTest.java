package io.github.eschizoid.telescope.introspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.introspection.OpticNode.Mapped;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract tests for {@code explain()} / {@code trace()} on a declarative conversion: the {@code
 * TwoWayMapper} reports the field {@link OpticNode.Row rows} and renders their values, and the
 * {@code Telescope} it hands out through {@code asTelescope()}, like any iso-backed telescope,
 * traces the value it produces.
 */
class MappingTelescopeIntrospectionTest {

  record Source(String name, String city) {}

  record Target(String name, String city) {}

  @Test
  @DisplayName("mapper(...).explain() surfaces the same-name field rows")
  void mapperExplainSurfacesRows() {
    final var report = Telescope.mapper(Source.class, Target.class).explain();
    assertTrue(report.mapped().contains(new Mapped("name", "name")), report::toString);
    assertTrue(report.mapped().contains(new Mapped("city", "city")), report::toString);
    assertTrue(report.skipped().isEmpty(), report::toString);
  }

  @Test
  @DisplayName("mapper(...).trace(input) renders the value column — source value → target value per row")
  void mapperTraceRendersValues() {
    final var trace = Telescope.mapper(Source.class, Target.class).trace(new Source("Ada", "Paris"));
    final var text = trace.toString();
    assertTrue(text.contains("name") && text.contains("\"Ada\""), text);
    assertTrue(text.contains("city") && text.contains("\"Paris\""), text);
    assertTrue(text.contains("→"), text);
  }

  @Test
  @DisplayName("a path of one conversion (empty trail) traces the executed output, not the input")
  void isoBackedTraceShowsExecutedOutput() {
    final Telescope<String, Integer> number = Telescope.of(String.class).as(Integer::parseInt, Object::toString);
    // Empty trail: trace must render the converted focus (42), not the raw input ("42" quoted).
    assertEquals("42", number.trace("42").toString());
  }

  @Test
  @DisplayName("a mapper's asTelescope() traces the converted value")
  void asTelescopeTraceShowsTheConvertedValue() {
    final var trace = Telescope.mapper(Source.class, Target.class).asTelescope().trace(new Source("Ada", "Paris"));
    assertEquals("Target[name=Ada, city=Paris]", trace.toString());
  }
}

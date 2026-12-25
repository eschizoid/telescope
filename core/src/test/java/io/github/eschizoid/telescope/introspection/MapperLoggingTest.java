package io.github.eschizoid.telescope.introspection;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Contract tests for the {@code System.Logger} logging: a mapper logs what {@code explain()} says
 * once at DEBUG, and no level logs the values a conversion is given, which only a trace someone
 * asks for shows. Captured through the default JUL-backed {@code System.Logger} (DEBUG maps to JUL
 * {@code FINE}, TRACE to {@code FINER}).
 */
class MapperLoggingTest {

  record Source(String name, String city) {}

  record Target(String name, String city) {}

  interface Chains {
    Mapper<Source, Target> COPY = map(Source.class).to(Target.class);
  }

  private static final String LOGGER = "io.github.eschizoid.telescope.mapper.Source.Target";

  // Attach a capturing JUL handler at the given level for the duration of `body`, then restore.
  private static List<LogRecord> capture(final Level level, final Runnable body) {
    return capture(LOGGER, level, body);
  }

  // Same, on an explicit logger name, for mappers of other pairs.
  private static List<LogRecord> capture(final String loggerName, final Level level, final Runnable body) {
    final var jul = Logger.getLogger(loggerName);
    final var priorLevel = jul.getLevel();
    final var priorParent = jul.getUseParentHandlers();
    final var records = new ArrayList<LogRecord>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        records.add(record);
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    jul.setLevel(level);
    // Isolate: don't let records propagate to the root logger's handlers (keeps CI logs quiet).
    jul.setUseParentHandlers(false);
    jul.addHandler(handler);
    try {
      body.run();
    } finally {
      jul.removeHandler(handler);
      jul.setLevel(priorLevel);
      jul.setUseParentHandlers(priorParent);
    }
    return records;
  }

  private static boolean any(final List<LogRecord> records, final String needle) {
    return records.stream().anyMatch(r -> String.valueOf(r.getMessage()).contains(needle));
  }

  @Test
  @DisplayName("a chain logs what explain() says once, at DEBUG, when it is first used, and never a value")
  void chainLogsItsExplanationOnce() {
    final var records = capture(Level.ALL, () -> {
      Chains.COPY.map(new Source("Ada", "Paris"));
      Chains.COPY.map(new Source("Grace", "London"));
    });
    assertEquals(1, records.size(), () -> "expected one explanation; got " + messages(records));
    assertEquals(Level.FINE, records.getFirst().getLevel(), "the explanation is logged at DEBUG (JUL FINE)");
    assertEquals(Chains.COPY.explain().toString(), records.getFirst().getMessage());
    assertFalse(any(records, "Ada"), () -> "no level logs a value; got " + messages(records));
  }

  @Test
  @DisplayName("a two-way mapper logs its structure once at construction, and no level logs a value")
  void twoWayMapperLogsNoValues() {
    final var records = capture(Level.ALL, () -> {
      final var mapper = Telescope.mapper(Source.class, Target.class);
      mapper.forward(new Source("Ada", "Paris"));
    });
    assertEquals(1, records.size(), () -> "expected only the construction explain; got " + messages(records));
    assertEquals(Level.FINE, records.getFirst().getLevel(), "the construction log is at DEBUG (JUL FINE)");
    assertTrue(any(records, "Mapped:"), () -> "expected the explain structure; got " + messages(records));
    assertFalse(any(records, "Ada"), () -> "no level logs a value; got " + messages(records));
  }

  @Test
  @DisplayName("a one-way mapper of the older factories logs nothing at any level")
  void olderOneWayMapperLogsNothing() {
    final var records = capture(Level.ALL, () -> {
      final var mapper = Telescope.mapperForward(Source.class, Target.class);
      mapper.map(new Source("Ada", "Paris"));
    });
    assertTrue(records.isEmpty(), () -> "expected nothing; got " + messages(records));
  }

  @Test
  @DisplayName("a composed mapper, which has no trail, logs nothing even with the level fully on")
  void silentForTrailLessShellEvenAtTrace() {
    // A composed mapper has an empty explain trail, so the !isEmpty() guard keeps it silent at
    // every level, building and mapping alike, even at ALL. Its parts are built before the capture,
    // since each logs its own structure, and the composition reads through them without calling
    // their map.
    final var first = Telescope.mapperForward(Source.class, Target.class);
    final var second = Telescope.mapperForward(Target.class, Target.class);
    final var records = capture("io.github.eschizoid.telescope.mapper.Source.Target", Level.ALL, () ->
      first.andThen(second).map(new Source("Ada", "Paris"))
    );
    assertTrue(records.isEmpty(), () -> "a trail-less shell must stay silent even at ALL; got " + messages(records));
  }

  record Fragile(Boom value) {}

  // A value whose toString() throws an Error: no log level may call it, so a conversion with every
  // level on never meets it.
  static final class Boom {

    @Override
    public String toString() {
      throw new AssertionError("toString blew up");
    }
  }

  @Test
  @DisplayName("with every level on, a conversion never calls a value's toString()")
  void noLevelReadsAValue() {
    final var value = new Boom();
    capture("io.github.eschizoid.telescope.mapper.Fragile.Fragile", Level.ALL, () -> {
      final var mapper = Telescope.mapperForward(Fragile.class, Fragile.class);
      final var out = assertDoesNotThrow(() -> mapper.map(new Fragile(value)), "logging must never read a value");
      assertEquals(value, out.value(), "the conversion still copies the field through unchanged");
    });
  }

  private static List<String> messages(final List<LogRecord> records) {
    return records.stream().map(LogRecord::getMessage).toList();
  }
}

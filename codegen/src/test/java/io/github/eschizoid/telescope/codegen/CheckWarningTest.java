package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@code check} of a {@code mapStrict} chain with a lambda warns that what the lambda reads is not
 * checked only where no generated code checked it: once for a chain on the runtime path, never for
 * one whose code the processor generated, though {@code check} builds its conversion on the runtime
 * engine.
 */
class CheckWarningTest {

  private static final String MAPPERS = """
    package cw;
    import static io.github.eschizoid.telescope.Telescope.mapStrict;
    import io.github.eschizoid.telescope.conversion.Mapper;
    public interface Mappers {
      Mapper<Row, Person> PERSON = mapStrict(Row.class).to(Person.class)
        .set(Person::name).from(row -> row.first() + " " + row.last());
    }
    """;

  private static final String RUN = """
    package cw;
    public final class Run {
      public static String run() {
        final var row = new Row("Ada", "Lovelace");
        Mappers.PERSON.map(row);
        Mappers.PERSON.check(row);
        return String.valueOf(Mappers.PERSON.check(row));
      }
    }
    """;

  @Test
  @DisplayName("check warns of unseen lambda reads once on the runtime path, and never where code was generated")
  void warnsOnlyWithoutGeneratedCode() {
    final var columns = new ApplyColumns(
      ProcessorHarness.source("cw.Row", "package cw;\npublic record Row(String first, String last) {}\n"),
      ProcessorHarness.source("cw.Person", "package cw;\npublic record Person(String name) {}\n"),
      ProcessorHarness.source("cw.Mappers", MAPPERS),
      ProcessorHarness.source("cw.Run", RUN)
    );
    final var unseen = "Mappers.PERSON: without telescope-codegen, what a lambda reads is not known";
    assertEquals(List.of(), warnings(columns.generated), "generated code");
    final var runtime = warnings(columns.runtime)
      .stream()
      .filter(w -> w.contains("what a lambda reads"))
      .toList();
    assertEquals(1, runtime.size(), runtime::toString);
    assertTrue(runtime.getFirst().startsWith(unseen), runtime::toString);
  }

  /** The warnings telescope logs while {@code cw.Run.run} runs in {@code column}. */
  private static List<String> warnings(final ClassLoader column) {
    final var logged = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord logRecord) {
        if (logRecord.getLevel().intValue() >= Level.WARNING.intValue()) logged.add(logRecord.getMessage());
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    final var root = Logger.getLogger("");
    root.addHandler(handler);
    try {
      ApplyColumns.run(column, "cw.Run", "run");
    } finally {
      root.removeHandler(handler);
    }
    return logged;
  }
}

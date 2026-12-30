package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A lambda as a step of {@code from}, on both paths: Java checks what it gives against the
 * property, the generated mapper calls the function the chain holds, and a step that fails says
 * where, in the mapper and the property, without changing what the failure is.
 */
class FromLambdaTest {

  private static final String HEAD = """
    package lam;

    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import java.time.*;
    import java.util.*;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("lam." + name, HEAD + text);
  }

  /** The clinic's classes, and {@code mappers} as the body of the interface {@code Clinic}. */
  private static JavaFileObject[] clinic(final String mappers) {
    return new JavaFileObject[] {
      source("Patient", "public record Patient(String name) {}\n"),
      source(
        "Appointment",
        "public record Appointment(Instant startsAt, ZoneId clinicZone, Patient patient, List<String> prep) {}\n"
      ),
      source(
        "CalendarEvent",
        "public record CalendarEvent(ZonedDateTime start, String title, String description) {}\n"
      ),
      source(
        "Texts",
        """
        public final class Texts {
          public static String bullets(final List<String> prep) {
            return prep == null || prep.isEmpty() ? null : "- " + String.join("; - ", prep);
          }

          public static String nothing() {
            throw new IllegalStateException("no text today");
          }
        }
        """
      ),
      source(
        "Rooms",
        "public final class Rooms { public String room(final Appointment a) { throw new IllegalArgumentException(\"no room\"); } }\n"
      ),
      source(
        "Clinic",
        "public interface Clinic {\n" +
          mappers +
          """

            static String run(final Mapper<Appointment, CalendarEvent> mapper, final Appointment a) {
              try {
                return String.valueOf(mapper.map(a));
              } catch (RuntimeException e) {
                final var places = new ArrayList<String>();
                for (final var s : e.getSuppressed()) places.add(s.getClass().getSimpleName() + ": " + s.getMessage());
                return e.getClass().getSimpleName() + ": " + e.getMessage() + " " + places;
              }
            }

            static Appointment at(final Instant startsAt, final Patient patient, final List<String> prep) {
              return new Appointment(startsAt, ZoneId.of("Europe/Berlin"), patient, prep);
            }
          }
          """
      ),
    };
  }

  private static final String EVENT = """
      Mapper<Appointment, CalendarEvent> EVENT = map(Appointment.class).to(CalendarEvent.class)
        .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
        .set(CalendarEvent::title).from(Appointment::patient, Patient::name, String::trim)
        .set(CalendarEvent::description).from(a -> Texts.bullets(a.prep())).orElse("Nothing to prepare.");

      static String full() {
        return run(EVENT, at(Instant.parse("2026-12-24T09:00:00Z"), new Patient("  Ada "), List.of("fast", "water")));
      }

      static String nothingSent() {
        return run(EVENT, at(Instant.parse("2026-12-24T09:00:00Z"), null, List.of()));
      }

      static String failsInside() {
        return run(EVENT, at(null, new Patient("Ada"), null));
      }
    """;

  @Test
  @DisplayName("lambdas fill the properties Java checked them against, on both paths, the generated one calling them")
  void lambdasFill() {
    final var columns = new ApplyColumns(clinic(EVENT));
    assertTrue(columns.processed.generated().containsKey("lam.Clinic_EVENT"));
    for (final var column : List.of(columns.runtime, columns.generated)) {
      assertEquals(
        "CalendarEvent[start=2026-12-24T10:00+01:00[Europe/Berlin], title=Ada, description=- fast; - water]",
        ApplyColumns.run(column, "lam.Clinic", "full")
      );
      assertEquals(
        "CalendarEvent[start=2026-12-24T10:00+01:00[Europe/Berlin], title=null, description=Nothing to prepare.]",
        ApplyColumns.run(column, "lam.Clinic", "nothingSent")
      );
    }
  }

  @Test
  @DisplayName(
    "a failure inside a lambda keeps its type and message, and says the mapper and the property, on both paths"
  )
  void failureSaysWhere() {
    final var columns = new ApplyColumns(clinic(EVENT));
    final var expected =
      "NullPointerException: Cannot invoke \"java.time.Instant.atZone(java.time.ZoneId)\" because the return value" +
      " of \"lam.Appointment.startsAt()\" is null [MappedAt: in Clinic.EVENT, set(CalendarEvent::start)]";
    assertEquals(expected, ApplyColumns.run(columns.runtime, "lam.Clinic", "failsInside"));
    assertEquals(expected, ApplyColumns.run(columns.generated, "lam.Clinic", "failsInside"));
  }

  @Test
  @DisplayName("a step of from, a fromService and an orElse that fail say where too, on both paths")
  void everyStepSaysWhere() {
    final var columns = new ApplyColumns(
      clinic(
        """
          Mapper<Appointment, CalendarEvent> ROOM = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).fromService(Rooms::room)
            .set(CalendarEvent::description).from(a -> Texts.bullets(a.prep())).orElse(Texts::nothing);

          static String room() {
            return run(ROOM.with(new Rooms()), at(Instant.EPOCH, new Patient("Ada"), List.of("fast")));
          }

          Mapper<Appointment, CalendarEvent> TEXT = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).from(Appointment::patient, Patient::name)
            .set(CalendarEvent::description).from(a -> Texts.bullets(a.prep())).orElse(Texts::nothing);

          static String text() {
            return run(TEXT, at(Instant.EPOCH, new Patient("Ada"), List.of()));
          }
        """
      )
    );
    for (final var column : List.of(columns.runtime, columns.generated)) {
      assertEquals(
        "IllegalArgumentException: no room [MappedAt: in Clinic.ROOM, set(CalendarEvent::title)]",
        ApplyColumns.run(column, "lam.Clinic", "room")
      );
      assertEquals(
        "IllegalStateException: no text today [MappedAt: in Clinic.TEXT, set(CalendarEvent::description)]",
        ApplyColumns.run(column, "lam.Clinic", "text")
      );
    }
  }

  @Test
  @DisplayName("a lambda giving what the property cannot hold does not compile, element types included")
  void wrongTypeDoesNotCompile() {
    for (final var words : List.of(
      ".set(CalendarEvent::title).from(a -> a.prep())",
      ".set(CalendarEvent::start).from(a -> a.startsAt())"
    )) {
      final var plain = ProcessorHarness.compileFully(
        List.of(),
        List.of(),
        clinic(
          "  Mapper<Appointment, CalendarEvent> BAD = map(Appointment.class).to(CalendarEvent.class)" + words + ";\n"
        )
      );
      assertFalse(plain.success(), words);
    }
  }

  /**
   * The processor's errors for {@code mappers}, its continuation lines as the runtime path writes
   * them.
   */
  private static List<String> refusals(final String mappers) {
    final var compiled = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), clinic(mappers));
    final var errors = new ArrayList<String>();
    for (final var d : compiled.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.ERROR) errors.add(d.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    }
    return errors;
  }

  @Test
  @DisplayName("a lambda whose parameter is typed, which Java checks against nothing, is refused alike on both paths")
  void typedParameterRefused() {
    final var mapper = """
        Mapper<Appointment, CalendarEvent> TYPED = map(Appointment.class).to(CalendarEvent.class)
          .set(CalendarEvent::start).from((Appointment a) -> a.patient())
          .set(CalendarEvent::title).to("t").set(CalendarEvent::description).to("d");

        static String typed() {
          return run(TYPED, at(Instant.EPOCH, new Patient("Ada"), List.of()));
        }
      """;
    final var refusal =
      "Clinic.TYPED cannot read the lambda for start: its parameter has a type\n" +
      "\n" +
      "    .set(CalendarEvent::start).from(...)\n" +
      "\n" +
      "    Write  .set(CalendarEvent::start).from(a -> …)  the parameter without its type";
    assertEquals(List.of(refusal), refusals(mapper));
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), clinic(mapper));
    assertTrue(plain.success(), plain::errorMessages);
    assertEquals(
      "IllegalStateException: " + refusal + " []",
      ApplyColumns.run(ApplyColumns.loader(plain), "lam.Clinic", "typed")
    );
  }

  @Test
  @DisplayName("a lambda with a block body stops the build, asking for a method")
  void blockBodyRefused() {
    assertEquals(
      List.of(
        "Clinic.BLOCK cannot read the lambda for title: it has a block body\n" +
          "\n" +
          "    .set(CalendarEvent::title).from(a -> { ... })\n" +
          "\n" +
          "    Write  .set(CalendarEvent::title).from(…)  a method of yours holding the body, taking an Appointment"
      ),
      refusals(
        """
          Mapper<Appointment, CalendarEvent> BLOCK = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).from(a -> { final var name = a.patient().name(); return name.trim(); })
            .set(CalendarEvent::description).to("d");
        """
      )
    );
  }

  @Test
  @DisplayName("a chain no field holds as its value takes no generated class, so the field's own keeps its lambdas")
  void generatedClassBelongsToItsField() {
    final var columns = new ApplyColumns(
      clinic(
        """
          Mapper<Appointment, CalendarEvent> OWN = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).from(a -> "own").set(CalendarEvent::description).to("d");

          List<Mapper<Appointment, CalendarEvent>> HELD = List.of(
            map(Appointment.class).to(CalendarEvent.class)
              .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
              .set(CalendarEvent::title).from(a -> "held").set(CalendarEvent::description).to("d")
          );

          java.util.function.Function<Appointment, CalendarEvent> TYPED_AS_FUNCTION = map(Appointment.class)
            .to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).from(a -> "function").set(CalendarEvent::description).to("d");

          static String turns() {
            final var a = at(Instant.EPOCH, new Patient("Ada"), List.of());
            final var out = new StringBuilder();
            for (var i = 0; i < 2; i++) {
              out.append(OWN.map(a).title()).append(' ').append(HELD.getFirst().map(a).title()).append(' ')
                .append(TYPED_AS_FUNCTION.apply(a).title()).append(' ');
            }
            return out.toString().strip();
          }
        """
      )
    );
    final var expected = "own held function own held function";
    assertEquals(expected, ApplyColumns.run(columns.generated, "lam.Clinic", "turns"));
    assertEquals(expected, ApplyColumns.run(columns.runtime, "lam.Clinic", "turns"));
  }

  @Test
  @DisplayName("one exception thrown again and again carries each place once, on both paths")
  void placesAreBounded() {
    final var columns = new ApplyColumns(
      clinic(
        """
          RuntimeException SHARED = new IllegalStateException("shared");

          static String fail(final Appointment a) {
            throw SHARED;
          }

          Mapper<Appointment, CalendarEvent> ONE = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).from(Clinic::fail).set(CalendarEvent::description).to("d");

          Mapper<Appointment, CalendarEvent> TWO = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).to("t").set(CalendarEvent::description).from(Clinic::fail);

          static String often() {
            final var a = at(Instant.EPOCH, new Patient("Ada"), List.of());
            for (var i = 0; i < 1000; i++) {
              run(ONE, a);
              run(TWO, a);
            }
            return SHARED.getSuppressed().length + " " + run(ONE, a);
          }
        """
      )
    );
    final var expected =
      "2 IllegalStateException: shared [MappedAt: in Clinic.ONE, set(CalendarEvent::title), MappedAt: in" +
      " Clinic.TWO, set(CalendarEvent::description)]";
    assertEquals(expected, ApplyColumns.run(columns.generated, "lam.Clinic", "often"));
    assertEquals(expected, ApplyColumns.run(columns.runtime, "lam.Clinic", "often"));
  }

  @Test
  @DisplayName("a lambda in parentheses is a lambda, on both paths")
  void parentheses() {
    final var columns = new ApplyColumns(
      clinic(
        """
          Mapper<Appointment, CalendarEvent> PAREN = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from((a -> a.startsAt().atZone(a.clinicZone())))
            .set(CalendarEvent::title).to("t").set(CalendarEvent::description).to("d");

          static String paren() {
            return run(PAREN, at(Instant.EPOCH, new Patient("Ada"), List.of()));
          }
        """
      )
    );
    final var expected = "CalendarEvent[start=1970-01-01T01:00+01:00[Europe/Berlin], title=t, description=d]";
    assertEquals(expected, ApplyColumns.run(columns.generated, "lam.Clinic", "paren"));
    assertEquals(expected, ApplyColumns.run(columns.runtime, "lam.Clinic", "paren"));
  }

  @Test
  @DisplayName("a from is one lambda or method references: a lambda among steps is refused, showing the line as steps")
  void lambdaAmongStepsRefused() {
    final var mapper = """
        Mapper<Appointment, CalendarEvent> MIXED = map(Appointment.class).to(CalendarEvent.class)
          .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
          .set(CalendarEvent::title).from(Appointment::patient, p -> p.name().trim())
          .set(CalendarEvent::description).to("d");

        static String mixed() {
          return run(MIXED, at(Instant.EPOCH, new Patient("Ada"), List.of()));
        }
      """;
    assertEquals(
      List.of(
        "Clinic.MIXED cannot read from(...) for title: a lambda stands alone in from(...), and here other steps stand beside it\n" +
          "\n" +
          "    Write  .set(CalendarEvent::title).from(Appointment::patient, Patient::name, String::trim)  method references, which skip a null\n" +
          "    or     .set(CalendarEvent::title).from(a -> …)                                             one lambda that takes an Appointment"
      ),
      refusals(mapper)
    );
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), clinic(mapper));
    assertTrue(plain.success(), plain::errorMessages);
    assertEquals(
      "IllegalStateException: Clinic.MIXED cannot read from(...) for title: a lambda stands alone in from(...), and here other steps stand beside it\n" +
        "\n" +
        "    Write  .set(CalendarEvent::title).from(a -> …)  one lambda that takes an Appointment []",
      ApplyColumns.run(ApplyColumns.loader(plain), "lam.Clinic", "mixed")
    );
    assertEquals(
      List.of(
        "Clinic.AMBIGUOUS cannot read from(...) for title: a lambda stands alone in from(...), and here other steps stand beside it\n" +
          "\n" +
          "    Write  .set(CalendarEvent::title).from(a -> …)  one lambda that takes an Appointment"
      ),
      refusals(
        """
          Mapper<Appointment, CalendarEvent> AMBIGUOUS = map(Appointment.class).to(CalendarEvent.class)
            .set(CalendarEvent::start).from(a -> a.startsAt().atZone(a.clinicZone()))
            .set(CalendarEvent::title).from(a -> a.patient().name().toUpperCase(), String::trim)
            .set(CalendarEvent::description).to("d");
        """
      )
    );
  }
}

package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What an {@code ignoring} may name, decided once for a mapper that reads everything and an {@code
 * apply} chain alike: a property of a class the source reaches, read by no word, named once.
 */
class IgnoringRulesTest {

  private static final IgnoringRules<Type> RULES = new IgnoringRules<>(new ReflectionProps());

  record Clinician(String name, String specialty) {}

  record Patient(String name, String mrn, Optional<Clinician> doctor) {}

  record Visit(String id, Patient patient, List<Clinician> team, String captchaToken) {}

  record Elsewhere(String code) {}

  private static IgnoringRules.Named<Type> named(final Class<?> owner, final String property) {
    return new IgnoringRules.Named<>(owner, property, owner.getSimpleName() + "::" + property);
  }

  @Test
  @DisplayName("a property of the source or of any class it reaches, read by no word, may be named")
  void namesWhatItMay() {
    assertNull(
      RULES.refusal(
        "M.VISIT",
        Visit.class,
        List.of(named(Visit.class, "captchaToken"), named(Patient.class, "mrn"), named(Clinician.class, "specialty")),
        List.of(new IgnoringRules.Read<>(Visit.class, "id", "set(Shown::id).from(Visit::id)"))
      )
    );
  }

  @Test
  @DisplayName("the classes a source reaches are its own and those its properties hold, in lists and Optionals too")
  void reachesThroughContainers() {
    assertEquals(
      Set.of(Visit.class.getTypeName(), Patient.class.getTypeName(), Clinician.class.getTypeName(), "java.lang.String"),
      RULES.reached(Visit.class)
    );
  }

  @Test
  @DisplayName(
    "a property that does not exist, a class the source does not reach, one named twice and one read are refused"
  )
  void refusesTheThreeMistakes() {
    assertEquals(
      "M.VISIT cannot ignore Patient.ssn: it is no property of Patient\n" +
        "\n" +
        "  WRITE  .ignoring(Patient::…)\n" +
        "         a record component or a getter",
      RULES.refusal("M.VISIT", Visit.class, List.of(named(Patient.class, "ssn")), List.of())
    );
    assertEquals(
      "M.VISIT cannot ignore Elsewhere.code: Visit does not reach Elsewhere\n" +
        "\n" +
        "  WRITE  .ignoring(Visit::…)\n" +
        "         a property of Visit or of a class it holds",
      RULES.refusal("M.VISIT", Visit.class, List.of(named(Elsewhere.class, "code")), List.of())
    );
    assertEquals(
      "M.VISIT cannot ignore Patient.mrn: ignoring(...) names Patient::mrn twice\n" +
        "\n" +
        "    Write  one of the two",
      RULES.refusal(
        "M.VISIT",
        Visit.class,
        List.of(named(Patient.class, "mrn"), named(Patient.class, "mrn")),
        List.of()
      )
    );
    assertEquals(
      "M.VISIT cannot ignore Visit.id: set(Shown::id).from(Visit::id) reads it\n" +
        "\n" +
        "    Write  take Visit::id out of ignoring(...)\n" +
        "    or     take it out of set(Shown::id).from(Visit::id)",
      RULES.refusal(
        "M.VISIT",
        Visit.class,
        List.of(named(Visit.class, "id")),
        List.of(new IgnoringRules.Read<>(Visit.class, "id", "set(Shown::id).from(Visit::id)"))
      )
    );
  }
}

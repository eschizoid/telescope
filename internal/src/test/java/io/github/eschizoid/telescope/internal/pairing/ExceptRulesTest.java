package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What an {@code except} may name, decided once for a mapper that reads everything and an {@code
 * apply} chain alike: a property of a class the source reaches, read by no word, named once.
 */
class ExceptRulesTest {

  private static final ExceptRules<Type> RULES = new ExceptRules<>(new ReflectionProps());

  record Clinician(String name, String specialty) {}

  record Patient(String name, String mrn, Optional<Clinician> doctor) {}

  record Visit(String id, Patient patient, List<Clinician> team, String captchaToken) {}

  record Elsewhere(String code) {}

  private static ExceptRules.Named<Type> named(final Class<?> owner, final String property) {
    return new ExceptRules.Named<>(owner, property, owner.getSimpleName() + "::" + property);
  }

  @Test
  @DisplayName("a property of the source or of any class it reaches, read by no word, may be named")
  void namesWhatItMay() {
    assertNull(
      RULES.refusal(
        "M.VISIT",
        Visit.class,
        List.of(named(Visit.class, "captchaToken"), named(Patient.class, "mrn"), named(Clinician.class, "specialty")),
        List.of(new ExceptRules.Read<>(Visit.class, "id", "set(Shown::id).from(Visit::id)"))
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
    assertEquals(
      Map.of(
        Visit.class.getTypeName(),
        List.of("id", "patient", "team", "captchaToken"),
        Patient.class.getTypeName(),
        List.of("name", "mrn", "doctor"),
        Clinician.class.getTypeName(),
        List.of("name", "specialty")
      ),
      RULES.everyProperty(Visit.class)
    );
  }

  @Test
  @DisplayName(
    "a property that does not exist, a class the source does not reach, one named twice and one read are refused"
  )
  void refusesTheThreeMistakes() {
    assertEquals(
      "M.VISIT: except(Patient::ssn) names no property of Patient\n  Name a property of Patient: a record" +
        " component, or a getter",
      RULES.refusal("M.VISIT", Visit.class, List.of(named(Patient.class, "ssn")), List.of())
    );
    assertEquals(
      "M.VISIT: except(Elsewhere::code) names a property of Elsewhere, a class Visit does not reach through its" +
        " properties\n  Name a property of Visit, or of a class one of its properties holds",
      RULES.refusal("M.VISIT", Visit.class, List.of(named(Elsewhere.class, "code")), List.of())
    );
    assertEquals(
      "M.VISIT: except names Patient::mrn twice\n  Name it once",
      RULES.refusal(
        "M.VISIT",
        Visit.class,
        List.of(named(Patient.class, "mrn"), named(Patient.class, "mrn")),
        List.of()
      )
    );
    assertEquals(
      "M.VISIT: except(Visit::id) names a property the mapper reads, at set(Shown::id).from(Visit::id)\n  Take it" +
        " out of except, or out of that word",
      RULES.refusal(
        "M.VISIT",
        Visit.class,
        List.of(named(Visit.class, "id")),
        List.of(new ExceptRules.Read<>(Visit.class, "id", "set(Shown::id).from(Visit::id)"))
      )
    );
  }
}

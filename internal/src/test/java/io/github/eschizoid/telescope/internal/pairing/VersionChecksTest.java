package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins the one decision every path takes for a version an edit sends: which source types are
 * compared with the held version, which are refused and in which words, when a sent version lets
 * the edit through, and the words of a stale edit's refusal.
 */
class VersionChecksTest {

  private static final VersionChecks.Names NAMES = new VersionChecks.Names(
    "OrderLine",
    "version",
    "LineChanges",
    "version"
  );

  @Test
  @DisplayName("a source of the version's type, boxed, is checked")
  void theBoxedTypeIsChecked() {
    assertNull(VersionChecks.refusal(NAMES, "java.lang.Long", false, "java.lang.Long"));
    assertNull(VersionChecks.refusal(NAMES, "java.time.Instant", false, "java.time.Instant"));
  }

  @Test
  @DisplayName("a primitive is refused naming it, for each primitive a version can be")
  void aPrimitiveIsRefused() {
    final var primitives = Map.of(
      "java.lang.Long",
      "a long",
      "java.lang.Integer",
      "an int",
      "java.lang.Short",
      "a short",
      "java.lang.Byte",
      "a byte",
      "java.lang.Character",
      "a char",
      "java.lang.Boolean",
      "a boolean",
      "java.lang.Float",
      "a float",
      "java.lang.Double",
      "a double"
    );
    for (final var primitive : primitives.entrySet()) {
      final var boxed = primitive.getKey().substring("java.lang.".length());
      assertEquals(
        "LineChanges.version is checked against OrderLine.version, the version the persistence provider increments, and " +
          primitive.getValue() +
          " is always sent, so an edit that sends no version would be refused as stale. Send it as " +
          (boxed.equals("Integer") ? "an " : "a ") +
          boxed +
          ", so an absent version is null, or drop it.",
        VersionChecks.refusal(NAMES, primitive.getKey(), true, primitive.getKey())
      );
    }
  }

  @Test
  @DisplayName("a source of another type is refused naming both, before whether it is primitive")
  void anotherTypeIsRefused() {
    final var refusal =
      "LineChanges.version is checked against OrderLine.version, the version the persistence provider increments, so" +
      " it is sent as a Long, and it is an Integer. Send it as a Long, or drop it.";
    assertEquals(refusal, VersionChecks.refusal(NAMES, "java.lang.Integer", false, "java.lang.Long"));
    assertEquals(refusal, VersionChecks.refusal(NAMES, "java.lang.Integer", true, "java.lang.Long"));
  }

  @Test
  @DisplayName("a version whose type the target leaves a type variable is refused, whatever the source sends")
  void anUnresolvedVersionIsRefused() {
    assertEquals(
      "LineChanges.version is checked against OrderLine.version, the version the persistence provider increments," +
        " whose type OrderLine leaves a type variable, so the two cannot be compared. Give the type variable a type" +
        " argument in OrderLine's superclass, or drop it.",
      VersionChecks.refusal(NAMES, "java.lang.Long", false, null)
    );
  }

  @Test
  @DisplayName("a version with no getter, and a row writing one, are refused in their own words")
  void noGetterAndRowsAreRefused() {
    assertEquals(
      "LineChanges.version is checked against OrderLine.version, the version the persistence provider increments," +
        " and OrderLine has no getter for it, so an edit cannot read the version an entity holds. Add a getter, or" +
        " drop it.",
      VersionChecks.noGetter(NAMES)
    );
    assertEquals(
      "OrderLine.version is the version the persistence provider writes; send it as 'version' to check it against" +
        " the held one, or drop the row.",
      VersionChecks.writtenByRow("OrderLine", "version")
    );
  }

  @Test
  @DisplayName("an edit proceeds where it sends no version or the one held, and not where it sends another")
  void whenAnEditProceeds() {
    assertTrue(VersionChecks.current(4L, null));
    assertTrue(VersionChecks.current(null, null));
    assertTrue(VersionChecks.current(4L, 4L));
    assertFalse(VersionChecks.current(4L, 3L));
    assertFalse(VersionChecks.current(null, 3L), "an entity that holds no version holds none the edit sent");
  }

  @Test
  @DisplayName("a stale edit's refusal names the entity, its identifier where known, and both versions")
  void staleEditsAreNamed() {
    assertEquals(
      "OrderLine 42 has changed since the edit read it: OrderLine.version is 4, and the edit sends 3. Read it again" +
        " and resend the edit.",
      PairingMessages.staleVersion("OrderLine", "42", "version", 4L, 3L)
    );
    assertEquals(
      "OrderLine has changed since the edit read it: OrderLine.version is 4, and the edit sends 3. Read it again and" +
        " resend the edit.",
      PairingMessages.staleVersion("OrderLine", null, "version", 4L, 3L)
    );
  }
}

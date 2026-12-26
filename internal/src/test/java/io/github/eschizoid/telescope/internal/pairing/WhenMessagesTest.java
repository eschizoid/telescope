package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The words both paths refuse a {@code when(...)} row in, and fail it with. The runtime mapper and
 * the generated bridge each read them from here, so the text is pinned once.
 */
class WhenMessagesTest {

  @Test
  @DisplayName("a nested when is refused with the way to combine the predicates")
  void aNestedWhenNamesHowToCombine() {
    assertEquals(
      "Mapping.when(...) does not nest. Combine predicates with Predicate#and / Predicate#or on a single when(...)" +
        " row instead of stacking when(when(...)).",
      PairingMessages.whenNested()
    );
  }

  @Test
  @DisplayName("a when around a flat row names its kind and accessors and points at toOrElse")
  void aWhenAroundAFlatRowPointsAtToOrElse() {
    assertEquals(
      "Mapping.when(...) wraps only telescope-based rows: to(srcAcc, targetTelescope), to(srcTelescope, tgtAcc)," +
        " to(srcTelescope, tgtTelescope), zip(srcTelescope, tgtTelescope), constant(targetTelescope, value)," +
        " compute(targetTelescope, supplier). For field-level predicate gating on flat accessors, use" +
        " Mapping.toOrElse(src, tgt, defaultValue, predicate) — the source-value predicate applies the default" +
        " when matched. Got inner row of kind SameTypedTo (a → c).",
      PairingMessages.whenWrapsOnly("SameTypedTo", "a", "c")
    );
  }

  @Test
  @DisplayName("a when around a one-way row says to fold the predicate into its function")
  void aWhenAroundAOneWayRowSaysToFoldThePredicate() {
    assertEquals(
      "Mapping.when(...) wraps only telescope-based rows: to(srcAcc, targetTelescope), to(srcTelescope, tgtAcc)," +
        " to(srcTelescope, tgtTelescope), zip(srcTelescope, tgtTelescope), constant(targetTelescope, value)," +
        " compute(targetTelescope, supplier). Mapping.toOneWay(src, tgt, fn) rows cannot be predicate-gated" +
        " externally — fold the predicate into the forward function (return the source value or a default based" +
        " on the predicate). Got inner row of kind ForwardOnlyTransformTo (a → c).",
      PairingMessages.whenWrapsOnly("ForwardOnlyTransformTo", "a", "c")
    );
  }

  @Test
  @DisplayName("a when around a row naming no accessor, or one, says so in its place")
  void aWhenAroundARowNamingFewerAccessors() {
    final var drop = PairingMessages.whenWrapsOnly("Drop", "secret", null);
    assertEquals("Got inner row of kind Drop (secret → <telescope>).", drop.substring(drop.indexOf("Got inner")));
    final var targetOnly = PairingMessages.whenWrapsOnly("Constant", null, "c");
    assertEquals(
      "Got inner row of kind Constant (<telescope> → c).",
      targetOnly.substring(targetOnly.indexOf("Got inner"))
    );
    final var none = PairingMessages.whenWrapsOnly("Zip", null, null);
    assertEquals("Got inner row of kind Zip.", none.substring(none.indexOf("Got inner")));
  }

  @Test
  @DisplayName("a predicate that throws is reported by the row it gates and the failure's class and message")
  void aThrowingPredicateIsReported() {
    assertEquals(
      "Mapping.when(...) predicate threw — inner=TelescopeTo (sourceField=nick). Predicate failure:" +
        " IllegalArgumentException: no",
      PairingMessages.whenPredicateThrew("TelescopeTo", "nick", new IllegalArgumentException("no"))
    );
    assertEquals(
      "Mapping.when(...) predicate threw — inner=Constant (sourceField=<telescope>). Predicate failure:" +
        " NullPointerException",
      PairingMessages.whenPredicateThrew("Constant", null, new NullPointerException())
    );
  }
}

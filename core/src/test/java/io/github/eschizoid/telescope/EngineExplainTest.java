package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.Edit.over;
import static io.github.eschizoid.telescope.mapping.MapExtractStep.extract;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Reports;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pins that every engine — not just the deep mapper — surfaces its build-time decisions through
 * {@code explain()}: fromMap and every multi-edit normalizer report what they do.
 */
class EngineExplainTest {

  record Payment(String id, String currency, int retries) {}

  @Nested
  @DisplayName("fromMap explains its slot decisions")
  class FromMapExplain {

    @Test
    @DisplayName("one Extracted row per slot, under the row's key or else the slot's own name")
    void slotDecisionsSurface() {
      final var mapper = Telescope.fromMap(
        Payment.class,
        extract("payment_id", Payment::id, Object::toString),
        extract("ccy", Payment::currency, Object::toString)
      );

      final var report = Reports.of(mapper.explain());
      assertFalse(report.isEmpty(), "fromMap must explain itself");
      assertEquals(
        List.of(new OpticNode.Extracted("payment_id", "id", "String", OpticNode.WhenAbsent.DEFAULTS)),
        report
          .extractions()
          .stream()
          .filter(e -> e.field().equals("id"))
          .toList()
      );
      assertTrue(
        report
          .extractions()
          .contains(new OpticNode.Extracted("retries", "retries", "int", OpticNode.WhenAbsent.DEFAULTS)),
        "the slot no row names is read by its own name"
      );
    }
  }

  @Nested
  @DisplayName("multi-edit normalizers explain their edits")
  class AllExplain {

    record User(String name, String email) {}

    record Team(String label, List<User> users) {}

    @Test
    @DisplayName("the product's trail is the concatenation of the edits' trails, in edit order")
    void editsTrailsConcatenate() {
      final var names = Telescope.of(Team.class).each(Team::users).field(User::name);
      final var label = Telescope.of(Team.class).field(Team::label);
      final var product = Telescope.all(over(names, String::toUpperCase), over(label, String::trim));

      final var expected = new ArrayList<OpticNode>();
      expected.addAll(names.explain().nodes());
      expected.addAll(label.explain().nodes());
      assertEquals(expected, product.explain().nodes());
    }
  }
}

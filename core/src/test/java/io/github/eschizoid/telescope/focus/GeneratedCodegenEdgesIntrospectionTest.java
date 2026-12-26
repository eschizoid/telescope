package io.github.eschizoid.telescope.focus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.introspection.OpticNode.Bridge;
import io.github.eschizoid.telescope.introspection.OpticNode.Focus;
import io.github.eschizoid.telescope.introspection.OpticNode.Traverse;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verifies the two codegen introspection edges beyond flat field navigation: a generated container
 * step's {@code each()} records a single {@code Traverse} (matching a hand-written {@code
 * .each(...)}), and a bridge composed with a {@code Bridge} node recorded through {@code hop}
 * explains and traces through it. Uses the generated navigator for the {@code @Focus FocusTeam}
 * (with a {@code List<FocusPerson>}) and the bridge of {@code @Bridge(FocusDto) FocusEntity}.
 */
class GeneratedCodegenEdgesIntrospectionTest {

  @Test
  @DisplayName("a container step's each() records one Traverse, then the element field is a Focus")
  void containerStepTraverse() {
    final var report = FocusTeamTelescope.of().members().each().name().explain();
    assertEquals(List.of(new Traverse("members", "collection"), new Focus("name")), report.nodes());
  }

  /** A path through {@code FocusEntity}'s bridge, recorded as a {@code Bridge} node. */
  private static Telescope<FocusEntity, String> throughTheBridge() {
    return Telescope.of(FocusEntity.class)
      .then(FocusEntityBridge.BRIDGE)
      .hop(new OpticNode.Bridge("FocusDto"))
      .field(FocusDto::email);
  }

  @Test
  @DisplayName("a recorded bridge is a Bridge node, then the target field is a Focus")
  void bridgeHop() {
    final var report = throughTheBridge().explain();
    assertEquals(List.of(new Bridge("FocusDto"), new Focus("email")), report.nodes());
  }

  @Test
  @DisplayName("a bridge-first navigator still traces (does not truncate at the Bridge node or mis-route)")
  void bridgeTraceRuns() {
    final var trace = throughTheBridge().trace(new FocusEntity("1", "a@b.com"));
    // A trail opening with a Bridge node is a navigation, not a mapping row, and the trace passes
    // the value through the bridge rather than stopping there: the email is reached and shown.
    assertTrue(trace.toString().contains("email → \"a@b.com\""), trace::toString);
  }

  @Test
  @DisplayName("a generated @BeanFocus navigator records property-named Focus hops and traces the value")
  void beanNavigatorExplainAndTrace() {
    final var report = FocusSetterBeanTelescope.of().email().explain();
    // The generated bean navigator records the PROPERTY name (email), not the getter (getEmail) —
    // matching the runtime bean path, so explain() and trace() agree across the two tiers.
    assertEquals(List.of(new Focus("email")), report.nodes());
    final var bean = new FocusSetterBean();
    bean.setEmail("a@b.com");
    assertTrue(
      FocusSetterBeanTelescope.of().email().trace(bean).toString().contains("email → \"a@b.com\""),
      "a bean navigator trace must read the property value, not surface (n/a)"
    );
  }
}

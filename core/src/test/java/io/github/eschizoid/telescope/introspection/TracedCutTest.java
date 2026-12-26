package io.github.eschizoid.telescope.introspection;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a trace cuts: a long text, a long list and a place deep down, each with what it left out.
 */
class TracedCutTest {

  record L6(String v) {}

  record L5(L6 n) {}

  record L4(L5 n) {}

  record L3(L4 n) {}

  record L2(L3 n) {}

  record L1(L2 n) {}

  record L0(L1 n) {}

  record W6(String v) {}

  record W5(W6 n) {}

  record W4(W5 n) {}

  record W3(W4 n) {}

  record W2(W3 n) {}

  record W1(W2 n) {}

  record W0(W1 n) {}

  record Line(String sku) {}

  record LineView(String sku) {}

  record Order(String note, List<String> tags, List<Line> lines) {}

  record OrderView(String note, List<String> tags, List<LineView> lines) {}

  static final Mapper<L0, W0> DEEP = map(L0.class).to(W0.class);

  static final Mapper<Order, OrderView> ORDER = map(Order.class).to(OrderView.class);

  @Test
  @DisplayName("a place deeper than five levels is left out, with how many places are below it")
  void deepPlacesAreCut() {
    final var trace = DEEP.trace(new L0(new L1(new L2(new L3(new L4(new L5(new L6("x")))))))).toString();
    assertTrue(trace.endsWith("\n  n.n.n.n.n  -      … 2 more places below, deeper than 5 levels"), trace);
  }

  @Test
  @DisplayName("a text past sixty characters, and a list past ten elements, are cut with how much was left out")
  void longTextsAndListsAreCut() {
    final var tags = new ArrayList<String>();
    final var lines = new ArrayList<Line>();
    for (var i = 0; i < 12; i++) {
      tags.add("t" + i);
      lines.add(new Line("L" + i));
    }
    final var trace = ORDER.trace(new Order("n".repeat(70), tags, lines)).toString();
    assertTrue(trace.contains("\"" + "n".repeat(60) + "\"… 10 more"), trace);
    assertTrue(
      trace.contains("[\"t0\", \"t1\", \"t2\", \"t3\", \"t4\", \"t5\", \"t6\", \"t7\", \"t8\", \"t9\", … 2 more]"),
      trace
    );
    assertTrue(trace.contains("lines[9].sku"), trace);
    assertTrue(!trace.contains("lines[10].sku"), trace);
    assertTrue(trace.contains("… 2 more elements"), trace);
  }
}

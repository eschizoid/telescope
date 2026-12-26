package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The code generated for an updater that only copies sent values works the change out in locals,
 * collecting a refusal as working it out in full does, and calls the setters once nothing was
 * refused, holding no list of writes, and of refusals only from the first. Matched elements that
 * only copy are checked first, storing what they would write, and written by one write for them
 * all, and every list of refusals is made at its first refusal.
 */
class ApplyDirectWritesTest {

  private static final String SOURCE = """
    package x;

    import static io.github.eschizoid.telescope.Telescope.apply;

    import io.github.eschizoid.telescope.conversion.Updater;
    import java.util.ArrayList;
    import java.util.List;

    public class C {
      public record S(String name, Integer quantity) {}

      public record Lines(List<LineSent> lines) {}

      public record LineSent(Long id, Integer quantity) {}

      public static class H {
        private String name;
        private int quantity;
        public String getName() { return name; }
        public void setName(final String v) { name = v; }
        public int getQuantity() { return quantity; }
        public void setQuantity(final int v) { quantity = v; }
      }

      public static class Order {
        private List<Line> lines = new ArrayList<>();
        public List<Line> getLines() { return lines; }
        public void setLines(final List<Line> v) { lines = v; }
      }

      public static class Line {
        private Long id;
        private int quantity;
        public Long getId() { return id; }
        public void setId(final Long v) { id = v; }
        public int getQuantity() { return quantity; }
        public void setQuantity(final int v) { quantity = v; }
      }
    }

    interface M {
      Updater<C.S, C.H> R = apply(C.S.class).to(C.H.class);

      Updater<C.LineSent, C.Line> LINE = apply(C.LineSent.class).to(C.Line.class).matching(C.Line::getId);

      Updater<C.Lines, C.Order> LINES = apply(C.Lines.class).to(C.Order.class).each(C.Order::getLines, LINE);
    }
    """;

  private static ProcessorHarness.Compilation compiled() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source("x.C", SOURCE)
    );
    assertTrue(compiled.success(), compiled::errorMessages);
    return compiled;
  }

  /** The text of the method of {@code code} whose declaration starts with {@code head}. */
  private static String method(final String code, final String head) {
    final var start = code.indexOf(head);
    assertTrue(start >= 0, () -> "no " + head + " in\n" + code);
    final var end = code.indexOf("\n  }\n", start);
    return code.substring(start, end);
  }

  @Test
  @DisplayName("an update and a replace that only copy call the setters themselves, gathering no write")
  void copiesAreWrittenDirectly() {
    final var code = compiled().generated().get("x.M_R");
    for (final var verb : List.of("update", "replace")) {
      final var body = method(code, " " + verb + "(final ");
      assertTrue(body.contains("held.setQuantity(") && body.contains("held.setName("), () -> verb + ":\n" + body);
      assertTrue(body.contains("Changes.refuse("), () -> verb + " refuses nothing it collected:\n" + body);
      assertFalse(body.contains("Changes.change(") || body.contains("Writes"), () -> verb + ":\n" + body);
    }
  }

  @Test
  @DisplayName(
    "matched elements that only copy are checked first and written by one write, refusals listed at the first"
  )
  void elementsCollectOnlyWhatIsRefused() {
    final var compiled = compiled();
    final var line = method(compiled.generated().get("x.M_LINE"), "public static void prepareUpdate(");
    assertFalse(line.contains("Changes.refusals()"), line);
    assertTrue(line.contains("List<RefusedValueException> v1 = null;"), line);
    assertTrue(line.contains("writes.set(held, "), line);
    assertFalse(line.contains("held::"), line);
    final var lines = compiled.generated().get("x.M_LINES");
    assertFalse(method(lines, " update(final ").contains("held.set"), lines);
    final var matched = method(lines, " void prepareUpdate(final ");
    assertTrue(matched.contains("M_LINE::checkUpdate, M_LINE::writeUpdate, M_LINE.SLOTS, writes);"), matched);
  }

  @Test
  @DisplayName("a held class with a static method of a setter's name, taking the object and the value, compiles")
  void staticNamesakeOfASetterCompiles() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source(
        "x.C",
        """
        package x;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;
        import java.util.ArrayList;
        import java.util.List;

        public class C {
          public record S(String name) {}

          public record LineSent(Long id, String name) {}

          public record Lines(List<LineSent> lines) {}

          public static class H {
            private String name;
            public String getName() { return name; }
            public void setName(final String v) { name = v; }
            public static void setName(final H h, final String v) {}
          }

          public static class Line {
            private Long id;
            private String name;
            public Long getId() { return id; }
            public void setId(final Long v) { id = v; }
            public String getName() { return name; }
            public void setName(final String v) { name = v; }
            public static void setName(final Line l, final String v) {}
          }

          public static class Order {
            private List<Line> lines = new ArrayList<>();
            public List<Line> getLines() { return lines; }
            public void setLines(final List<Line> v) { lines = v; }
          }
        }

        interface M {
          Updater<C.S, C.H> R = apply(C.S.class).to(C.H.class);

          Updater<C.LineSent, C.Line> LINE = apply(C.LineSent.class).to(C.Line.class).matching(C.Line::getId);

          Updater<C.Lines, C.Order> LINES = apply(C.Lines.class).to(C.Order.class).each(C.Order::getLines, LINE);
        }
        """
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
  }

  @Test
  @DisplayName("a copied property of a type its package cannot name compiles, as a single object and as an element")
  void unnameableTypeCompiles() {
    final var compiled = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of(),
      ProcessorHarness.source(
        "hid.Hidden",
        """
        package hid;

        class Hidden {
          public static final class En {}
        }
        """
      ),
      ProcessorHarness.source(
        "hid.Model",
        """
        package hid;

        import java.util.ArrayList;
        import java.util.List;

        public final class Model {
          private Model() {}

          public record S(Hidden.En en) {}

          public record LineSent(Long id, Hidden.En en) {}

          public record Lines(List<LineSent> lines) {}

          public static class H {
            private Hidden.En en;
            public Hidden.En getEn() { return en; }
            public void setEn(final Hidden.En v) { en = v; }
          }

          public static class Line {
            private Long id;
            private Hidden.En en;
            public Long getId() { return id; }
            public void setId(final Long v) { id = v; }
            public Hidden.En getEn() { return en; }
            public void setEn(final Hidden.En v) { en = v; }
          }

          public static class Order {
            private List<Line> lines = new ArrayList<>();
            public List<Line> getLines() { return lines; }
            public void setLines(final List<Line> v) { lines = v; }
          }
        }
        """
      ),
      ProcessorHarness.source(
        "x.M",
        """
        package x;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import hid.Model;
        import io.github.eschizoid.telescope.conversion.Updater;

        interface M {
          Updater<Model.S, Model.H> R = apply(Model.S.class).to(Model.H.class);

          Updater<Model.LineSent, Model.Line> LINE = apply(Model.LineSent.class)
            .to(Model.Line.class)
            .matching(Model.Line::getId);

          Updater<Model.Lines, Model.Order> LINES = apply(Model.Lines.class)
            .to(Model.Order.class)
            .each(Model.Order::getLines, LINE);
        }
        """
      )
    );
    assertTrue(compiled.success(), compiled::errorMessages);
  }
}

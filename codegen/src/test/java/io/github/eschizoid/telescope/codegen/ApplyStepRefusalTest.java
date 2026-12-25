package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A step that cannot read what was sent refuses the change, on both paths: in {@code update} and
 * {@code replace}, on {@code set}, {@code setOnce} and in the elements of an {@code each}, named by
 * the property it reads, worded by what was wanted, collected with the other problems, and nothing
 * written; a bug after it is kept with the refusal.
 */
class ApplyStepRefusalTest {

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "steps.Line",
        """
        package steps;

        import java.time.LocalDate;

        public class Line {
          private Integer id;
          private int qty;
          private LocalDate since;

          public Integer getId() { return id; }
          public void setId(Integer v) { id = v; }
          public int getQty() { return qty; }
          public void setQty(int v) { qty = v; }
          public LocalDate getSince() { return since; }
          public void setSince(LocalDate v) { since = v; }

          @Override
          public String toString() { return id + ":" + qty + ":" + since; }
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Order",
        """
        package steps;

        import java.time.LocalDate;
        import java.util.List;

        public class Order {
          private int count;
          private LocalDate due;
          private List<Line> lines;
          private String note;

          public int getCount() { return count; }
          public void setCount(int v) { count = v; }
          public LocalDate getDue() { return due; }
          public void setDue(LocalDate v) { due = v; }
          public List<Line> getLines() { return lines; }
          public void setLines(List<Line> v) { lines = v; }
          public String getNote() { return note; }
          public void setNote(String v) { note = v; }

          @Override
          public String toString() { return count + " " + due + " " + lines + " " + note; }
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Edits",
        """
        package steps;

        import java.util.List;

        public final class Edits {
          private Edits() {}

          public record LineEdit(Integer id, String qty, String since) {}

          public record OrderEdit(String count, String due, List<LineEdit> lines, String note) {}
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Notes",
        """
        package steps;

        public final class Notes {
          private Notes() {}

          public static String checked(final String note) {
            if ("BUG".equals(note)) throw new IllegalStateException("db");
            return note;
          }
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Mappers",
        """
        package steps;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;
        import java.time.LocalDate;
        import steps.Edits.*;

        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class)
            .to(Line.class)
            .matching(Line::getId)
            .set(Line::getQty)
            .from(LineEdit::qty, Integer::parseInt)
            .setOnce(Line::getSince)
            .from(LineEdit::since, LocalDate::parse);

          Updater<OrderEdit, Order> ORDER = apply(OrderEdit.class)
            .to(Order.class)
            .each(Order::getLines, LINE)
            .set(Order::getCount)
            .from(OrderEdit::count, Integer::parseInt)
            .set(Order::getDue)
            .from(OrderEdit::due, LocalDate::parse)
            .set(Order::getNote)
            .from(OrderEdit::note, Notes::checked);
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Scenarios",
        """
        package steps;

        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import java.time.LocalDate;
        import java.util.ArrayList;
        import java.util.List;
        import steps.Edits.*;

        public final class Scenarios {
          private Scenarios() {}

          private static Order held() {
            final var line = new Line();
            line.setId(1);
            line.setQty(2);
            line.setSince(LocalDate.of(2026, 1, 1));
            final var order = new Order();
            order.setCount(3);
            order.setDue(LocalDate.of(2026, 2, 2));
            order.setLines(new ArrayList<>(List.of(line)));
            order.setNote("kept");
            return order;
          }

          private static String run(final OrderEdit edit, final boolean replace) {
            final var order = held();
            try {
              if (replace) Mappers.ORDER.replace(order, edit);
              else Mappers.ORDER.update(order, edit);
              return "written " + order;
            } catch (final RefusedValueException refused) {
              final var out = new StringBuilder(refused.problems().toString());
              for (final var kept : refused.getSuppressed()) out.append(" kept ").append(kept.getMessage());
              return out.append(" | ").append(order).toString();
            }
          }

          public static String update() {
            return run(new OrderEdit("x", "soon", List.of(new LineEdit(1, "y", "2026-01-01")), "fine"), false);
          }

          public static String replace() {
            return run(new OrderEdit("x", "soon", List.of(new LineEdit(1, "y", "2026-01-01")), "fine"), true);
          }

          public static String newLine() {
            return run(new OrderEdit("4", "2026-03-03", List.of(new LineEdit(null, "5", "soon")), "fine"), false);
          }

          public static String bugAfter() {
            return run(new OrderEdit("x", null, null, "BUG"), false);
          }

          public static String fine() {
            return run(new OrderEdit("4", "2026-03-03", List.of(new LineEdit(1, "5", null)), "new"), false);
          }
        }
        """
      ),
    };
  }

  private static ApplyColumns columns;

  private static String run(final String method) {
    if (columns == null) columns = new ApplyColumns(model());
    final var runtime = ApplyColumns.run(columns.runtime, "steps.Scenarios", method);
    assertEquals(runtime, ApplyColumns.run(columns.generated, "steps.Scenarios", method), "both paths agree");
    return runtime;
  }

  private static final String HELD = "3 2026-02-02 [1:2:2026-01-01] kept";

  @Test
  @DisplayName("update refuses every step that cannot read what was sent, an element's too, and writes nothing")
  void update() {
    assertEquals("[count: not a number, due: not a date, lines[0].qty: not a number] | " + HELD, run("update"));
  }

  @Test
  @DisplayName("replace refuses the same, in the same words")
  void replace() {
    assertEquals("[count: not a number, due: not a date, lines[0].qty: not a number] | " + HELD, run("replace"));
  }

  @Test
  @DisplayName("a setOnce step of a new element refuses what it cannot read")
  void setOnce() {
    assertEquals("[lines[0].since: not a date] | " + HELD, run("newLine"));
  }

  @Test
  @DisplayName("a bug in a step after a refusal is kept with it")
  void bugAfter() {
    assertEquals("[count: not a number] kept java.lang.IllegalStateException | " + HELD, run("bugAfter"));
  }

  @Test
  @DisplayName("steps that read what was sent write it")
  void fine() {
    assertEquals("written 4 2026-03-03 [1:5:2026-01-01] new", run("fine"));
  }
}

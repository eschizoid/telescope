package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A step that cannot read what was sent refuses the change, on both paths: in {@code update} and
 * {@code replace}, on {@code set}, {@code setOnce}, in the elements of an {@code each} and at the
 * key a {@code matching} names, named by the properties the steps before it read, worded by what
 * was wanted, collected with the other problems, and nothing written; a bug after it is kept with
 * the refusal. Steps giving an array, a primitive and a generic type compile and run as before.
 */
class ApplyStepRefusalTest {

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "steps.Line",
        """
        package steps;

        import java.time.LocalDate;
        import java.util.Arrays;
        import java.util.List;

        public class Line {
          private Integer id;
          private int qty;
          private LocalDate since;
          private String[] marks;
          private List<String> tags;

          public Integer getId() { return id; }
          public void setId(Integer v) { id = v; }
          public int getQty() { return qty; }
          public void setQty(int v) { qty = v; }
          public LocalDate getSince() { return since; }
          public void setSince(LocalDate v) { since = v; }
          public String[] getMarks() { return marks; }
          public void setMarks(String[] v) { marks = v; }
          public List<String> getTags() { return tags; }
          public void setTags(List<String> v) { tags = v; }

          @Override
          public String toString() { return id + ":" + qty + ":" + since + ":" + Arrays.toString(marks) + ":" + tags; }
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Order",
        """
        package steps;

        import java.time.LocalDate;
        import java.util.Arrays;
        import java.util.List;

        public class Order {
          private int count;
          private LocalDate due;
          private List<Line> lines;
          private String note;
          private String[] tags;
          private char[] code;
          private List<String> names;
          private int level;

          public int getCount() { return count; }
          public void setCount(int v) { count = v; }
          public LocalDate getDue() { return due; }
          public void setDue(LocalDate v) { due = v; }
          public List<Line> getLines() { return lines; }
          public void setLines(List<Line> v) { lines = v; }
          public String getNote() { return note; }
          public void setNote(String v) { note = v; }
          public String[] getTags() { return tags; }
          public void setTags(String[] v) { tags = v; }
          public char[] getCode() { return code; }
          public void setCode(char[] v) { code = v; }
          public List<String> getNames() { return names; }
          public void setNames(List<String> v) { names = v; }
          public int getLevel() { return level; }
          public void setLevel(int v) { level = v; }

          @Override
          public String toString() {
            return count + " " + due + " " + lines + " " + note + " " + Arrays.toString(tags) + " "
              + (code == null ? null : new String(code)) + " " + names + " " + level;
          }
        }
        """
      ),
      ProcessorHarness.source("steps.Level", "package steps;\n\npublic record Level(int level) {}\n"),
      ProcessorHarness.source(
        "steps.Edits",
        """
        package steps;

        import java.util.List;

        public final class Edits {
          private Edits() {}

          public record Inner(String n) {}

          public record LineEdit(String id, String qty, String since, String marks, List<String> tags) {}

          public record OrderEdit(
            String count,
            String due,
            List<LineEdit> lines,
            String note,
            String tags,
            String code,
            List<String> names,
            Inner inner
          ) {}
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Texts",
        """
        package steps;

        public final class Texts {
          private Texts() {}

          public static String checked(final String note) {
            if ("BUG".equals(note)) throw new IllegalStateException("db");
            return note;
          }

          public static String[] split(final String text) {
            if (text.contains("!")) throw new IllegalArgumentException("no ! in " + text);
            return text.split(",");
          }
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Mappers",
        """
        package steps;

        import static io.github.eschizoid.telescope.Telescope.apply;
        import static io.github.eschizoid.telescope.Telescope.map;

        import io.github.eschizoid.telescope.conversion.Mapper;
        import io.github.eschizoid.telescope.conversion.Updater;
        import java.time.LocalDate;
        import java.util.List;
        import steps.Edits.*;

        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class)
            .to(Line.class)
            .matching(Line::getId)
            .set(Line::getQty)
            .from(LineEdit::qty, Integer::parseInt)
            .setOnce(Line::getSince)
            .from(LineEdit::since, LocalDate::parse)
            .set(Line::getMarks)
            .from(LineEdit::marks, Texts::split)
            .setOnce(Line::getTags)
            .from(LineEdit::tags, List::copyOf);

          Updater<OrderEdit, Order> ORDER = apply(OrderEdit.class)
            .to(Order.class)
            .each(Order::getLines, LINE)
            .set(Order::getCount)
            .from(OrderEdit::count, Integer::parseInt)
            .set(Order::getDue)
            .from(OrderEdit::due, LocalDate::parse)
            .set(Order::getNote)
            .from(OrderEdit::note, Texts::checked)
            .set(Order::getTags)
            .from(OrderEdit::tags, Texts::split)
            .set(Order::getCode)
            .from(OrderEdit::code, String::toCharArray)
            .set(Order::getNames)
            .from(OrderEdit::names, List::copyOf)
            .set(Order::getLevel)
            .from(OrderEdit::inner, Inner::n, Integer::parseInt);

          Mapper<OrderEdit, Level> LEVEL = map(OrderEdit.class)
            .to(Level.class)
            .set(Level::level)
            .from(OrderEdit::inner, Inner::n, Integer::parseInt);
        }
        """
      ),
      ProcessorHarness.source(
        "steps.Scenarios",
        """
        package steps;

        import io.github.eschizoid.telescope.conversion.Checked;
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
            line.setMarks(new String[] { "m" });
            line.setTags(List.of("t"));
            final var order = new Order();
            order.setCount(3);
            order.setDue(LocalDate.of(2026, 2, 2));
            order.setLines(new ArrayList<>(List.of(line)));
            order.setNote("kept");
            order.setTags(new String[] { "o" });
            order.setCode("c".toCharArray());
            order.setNames(List.of("n"));
            order.setLevel(4);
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

          private static OrderEdit bad() {
            return new OrderEdit(
              "x",
              "soon",
              List.of(new LineEdit("1", "y", "2026-01-01", "a!", List.of("t"))),
              "fine",
              "b!",
              "ab",
              List.of("p"),
              new Inner("z")
            );
          }

          public static String update() {
            return run(bad(), false);
          }

          public static String replace() {
            return run(bad(), true);
          }

          public static String newLine() {
            return run(
              new OrderEdit(
                "5",
                "2026-03-03",
                List.of(new LineEdit(null, "6", "soon", "a", List.of("u"))),
                "fine",
                "b",
                "ab",
                List.of("p"),
                new Inner("7")
              ),
              false
            );
          }

          public static String key() {
            return run(
              new OrderEdit("5", null, List.of(new LineEdit("x", "6", null, null, null)), null, null, null, null, null),
              false
            );
          }

          public static String bugAfter() {
            return run(new OrderEdit("x", null, null, "BUG", null, null, null, null), false);
          }

          public static String fine() {
            return run(
              new OrderEdit(
                "5",
                "2026-03-03",
                List.of(new LineEdit("1", "6", null, "a,b", null)),
                "new",
                "b,c",
                "ab",
                List.of("p", "q"),
                new Inner("7")
              ),
              false
            );
          }

          public static String checked() {
            return switch (Mappers.LEVEL.check(bad())) {
              case Checked.Accepted<?> a -> "accepted";
              case Checked.Refused<?> r -> r.problems().toString();
            };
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

  private static final String HELD = "3 2026-02-02 [1:2:2026-01-01:[m]:[t]] kept [o] c [n] 4";

  private static final String REFUSED =
    "[count is not a number, due is not a date, lines[0].qty is not a number, lines[0].marks is not a valid value," +
    " tags is not a valid value, inner.n is not a number] | " +
    HELD;

  @Test
  @DisplayName("update refuses every step that cannot read what was sent, an element's too, and writes nothing")
  void update() {
    assertEquals(REFUSED, run("update"));
  }

  @Test
  @DisplayName("replace refuses the same, in the same words")
  void replace() {
    assertEquals(REFUSED, run("replace"));
  }

  @Test
  @DisplayName("a setOnce step of a new element refuses what it cannot read")
  void setOnce() {
    assertEquals("[lines[0].since is not a date] | " + HELD, run("newLine"));
  }

  @Test
  @DisplayName("a key matching names that cannot be read is refused at its place")
  void key() {
    assertEquals("[lines[0].id is not a number] | " + HELD, run("key"));
  }

  @Test
  @DisplayName("a bug in a step after a refusal is kept with it")
  void bugAfter() {
    assertEquals("[count is not a number] kept java.lang.IllegalStateException | " + HELD, run("bugAfter"));
  }

  @Test
  @DisplayName("steps giving an array, a primitive and a generic type write what they read")
  void fine() {
    assertEquals("written 5 2026-03-03 [1:6:2026-01-01:[a, b]:[t]] new [b, c] ab [p, q] 7", run("fine"));
  }

  @Test
  @DisplayName("check names a step after a nested property by the path it read, as a change does")
  void checked() {
    assertEquals("[inner.n is not a number]", run("checked"));
  }
}

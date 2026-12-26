package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A change refusing several values, on both paths: one {@code RefusedValueException} holding every
 * problem, each with its place, in the order the record sent declares its components, every bean
 * asked, and nothing written; a single problem reads as it did, and a program's error is thrown as
 * it is.
 */
class ApplyProblemsTest {

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "prob.Order",
        """
        package prob;

        import java.util.List;
        import java.util.Map;

        public class Order {
          private Address address;
          private String label;
          private List<Line> lines;
          private String note;
          private Map<String, Pet> pets;
          private int quantity;
          private String stamp;

          public Address getAddress() { return address; }
          public void setAddress(Address v) { address = v; }
          public String getLabel() { return label; }
          public void setLabel(String v) { label = v; }
          public List<Line> getLines() { return lines; }
          public void setLines(List<Line> v) { lines = v; }
          public String getNote() { return note; }
          public void setNote(String v) { note = v; }
          public Map<String, Pet> getPets() { return pets; }
          public void setPets(Map<String, Pet> v) { pets = v; }
          public int getQuantity() { return quantity; }
          public void setQuantity(int v) { quantity = v; }
          public String getStamp() { return stamp; }
          public void setStamp(String v) { stamp = v; }

          @Override
          public String toString() {
            return address + " " + label + " " + lines + " " + note + " " + pets + " " + quantity + " " + stamp;
          }
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Address",
        """
        package prob;

        public class Address {
          private String street;
          private int floor;

          public String getStreet() { return street; }
          public void setStreet(String v) { street = v; }
          public int getFloor() { return floor; }
          public void setFloor(int v) { floor = v; }

          @Override
          public String toString() { return street + "/" + floor; }
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Line",
        """
        package prob;

        public class Line {
          private Long id;
          private String sku;
          private int qty;

          public Long getId() { return id; }
          public void setId(Long v) { id = v; }
          public String getSku() { return sku; }
          public void setSku(String v) { sku = v; }
          public int getQty() { return qty; }
          public void setQty(int v) { qty = v; }

          @Override
          public String toString() { return id + ":" + sku + "x" + qty; }
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Pet",
        """
        package prob;

        public class Pet {
          private String name;
          private int legs;

          public String getName() { return name; }
          public void setName(String v) { name = v; }
          public int getLegs() { return legs; }
          public void setLegs(int v) { legs = v; }

          @Override
          public String toString() { return name + "/" + legs; }
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Changes",
        """
        package prob;

        import java.util.List;
        import java.util.Map;

        public final class Changes {
          private Changes() {}

          public record OrderChanges(
            String note,
            Integer quantity,
            AddressChanges address,
            List<LineEdit> lines,
            Map<String, PetChanges> pets
          ) {}
          public record AddressChanges(String street, Integer floor) {}
          public record LineEdit(Long id, String sku, Integer qty) {}
          public record PetChanges(String name, Integer legs) {}
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Checks",
        """
        package prob;

        import io.github.eschizoid.telescope.conversion.Problem;
        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import java.util.List;

        public final class Checks {
          private Checks() {}

          public static String note(final String note) {
            if (note.equals("bad")) throw new RefusedValueException("note", "not a note");
            if (note.equals("twice")) throw new RefusedValueException(
              List.of(new Problem("note", "not a note"), new Problem("note", "not one either"))
            );
            return note;
          }
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Faults",
        """
        package prob;

        import io.github.eschizoid.telescope.conversion.RefusedValueException;

        public class Faults {
          private String sku;

          public String refuse() {
            throw new RefusedValueException("sku", "no product with this SKU");
          }

          public String boom() {
            return sku.trim();
          }
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Stamps",
        """
        package prob;

        public class Stamps {
          public int asked;

          public String stamp() {
            asked++;
            return "stamped";
          }
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Mappers",
        """
        package prob;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;
        import prob.Changes.*;

        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class).matching(Line::getId);

          Updater<PetChanges, Pet> PET = apply(PetChanges.class).to(Pet.class);

          Updater<OrderChanges, Order> ORDER = apply(OrderChanges.class)
            .to(Order.class)
            .each(Order::getLines, LINE)
            .each(Order::getPets, PET)
            .set(Order::getLabel)
            .from(OrderChanges::note, Checks::note)
            .set(Order::getNote)
            .from(OrderChanges::note, Checks::note)
            .set(Order::getStamp)
            .fromService(Stamps::stamp);

          Updater<OrderChanges, Order> FAILING = apply(OrderChanges.class)
            .to(Order.class)
            .each(Order::getLines, LINE)
            .each(Order::getPets, PET)
            .set(Order::getLabel)
            .fromService(Faults::refuse)
            .set(Order::getStamp)
            .fromService(Faults::boom);
        }
        """
      ),
      ProcessorHarness.source(
        "prob.Scenarios",
        """
        package prob;

        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import java.util.ArrayList;
        import java.util.LinkedHashMap;
        import java.util.List;
        import java.util.Map;
        import java.util.TreeMap;
        import prob.Changes.*;

        public final class Scenarios {
          private Scenarios() {}

          private static Line line(final long id, final String sku, final int qty) {
            final var line = new Line();
            line.setId(id);
            line.setSku(sku);
            line.setQty(qty);
            return line;
          }

          private static Order held(final long second) {
            final var address = new Address();
            address.setStreet("s");
            address.setFloor(1);
            final var rex = new Pet();
            rex.setName("rex");
            rex.setLegs(4);
            final var order = new Order();
            order.setAddress(address);
            order.setLines(new ArrayList<>(List.of(line(1, "a", 1), line(second, "b", 2))));
            order.setNote("n");
            order.setPets(new TreeMap<>(Map.of("rex", rex)));
            order.setQuantity(1);
            return order;
          }

          /** What a refusal holds, or what was written. */
          private static String run(final Order order, final OrderChanges changes, final boolean replace) {
            final var stamps = new Stamps();
            final var before = order.toString();
            try {
              final var updater = Mappers.ORDER.with(stamps);
              if (replace) updater.replace(order, changes);
              else updater.update(order, changes);
              return "written " + order;
            } catch (RefusedValueException e) {
              final var out = new StringBuilder(e.getMessage() + " | field " + e.getField());
              for (final var problem : e.problems()) out.append("\\n").append(problem.field()).append(" = ").append(problem.reason());
              return out + "\\nasked " + stamps.asked + ", unchanged " + before.equals(order.toString());
            } catch (RuntimeException e) {
              return e.getClass().getSimpleName() + ", asked " + stamps.asked + ", unchanged " + before.equals(order.toString());
            }
          }

          public static String many() {
            final var pets = new LinkedHashMap<String, PetChanges>();
            pets.put("rex", new PetChanges("Rex", null));
            pets.put("tom", new PetChanges("Tom", null));
            final var lines = List.of(
              new LineEdit(1L, "a", null),
              new LineEdit(9L, "z", null),
              new LineEdit(2L, "b", 2),
              new LineEdit(2L, "b", 2)
            );
            return run(held(2), new OrderChanges("bad", null, new AddressChanges("x", null), lines, pets), true);
          }

          public static String single() {
            return run(held(2), new OrderChanges("n", null, new AddressChanges("s", 1), null, null), true);
          }

          public static String twice() {
            return run(held(2), new OrderChanges("bad", 1, null, null, null), false);
          }

          public static String twiceThenAnother() {
            return run(held(2), new OrderChanges("twice", null, new AddressChanges("s", 1), null, null), true);
          }

          public static String failure() {
            final var order = held(2);
            final var before = order.toString();
            try {
              Mappers.FAILING.with(new Faults()).update(order, new OrderChanges(null, null, null, null, null));
              return "written " + order;
            } catch (RefusedValueException e) {
              return (
                e.getMessage() +
                " | suppressed " +
                // kept by its class, as its message, and its stack, never its own message
                e.getSuppressed()[0].getMessage().substring(e.getSuppressed()[0].getMessage().lastIndexOf('.') + 1) +
                ", unchanged " +
                before.equals(order.toString())
              );
            }
          }

          public static String otherKey() {
            final var line = line(1, "a", 1);
            try {
              Mappers.LINE.replace(line, new LineEdit(2L, "b", null));
              return "written " + line;
            } catch (RefusedValueException e) {
              return e.getMessage() + " | " + e.problems().size() + " | " + line;
            }
          }

          public static String bug() {
            return run(held(1), new OrderChanges("n", 1, new AddressChanges("x", 1), List.of(new LineEdit(1L, "a", 1)), null), true);
          }
        }
        """
      ),
    };
  }

  private static ApplyColumns columns;

  private static String run(final String method) {
    if (columns == null) columns = new ApplyColumns(model());
    final var runtime = ApplyColumns.run(columns.runtime, "prob.Scenarios", method);
    assertEquals(runtime, ApplyColumns.run(columns.generated, "prob.Scenarios", method), "both paths agree");
    return runtime;
  }

  @Test
  @DisplayName(
    "a change refusing many values names each with its place, in the order the record sent declares them, asks every" +
      " bean, writes nothing"
  )
  void many() {
    assertEquals(
      """
      8 values were refused: note, quantity, address.floor, lines[1].id, lines[3].id, lines[0].qty, pets[rex].legs, \
      pets[tom].legs | field null
      note = not a note
      quantity = a value is needed here (Order.quantity is an int); nothing was written
      address.floor = a value is needed here (Address.floor is an int); nothing was written
      lines[1].id = Order.lines holds no Line of this id; nothing was written
      lines[3].id = this id is sent for an element before it; nothing was written
      lines[0].qty = a value is needed here (Line.qty is an int); nothing was written
      pets[rex].legs = a value is needed here (Pet.legs is an int); nothing was written
      pets[tom].legs = a value is needed here (Pet.legs is an int); nothing was written
      asked 1, unchanged true""",
      run("many")
    );
  }

  @Test
  @DisplayName("a single problem reads as before, with its field")
  void single() {
    assertEquals(
      """
      quantity: a value is needed here (Order.quantity is an int); nothing was written \
      | field quantity
      quantity = a value is needed here (Order.quantity is an int); nothing was written
      asked 1, unchanged true""",
      run("single")
    );
  }

  @Test
  @DisplayName("one property refused twice is one problem")
  void twice() {
    assertEquals(
      """
      note: not a note | field note
      note = not a note
      asked 1, unchanged true""",
      run("twice")
    );
  }

  @Test
  @DisplayName("a value refused twice in one place hides no value refused after it")
  void twiceThenAnother() {
    assertEquals(
      """
      2 values were refused: note, quantity | field null
      note = not a note
      quantity = a value is needed here (Order.quantity is an int); nothing was written
      asked 1, unchanged true""",
      run("twiceThenAnother")
    );
  }

  @Test
  @DisplayName("a failure after a refusal does not win: the refusal is thrown, the failure suppressed in it")
  void failureAfterARefusal() {
    assertEquals("sku: no product with this SKU | suppressed NullPointerException, unchanged true", run("failure"));
  }

  @Test
  @DisplayName("a change sent for another object answers alone, nothing below it worked out")
  void otherKey() {
    assertEquals(
      "id: LineEdit.id names another Line than the one changed; nothing was written | 1 | 1:ax1",
      run("otherKey")
    );
  }

  @Test
  @DisplayName("a program's error with nothing refused before it is thrown at once, and nothing is written")
  void bug() {
    assertEquals("IllegalStateException, asked 0, unchanged true", run("bug"));
  }
}

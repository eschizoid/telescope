package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A change of {@code apply(...).to(...)} converts what it is sent as {@code map} converts it, by
 * name, for nested objects, elements, map values and the key {@code matching} names, on both paths:
 * a value that does not convert is a refused value with its place, collected with the others, never
 * repeated.
 */
class ApplyConvertsTest {

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "conv.Model",
        """
        package conv;

        import java.util.*;

        public final class Model {
          private Model() {}

          public enum Status { NEW, DONE }
          public enum Kind { HOME, WORK }

          public static class Address {
            private Integer floor;
            private Kind kind;
            public Integer getFloor() { return floor; }
            public void setFloor(Integer v) { floor = v; }
            public Kind getKind() { return kind; }
            public void setKind(Kind v) { kind = v; }
            @Override public String toString() { return floor + "/" + kind; }
          }

          public static class Line {
            private Long id;
            private Integer qty;
            public Long getId() { return id; }
            public void setId(Long v) { id = v; }
            public Integer getQty() { return qty; }
            public void setQty(Integer v) { qty = v; }
            @Override public String toString() { return id + "x" + qty; }
          }

          public static class Pet {
            private int legs;
            public int getLegs() { return legs; }
            public void setLegs(int v) { legs = v; }
            @Override public String toString() { return "legs " + legs; }
          }

          public static class Order {
            private Address address;
            private String code;
            private List<Line> lines = new ArrayList<>();
            private Optional<String> note;
            private Map<String, Pet> pets = new TreeMap<>();
            private Map<String, Long> prices = new TreeMap<>();
            private int quantity;
            private Status status;
            private Set<Integer> tags = new TreeSet<>();
            private Long total;
            public Address getAddress() { return address; }
            public void setAddress(Address v) { address = v; }
            public String getCode() { return code; }
            public void setCode(String v) { code = v; }
            public List<Line> getLines() { return lines; }
            public void setLines(List<Line> v) { lines = v; }
            public Optional<String> getNote() { return note; }
            public void setNote(Optional<String> v) { note = v; }
            public Map<String, Pet> getPets() { return pets; }
            public void setPets(Map<String, Pet> v) { pets = v; }
            public Map<String, Long> getPrices() { return prices; }
            public void setPrices(Map<String, Long> v) { prices = v; }
            public int getQuantity() { return quantity; }
            public void setQuantity(int v) { quantity = v; }
            public Status getStatus() { return status; }
            public void setStatus(Status v) { status = v; }
            public Set<Integer> getTags() { return tags; }
            public void setTags(Set<Integer> v) { tags = v; }
            public Long getTotal() { return total; }
            public void setTotal(Long v) { total = v; }
            @Override public String toString() {
              return address + " " + code + " " + lines + " " + note + " " + pets + " " + prices + " " + quantity + " " +
                status + " " + tags + " " + total;
            }
          }

          public record AddressChanges(String floor, String kind) {}
          public record LineEdit(String id, String qty) {}
          public record PetChanges(String legs) {}
          public record OrderChanges(
            AddressChanges address,
            Optional<String> code,
            List<LineEdit> lines,
            String note,
            Map<String, PetChanges> pets,
            Map<String, String> prices,
            String quantity,
            String status,
            List<String> tags,
            Integer total
          ) {}

          public static class Shelf {
            private SortedSet<String> names;
            private SortedMap<String, Integer> counts;
            public SortedSet<String> getNames() { return names; }
            public void setNames(SortedSet<String> v) { names = v; }
            public SortedMap<String, Integer> getCounts() { return counts; }
            public void setCounts(SortedMap<String, Integer> v) { counts = v; }
            @Override public String toString() { return names + " " + counts; }
          }

          public record ShelfChanges(SortedSet<String> names, SortedMap<String, Integer> counts) {}
        }
        """
      ),
      ProcessorHarness.source(
        "conv.Checks",
        """
        package conv;

        import io.github.eschizoid.telescope.conversion.RefusedValueException;

        public final class Checks {
          private Checks() {}

          public static Integer floor(final String floor) {
            if (floor.equals("bad")) throw new RefusedValueException("not a floor of the building");
            return Integer.valueOf(floor);
          }

          public static Model.Kind kind(final String kind) {
            if (kind.equals("bad")) throw new RefusedValueException("not a kind of address");
            if (kind.equals("boom")) return ((String) null).isEmpty() ? null : null;
            return Model.Kind.valueOf(kind);
          }
        }
        """
      ),
      ProcessorHarness.source(
        "conv.Mappers",
        """
        package conv;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import conv.Model.*;
        import io.github.eschizoid.telescope.conversion.Updater;

        public interface Mappers {
          Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class).matching(Line::getId);

          Updater<PetChanges, Pet> PET = apply(PetChanges.class).to(Pet.class);

          Updater<OrderChanges, Order> ORDER = apply(OrderChanges.class)
            .to(Order.class)
            .each(Order::getLines, LINE)
            .each(Order::getPets, PET);

          Updater<AddressChanges, Address> CHECKED = apply(AddressChanges.class)
            .to(Address.class)
            .set(Address::getFloor)
            .from(AddressChanges::floor, Checks::floor)
            .set(Address::getKind)
            .from(AddressChanges::kind, Checks::kind);

          Updater<OrderChanges, Order> CHECKED_ORDER = apply(OrderChanges.class)
            .to(Order.class)
            .each(Order::getLines, LINE)
            .each(Order::getPets, PET)
            .set(Order::getAddress)
            .from(OrderChanges::address, CHECKED);

          Updater<ShelfChanges, Shelf> SHELF = apply(ShelfChanges.class).to(Shelf.class);
        }
        """
      ),
      ProcessorHarness.source(
        "conv.Scenarios",
        """
        package conv;

        import conv.Model.*;
        import io.github.eschizoid.telescope.conversion.RefusedValueException;
        import io.github.eschizoid.telescope.conversion.Updater;
        import java.util.*;

        public final class Scenarios {
          private Scenarios() {}

          private static Order held() {
            final var line = new Line();
            line.setId(1L);
            line.setQty(1);
            final var pet = new Pet();
            pet.setLegs(4);
            final var order = new Order();
            order.getLines().add(line);
            order.getPets().put("rex", pet);
            order.getTags().add(9);
            order.setCode("old");
            order.setQuantity(1);
            return order;
          }

          private static String run(final Updater<OrderChanges, Order> updater, final OrderChanges changes, final boolean replace) {
            final var order = held();
            final var before = order.toString();
            try {
              if (replace) updater.replace(order, changes);
              else updater.update(order, changes);
              return order.toString();
            } catch (RefusedValueException e) {
              final var out = new StringBuilder(e.getMessage());
              for (final var problem : e.problems()) out.append("\\n").append(problem.field()).append(" = ").append(problem.reason());
              for (final var failure : e.getSuppressed()) out.append("\\nsuppressed ").append(failure.getMessage().substring(failure.getMessage().lastIndexOf('.') + 1));
              return out + "\\nunchanged " + before.equals(order.toString());
            }
          }

          public static String converted() {
            final var pets = new LinkedHashMap<String, PetChanges>();
            pets.put("rex", new PetChanges("3"));
            pets.put("tom", new PetChanges("4"));
            return run(
              Mappers.ORDER,
              new OrderChanges(
                new AddressChanges("2", "WORK"),
                Optional.of("c"),
                List.of(new LineEdit("1", "7"), new LineEdit(null, "9")),
                "hi",
                pets,
                Map.of("a", "10"),
                "3",
                "DONE",
                List.of("2", "1"),
                5
              ),
              false
            );
          }

          public static String refused() {
            return run(
              Mappers.ORDER,
              new OrderChanges(
                new AddressChanges("z", "OFFICE"),
                null,
                List.of(new LineEdit("q", "1"), new LineEdit("1", "w")),
                null,
                Map.of("rex", new PetChanges("many")),
                Map.of("a", "dear"),
                "x",
                "LATE",
                List.of("1", "y"),
                null
              ),
              false
            );
          }

          public static String nothingAndEmpty() {
            final var nothing = new OrderChanges(null, null, null, null, null, null, null, null, List.of(), null);
            final var cleared = new OrderChanges(null, Optional.empty(), null, null, null, null, "2", null, null, null);
            return run(Mappers.ORDER, nothing, false) + " | " + run(Mappers.ORDER, cleared, true);
          }

          public static String unplaced() {
            final var changes = new OrderChanges(new AddressChanges("bad", "bad"), null, null, null, null, null, null, null, null, null);
            return run(Mappers.CHECKED_ORDER, changes, false);
          }

          public static String sortedKept() {
            final var names = new TreeSet<String>(Comparator.reverseOrder());
            names.addAll(List.of("a", "c", "b"));
            final var counts = new TreeMap<String, Integer>(Comparator.reverseOrder());
            counts.put("a", 1);
            counts.put("b", 2);
            final var updated = new Shelf();
            Mappers.SHELF.update(updated, new ShelfChanges(names, counts));
            final var replaced = new Shelf();
            Mappers.SHELF.replace(replaced, new ShelfChanges(names, counts));
            return updated + " | " + replaced;
          }

          public static String failureKept() {
            final var changes = new OrderChanges(new AddressChanges("bad", "boom"), null, null, null, null, null, "x", null, null, null);
            return run(Mappers.CHECKED_ORDER, changes, false);
          }
        }
        """
      ),
    };
  }

  private static ApplyColumns columns;

  private static String run(final String method) {
    if (columns == null) columns = new ApplyColumns(model());
    final var runtime = ApplyColumns.run(columns.runtime, "conv.Scenarios", method);
    assertEquals(runtime, ApplyColumns.run(columns.generated, "conv.Scenarios", method), "both paths agree");
    return runtime;
  }

  @Test
  @DisplayName("text, numbers, enums, Optionals, containers, map values, elements and their key convert as map does")
  void converted() {
    assertEquals(
      "2/WORK c [1x7, nullx9] Optional[hi] {rex=legs 3, tom=legs 4} {a=10} 3 DONE [1, 2] 5",
      run("converted")
    );
  }

  @Test
  @DisplayName("a value that does not convert is refused with its place, collected with the others, never repeated")
  void refused() {
    assertEquals(
      """
      Mappers.ORDER could not change the Order: 9 values are wrong

        FIELD           REASON
        address.floor   not a number
        address.kind    not one of HOME, WORK
        lines[0].id     not a number
        lines[1].qty    not a number
        pets[rex].legs  not a number
        prices          not a number
        quantity        not a number
        status          not one of NEW, DONE
        tags            not a number
      address.floor = not a number
      address.kind = not one of HOME, WORK
      lines[0].id = not a number
      lines[1].qty = not a number
      pets[rex].legs = not a number
      prices = not a number
      quantity = not a number
      status = not one of NEW, DONE
      tags = not a number
      unchanged true""",
      run("refused")
    );
  }

  @Test
  @DisplayName("on update a null is not sent and an empty list clears; on replace an empty Optional sent clears")
  void nothingAndEmpty() {
    assertEquals(
      "null old [1x1] null {rex=legs 4} {} 1 null [] null | null null [] Optional.empty {} {} 2 null [] null",
      run("nothingAndEmpty")
    );
  }

  @Test
  @DisplayName("two steps of one nested object refusing with no place are two problems, each at the property it reads")
  void unplaced() {
    assertEquals(
      """
      Mappers.CHECKED_ORDER could not change the Order: 2 values are wrong

        FIELD          REASON
        address.floor  not a floor of the building
        address.kind   not a kind of address
      address.floor = not a floor of the building
      address.kind = not a kind of address
      unchanged true""",
      run("unplaced")
    );
  }

  @Test
  @DisplayName("a sorted set or map sent where none is held keeps the order it was sent in, as map copies it")
  void sortedKept() {
    assertEquals("[c, b, a] {b=2, a=1} | [c, b, a] {b=2, a=1}", run("sortedKept"));
  }

  @Test
  @DisplayName("a failure after a refusal stays kept, suppressed, when a refusal of another place joins")
  void failureKept() {
    assertEquals(
      """
      Mappers.CHECKED_ORDER could not change the Order: 2 values are wrong

        FIELD          REASON
        address.floor  not a floor of the building
        quantity       not a number
      address.floor = not a floor of the building
      quantity = not a number
      suppressed NullPointerException
      unchanged true""",
      run("failureKept")
    );
  }
}

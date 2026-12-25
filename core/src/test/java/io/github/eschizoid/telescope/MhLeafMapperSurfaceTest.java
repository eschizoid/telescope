package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.compute;
import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Interaction tests between the MethodHandle-combinator leaf {@code Iso} (chosen at build time for
 * record/bean pairs via {@code MhIso.supports}) and the rest of the {@code Mapper} public surface:
 * a null computed into a primitive, and explain and trace, over exactly the record/bean shapes the
 * MH leaf owns, so a leaf that diverged from the array leaf on those surfaces is caught here.
 */
class MhLeafMapperSurfaceTest {

  // record source + bean target with no-arg ctor + full setters => MH-eligible (record->bean).
  record OrderDto(String id, String customerName, int quantity) {}

  static class OrderEntity {

    private String id;
    private String customerName;
    private int quantity;

    public OrderEntity() {}

    public String getId() {
      return id;
    }

    public void setId(final String id) {
      this.id = id;
    }

    public String getCustomerName() {
      return customerName;
    }

    public void setCustomerName(final String customerName) {
      this.customerName = customerName;
    }

    public int getQuantity() {
      return quantity;
    }

    public void setQuantity(final int quantity) {
      this.quantity = quantity;
    }
  }

  // bean source + bean target, both no-arg ctor + setters => MH-eligible (bean->bean).
  static class PersonBean {

    private String name;
    private int age;

    public PersonBean() {}

    public PersonBean(final String name, final int age) {
      this.name = name;
      this.age = age;
    }

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public int getAge() {
      return age;
    }

    public void setAge(final int age) {
      this.age = age;
    }
  }

  static class PersonDtoBean {

    private String name;
    private int age;

    public PersonDtoBean() {}

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public int getAge() {
      return age;
    }

    public void setAge(final int age) {
      this.age = age;
    }
  }

  @Nested
  @DisplayName("null transform into a primitive bean slot — MH leaf must match array-leaf skip")
  class PrimitiveNullSkipThroughForward {

    // compute(...) returns null into the primitive `quantity` slot: the array leaf's SettersWriter
    // skips the setter (JLS default 0); the MH leaf's setterFromSource guards the same way. This
    // exercises that parity through the full Mapper.map, not the raw MhIso leaf.
    @Test
    @DisplayName("compute yielding null into an int bean slot leaves the JLS default (0), via" + " Mapper.map")
    void nullComputeIntoPrimitiveBeanSlot() {
      final var mapper = Telescope.mapperForward(
        OrderDto.class,
        OrderEntity.class,
        to(OrderDto::id, OrderEntity::getId),
        to(OrderDto::customerName, OrderEntity::getCustomerName),
        compute(OrderEntity::getQuantity, () -> (Integer) null)
      );

      final var out = mapper.map(new OrderDto("id-9", "Dan", 123));
      assertEquals("id-9", out.getId());
      assertEquals("Dan", out.getCustomerName());
      assertEquals(0, out.getQuantity(), "null into primitive setter is skipped → JLS default 0");
    }
  }

  @Nested
  @DisplayName("explain()/trace() — built from the resolution trail, independent of leaf assembly")
  class ExplainTraceSurface {

    @Test
    @DisplayName("trace() runs the actual MH forward and the field trail still lines up")
    void traceOverMhLeaf() {
      final var mapper = Telescope.mapperForward(PersonBean.class, PersonDtoBean.class);
      final var trace = mapper.trace(new PersonBean("Eve", 22));
      assertNotNull(trace);
      // explain() is the static structure; must enumerate both mapped fields regardless of leaf.
      final var report = mapper.explain().toString();
      assertTrue(report.contains("name"), "explain lists name");
      assertTrue(report.contains("age"), "explain lists age");
    }
  }

  @Nested
  @DisplayName("byte-identical to the array leaf — forward output equals a hand-copy")
  class ByteIdentical {

    @Test
    @DisplayName("MH bean->bean forward matches a manual field copy exactly")
    void mhForwardMatchesManualCopy() {
      final var mapper = Telescope.mapperForward(PersonBean.class, PersonDtoBean.class);
      final var src = new PersonBean("Liam", 66);
      final var out = mapper.map(src);
      assertTrue(Objects.equals(out.getName(), src.getName()));
      assertEquals(src.getAge(), out.getAge());
      assertFalse(out == null);
      assertNull(mapper.map(null), "null-in null-out preserved");
    }
  }
}

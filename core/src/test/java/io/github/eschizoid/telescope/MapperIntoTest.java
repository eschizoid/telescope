package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** Pins that a mapper writing a bean property with no setter is refused when it is built. */
class MapperIntoTest {

  record OrderDto(String id, String customerName, int quantity) {}

  static class OrderEntity {

    private String id;
    private String customerName;
    private int quantity;

    public OrderEntity() {}

    public OrderEntity(final String id, final String customerName, final int quantity) {
      this.id = id;
      this.customerName = customerName;
      this.quantity = quantity;
    }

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

  @Nested
  @DisplayName("Missing setter — a property the mapper writes with no setter is refused when the mapper is built")
  class MissingSetter {

    record DtoOnly(String id, String missingOnEntity) {}

    static class EntityOnlyId {

      private String id;

      public EntityOnlyId() {}

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }

      public String getMissingOnEntity() {
        return null;
      }
      // no setMissingOnEntity intentionally
    }

    @Test
    @DisplayName("a paired property without a setter refuses the mapper rather than being dropped")
    void missingSetterRefusesTheMapper() {
      // The target is built through its setters, the first strategy it offers, and forward and
      // into both write through them, so a property they would pass a value to and cannot write is
      // refused where the mapper is built.
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        Telescope.mapperForward(DtoOnly.class, EntityOnlyId.class)
      );
      assertEquals(
        PairingMessages.beanPropertyUnwritable("DtoOnly", "EntityOnlyId", "EntityOnlyId", "missingOnEntity", null),
        refused.getMessage()
      );
    }
  }
}

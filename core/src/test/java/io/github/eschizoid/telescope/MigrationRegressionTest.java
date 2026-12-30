package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.focus.MultiPropLeafAddress;
import io.github.eschizoid.telescope.focus.NullIntermediateInner;
import io.github.eschizoid.telescope.focus.NullIntermediateOuter;
import io.github.eschizoid.telescope.focus.PrimitiveIntTarget;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Mappings and navigations that once misbehaved, each kept by a nested class of its own: a null
 * source, a property reached by name, a null object on a path, and primitive and wrapper values
 * written through generated code.
 */
class MigrationRegressionTest {

  @Nested
  @DisplayName("Mapper.map(null) returns null instead of NPE")
  class MapperNullSafe {

    record SrcRec(String id, String name) {}

    record TgtRec(String id, String name) {}

    @Test
    @DisplayName("a mapper made of a function returns null for a null source")
    void forwardMapperNullReturnsNull() {
      final var mapper = Mapper.create((SrcRec s) -> new TgtRec(s.id(), s.name()), SrcRec.class, TgtRec.class);
      assertNull(mapper.map(null));
    }
  }

  @Nested
  @DisplayName("Telescope.fieldByName(String) on a bean Telescope routes through Beans.fieldLens")
  class FieldByNameBeanDispatch {

    public static class Order {

      private String id;
      private String customerName;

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
    }

    @Test
    @DisplayName("Telescope.ofBean(Order).fieldByName(\"id\").read(order) returns the property value")
    void fieldByNameReadsBeanProperty() {
      final var src = new Order();
      src.setId("o-42");
      src.setCustomerName("alice");
      final var path = Telescope.ofBean(Order.class).<String>fieldByName("id");
      assertEquals("o-42", path.read(src));
    }

    @Test
    @DisplayName("Telescope.ofBean(Order).fieldByName(\"customerName\").update(order, fn) rebuilds via the auto-writer")
    void fieldByNameUpdatesBeanPropertyViaAutoWriter() {
      final var src = new Order();
      src.setId("o-1");
      src.setCustomerName("alice");
      final var updated = Telescope.ofBean(Order.class)
        .<String>fieldByName("customerName")
        .update(src, String::toUpperCase);
      assertEquals("ALICE", updated.getCustomerName());
      // Off-path id is carried over via readProperty during the rebuild.
      assertEquals("o-1", updated.getId());
    }

    record User(String name, int age) {}

    @Test
    @DisplayName("Records still dispatch through Records.fieldLens — backward-compat smoke")
    void fieldByNameOnRecordStillWorks() {
      final var src = new User("bob", 30);
      assertEquals("bob", Telescope.of(User.class).<String>fieldByName("name").read(src));
    }
  }

  @Nested
  @DisplayName("Null intermediate through @BeanFocus codegen — holder-reader path short-circuits, no NPE")
  class NullIntermediateNpeCodegenPath {

    @Test
    @DisplayName("atomic holder-constant Telescope.find(null) yields Optional.empty instead of NPE")
    void atomicHolderConstantFindOnNullSourceIsEmpty() {
      // Direct atomic-Lens access (codegen holder constants are atomic Lens-backed Telescopes)
      // takes the Lens fast-path in Telescope#find. On a null source it must return Optional.empty
      // instead of dispatching the captured getter on a null receiver.
      final var pathToInner = Telescope.ofBean(NullIntermediateOuter.class).field(NullIntermediateOuter::getInner);
      assertEquals(Optional.empty(), pathToInner.find(null));

      // Positive control: a real source with a populated value still flows through unchanged —
      // the null-source guard is gated on `source == null`, not on the result of get(source).
      // assertSame (rather than assertEquals) pins reference-passthrough explicitly so a future
      // defensive-copy optimisation would break this assertion as the behavioural change it is.
      final var populated = new NullIntermediateOuter();
      final var inner = new NullIntermediateInner();
      inner.setName("alice");
      populated.setInner(inner);
      assertSame(inner, pathToInner.find(populated).orElseThrow());
    }

    @Test
    @DisplayName(
      "atomic holder-constant Telescope.read(null) throws NoSuchElementException carrying the first-hop field name"
    )
    void atomicHolderConstantReadOnNullSourceThrowsNoValue() {
      // Telescope#read's contract is NoSuchElementException on a missing focus; null source on
      // the atomic-Lens fast-path resolves to that empty-focus case. The exception message must
      // name the first-hop method so callers can identify which Telescope produced it.
      final var pathToInner = Telescope.ofBean(NullIntermediateOuter.class).field(NullIntermediateOuter::getInner);
      final var thrown = assertThrows(NoSuchElementException.class, () -> pathToInner.read(null));
      final var message = thrown.getMessage();
      assertTrue(
        message != null && message.contains("getInner"),
        () -> "expected message to name the first-hop method 'getInner', got: " + message
      );
    }
  }

  @Nested
  @DisplayName(
    "Null intermediate WRITE through @BeanFocus codegen — multi-hop target path auto-constructs nested intermediates"
  )
  class NullIntermediateWriteCodegenPath {

    @Test
    @DisplayName(
      "setting a focused property on a POPULATED multi-property @BeanFocus intermediate carries every off-path property forward — the guard's non-null arm does not default"
    )
    void setOnPopulatedMultiPropertyIntermediateCarriesOffPathForward() {
      // The fix is a ternary; the null-intermediate tests only exercise the `p == null` arm. This
      // pins the other arm: when the intermediate is already populated the generated lens reads
      // every off-path property off the real previous instance and carries it forward unchanged,
      // overwriting only the focused property. A regression that always took the default arm would
      // silently wipe off-path data on every write and still pass all the null-intermediate tests.
      final var path = Telescope.ofBean(MultiPropLeafAddress.class).field(MultiPropLeafAddress::getCityName);
      final var existing = new MultiPropLeafAddress();
      existing.setCityName("old");
      existing.setCountryName("US");
      existing.setZipCode(90210);
      existing.setActive(true);
      existing.setGrade('A');
      final var updated = path.set(existing, "new");
      assertEquals("new", updated.getCityName(), "focused property is overwritten with the new value");
      assertEquals("US", updated.getCountryName(), "off-path reference is carried forward, not defaulted");
      assertEquals(90210, updated.getZipCode(), "off-path primitive is carried forward, not defaulted");
      assertTrue(updated.isActive(), "off-path boolean is carried forward, not defaulted");
      assertEquals('A', updated.getGrade(), "off-path char is carried forward, not defaulted");
    }
  }

  @Nested
  @DisplayName("Primitive ↔ wrapper through @BeanFocus codegen — generated construct() JLS-default substitutes null")
  class PrimitiveWrapperUnboxCodegenPath {

    @Test
    @DisplayName(
      "setting a primitive @BeanFocus lens to null coalesces to the JLS default instead of NPE (parity with SettersWriter)"
    )
    void setPrimitiveBeanFocusLensToNullUsesJlsDefault() {
      // The generated holder lens rebuild writes the focused value straight into the setter. For a
      // primitive setter a null focus must coalesce to the JLS default rather than NPE on the
      // implicit unbox — matching the runtime SettersWriter, which skips null on primitive setters
      // so the field keeps its JLS default.
      final var bean = new PrimitiveIntTarget();
      bean.setAttemptCount(5);
      final var path = Telescope.ofBean(PrimitiveIntTarget.class).field(PrimitiveIntTarget::getAttemptCount);
      final var updated = assertDoesNotThrow(() -> path.set(bean, null));
      assertEquals(0, updated.getAttemptCount());
    }
  }
}

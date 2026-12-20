package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.jpa.fixtures.Badge;
import io.github.eschizoid.telescope.jpa.fixtures.Car;
import io.github.eschizoid.telescope.jpa.fixtures.Dispatch;
import io.github.eschizoid.telescope.jpa.fixtures.Parcel;
import io.github.eschizoid.telescope.jpa.fixtures.Product;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import io.github.eschizoid.telescope.jpa.fixtures.Slot;
import io.github.eschizoid.telescope.jpa.fixtures.Ticket;
import jakarta.persistence.PersistenceException;
import java.util.function.Supplier;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins that a write Hibernate refuses for breaking a unique constraint is placed on the one
 * property the constraint covers: one the mapping names, and one the database names itself, as it
 * names the constraint of a {@code @Column(unique = true)}, read from its catalog. A constraint
 * over two properties, a column two entities of one table map, a name two open session factories
 * give different properties and every other refused write are placed on none, and a closed
 * factory's constraints are let go.
 */
class UniqueConstraintTest {

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("unique-constraint");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  /**
   * What persisting {@code first}, then {@code second} in a session of its own, is refused with.
   */
  private static PersistenceException refusedTwice(final Supplier<Object> first, final Supplier<Object> second) {
    shop.inSession(session -> {
      session.persist(first.get());
      return null;
    });
    return assertThrows(PersistenceException.class, () ->
      shop.inSession(session -> {
        session.persist(second.get());
        session.flush();
        return null;
      })
    );
  }

  private static Dispatch coded(final String code) {
    final var dispatch = new Dispatch();
    dispatch.setCode(code);
    return dispatch;
  }

  @Test
  @DisplayName("a code the database's own constraint already holds is placed on the property code of Dispatch")
  void aDuplicateOfAnUnnamedConstraintIsPlacedOnItsProperty() {
    final var refused = refusedTwice(() -> coded("D-taken"), () -> coded("D-taken"));
    assertEquals(new ContainerCopy.Unique(Dispatch.class, "code"), ContainerCopy.unique(refused));
  }

  @Test
  @DisplayName("a number a constraint the mapping names already holds is placed on the property number of Badge")
  void aDuplicateOfANamedConstraintIsPlacedOnItsProperty() {
    final var refused = refusedTwice(() -> new Badge("B-1"), () -> new Badge("B-1"));
    assertEquals(new ContainerCopy.Unique(Badge.class, "number"), ContainerCopy.unique(refused));
  }

  @Test
  @DisplayName("a constraint over two properties is placed on none")
  void aConstraintOverTwoPropertiesIsPlacedOnNone() {
    assertNull(ContainerCopy.unique(refusedTwice(() -> new Slot(1, 2), () -> new Slot(1, 2))));
  }

  @Test
  @DisplayName("a column two entities of one table map to different properties is placed on none")
  void aColumnTheEntitiesOfOneTableShareIsPlacedOnNone() {
    assertNull(ContainerCopy.unique(refusedTwice(() -> new Car("P-1"), () -> new Car("P-1"))));
  }

  @Test
  @DisplayName("a foreign key the database refuses is placed on no property")
  void aForeignKeyIsPlacedOnNone() {
    final var refused = assertThrows(PersistenceException.class, () ->
      shop.inSession(session -> {
        final var parcel = new Parcel();
        parcel.setProduct(session.getReference(Product.class, -3L));
        session.persist(parcel);
        session.flush();
        return null;
      })
    );
    assertNull(ContainerCopy.unique(refused));
  }

  @Test
  @DisplayName(
    "a name another open session factory gives another property places nothing, and does again once that one is" +
      " closed"
  )
  void aNameTwoOpenFactoriesGiveIsPlacedOnNoneUntilOneCloses() {
    final var before = HibernateConstraints.open();
    final var registry = new StandardServiceRegistryBuilder()
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:unique-constraint-other;DB_CLOSE_DELAY=-1")
      .applySetting("hibernate.hbm2ddl.auto", "create-drop")
      .build();
    final var other = new MetadataSources(registry)
      .addAnnotatedClass(Ticket.class)
      .buildMetadata()
      .buildSessionFactory();
    final PersistenceException refused;
    try {
      assertEquals(before + 1, HibernateConstraints.open(), "the other factory's constraints are kept");
      refused = refusedTwice(() -> new Badge("B-2"), () -> new Badge("B-2"));
      assertNull(ContainerCopy.unique(refused), "badge_number names a badge's number and a ticket's serial");
    } finally {
      other.close();
    }
    assertEquals(before, HibernateConstraints.open(), "a closed factory's constraints are let go");
    assertEquals(new ContainerCopy.Unique(Badge.class, "number"), ContainerCopy.unique(refused));
  }
}

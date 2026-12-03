package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.jpa.fixtures.Identifiable;
import io.github.eschizoid.telescope.jpa.fixtures.Product;
import io.github.eschizoid.telescope.jpa.fixtures.Warehouse;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import java.util.Arrays;
import org.hibernate.annotations.Cascade;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins which properties the persistence mapping makes a reference an edit resolves by identifier,
 * read from the annotations alone: the association and where it is declared, the cascades that make
 * it create what it is handed instead, and the identifier's name and type as the entity gives it.
 */
class ReferencesTest {

  /** A class whose identifier is on a getter returning a {@code Long}. */
  static class Quay {

    private Long id;

    @Id
    public Long getId() {
      return id;
    }

    public boolean isNew() {
      return id == null;
    }
  }

  /**
   * An entity inheriting that getter while it implements a generic interface declaring it, so the
   * class declares only the bridge javac writes for it, an {@code Object getId()} carrying the
   * getter's annotations, and meets it before the getter.
   */
  @Entity
  static class Dock extends Quay implements Identifiable<Long> {}

  /** An entity whose identifier has two properties. */
  @Entity
  static class Lot {

    @Id
    private Long id;

    @Id
    private Long batch;
  }

  /** Not an entity. */
  static class Plain {

    private Long id;
  }

  /** The associations a reference is read from, and those it is not. */
  @Entity
  @SuppressWarnings("removal")
  static class Holder {

    @ManyToOne
    private Product product;

    @ManyToOne(cascade = CascadeType.PERSIST)
    private Product persisted;

    @ManyToOne(cascade = { CascadeType.MERGE, CascadeType.ALL })
    private Product all;

    @ManyToOne
    @Cascade(org.hibernate.annotations.CascadeType.ALL)
    private Product hibernate;

    @ManyToOne
    @Cascade(org.hibernate.annotations.CascadeType.MERGE)
    private Product merged;

    @OneToOne
    private Product owned;

    @OneToOne(mappedBy = "holder")
    private Product inverse;

    @ManyToOne(targetEntity = Product.class)
    private Object targeted;

    @ManyToOne
    private Plain plain;

    @ManyToOne
    private Lot lot;

    @ManyToOne
    private Warehouse warehouse;

    @ManyToOne
    private Dock dock;

    private Product unannotated;

    private Product read;

    @ManyToOne
    public Product getRead() {
      return read;
    }
  }

  private static ContainerCopy.Reference of(final String property) {
    return References.of(Holder.class, property);
  }

  @Test
  @DisplayName("a many-to-one, an owning one-to-one and one on a getter are references through an EntityManager")
  void referencesAreRead() {
    for (final var property : new String[] { "product", "owned", "read", "merged" }) {
      final var reference = of(property);
      assertEquals(Product.class, reference.entity(), property);
      assertEquals("id", reference.identifier(), property);
      assertEquals(Long.class, reference.identifierType(), property);
      assertEquals(EntityManager.class, reference.resolver(), property);
    }
    assertEquals(Product.class, of("targeted").entity(), "the target entity the annotation names");
  }

  @Test
  @DisplayName("an association that cascades a persist, by JPA or Hibernate, and an inverse one-to-one are none")
  void creatingAndInverseAssociationsAreNone() {
    for (final var property : new String[] { "persisted", "all", "hibernate", "inverse", "unannotated", "plain" }) {
      assertNull(of(property), property);
    }
  }

  @Test
  @DisplayName("an identifier takes the type the entity gives it, past a generic superclass and a bridge method")
  void identifierTypesAreTheEntitys() {
    assertEquals(Long.class, of("warehouse").identifierType());
    assertEquals(
      1,
      Arrays.stream(Dock.class.getDeclaredMethods())
        .filter(m -> m.isBridge() && m.getReturnType() == Object.class && m.isAnnotationPresent(Id.class))
        .count(),
      "the class declares only the bridge, which carries the getter's annotations"
    );
    assertEquals(Long.class, of("dock").identifierType());
  }

  @Test
  @DisplayName("an identifier of several properties names none")
  void aCompositeIdentifierNamesNone() {
    assertNull(of("lot").identifier());
    assertNull(of("lot").identifierType());
  }
}

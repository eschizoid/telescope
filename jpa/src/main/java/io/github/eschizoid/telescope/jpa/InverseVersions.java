package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.internal.Beans;
import java.util.List;

/**
 * Increments the version of an entity whose {@code @OneToMany(mappedBy)} collection a write
 * changed, once per edit. The provider increments an owner's version when a collection the owner
 * maps changes, and a collection {@code mappedBy} names is mapped by its elements, so a change to
 * it alone leaves the owner's version where it was, and two edits made against the same version
 * both pass the version check. A change is one to the collection's members, or to the state of an
 * element written in place; a write that leaves both as they were is none.
 *
 * <p>A collection Hibernate's {@code @OptimisticLock(excluded = false)} includes in the owner's
 * optimistic locking has the owner's version incremented by Hibernate's own flush, which {@link
 * HibernateVersions} sees and adds nothing to. Passed over where Hibernate is absent: the increment
 * is made through Hibernate's session, which {@link HibernateVersions} links.
 */
final class InverseVersions {

  /** Whether Hibernate is on the class path, so {@link HibernateVersions} can be linked. */
  private static final boolean HIBERNATE = LoadStates.present("org.hibernate.collection.spi.PersistentCollection");

  private InverseVersions() {}

  /**
   * Whether a write of collection {@code property} of {@code owner} is one whose change increments
   * the owner's version: the collection is one {@code mappedBy} names, {@code owner} declares a
   * version, and Hibernate is present.
   */
  static boolean tracks(final Object owner, final String property) {
    if (!HIBERNATE) return false;
    final var type = Beans.persistentClassOf(owner);
    return MappedBy.of(type, property) != null && Identifiers.versioned(type);
  }

  /**
   * What a write did to the collection held: whether its members changed, the collection then
   * holding other elements or the same ones in another order, and the held elements it wrote in
   * place, whose own state may have changed.
   *
   * @param members whether the members changed
   * @param inPlace the held elements written in place
   */
  record Change(boolean members, List<Object> inPlace) {
    /** Whether the write may have changed the collection, in its members or in an element. */
    boolean any() {
      return members || !inPlace.isEmpty();
    }
  }

  /** Records that a write did {@code change} to {@code held}, a collection {@link #tracks} took. */
  static void changed(final Object owner, final Object held, final Change change) {
    if (change.any()) HibernateVersions.changed(owner, held, change);
  }
}

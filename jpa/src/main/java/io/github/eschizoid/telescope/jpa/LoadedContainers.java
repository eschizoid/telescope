package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.internal.Beans;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;

/**
 * The container policy this module registers. A same-typed container the persistence provider
 * reports as not loaded is shared rather than copied, so mapping an entity never loads a lazy
 * collection, and never throws for one outside its session; a loaded container is copied as core
 * copies it. A collection of entities {@code into} or {@code patchInto} writes into one the target
 * holds is merged by identifier: a converted element matching a held one by identifier is written
 * into it in place, a new one is added and a held one nothing matches is removed, so a row that did
 * not change is not written. The back-reference of a collection's elements is the property
 * {@code @OneToMany(mappedBy)} names on it, which a write sets to the owner where no adder does and
 * clears on an element it takes out where the owner has no remover. A write that changes the
 * members of such a collection increments its owner's version, which the provider does not do for a
 * collection its elements map. An identifier with a generator and a version are what an edit mapper
 * never writes into an entity it is handed; a version the edit sends is compared with the one that
 * entity holds, and a mismatch refused with a {@code StaleEditException} before anything is
 * written. A many-to-one or an owning one-to-one that cascades no persist is written as a reference
 * to the entity the edit names by identifier, made through {@code EntityManager.getReference}.
 * Every mapper and every generated bridge copies and writes through {@link ContainerCopy}, so the
 * runtime and generated paths take this policy alike.
 *
 * <p>A shared container is the provider's own. Reading it after its session has closed throws, as
 * reading the entity's property would: the policy changes when a collection loads, not whether
 * reading it can fail.
 *
 * <p>The merge needs elements converted by a conversion that can write one element into another in
 * place: a pair the mapper converts property by property, or the mapper of a {@code via} row.
 * Elements converted by a class or methods written by hand are written as core writes them, cleared
 * and refilled.
 *
 * <p>Active only where {@code jakarta.persistence} is on the class path; elsewhere it is passed
 * over and the standard policy applies.
 *
 * <p>Public only because {@link ServiceLoader} instantiates it; not called directly.
 */
public final class LoadedContainers implements ContainerCopy.Policy {

  /** Whether Hibernate, whose mapping {@link HibernateConstraints} reads, is on the class path. */
  private static final boolean HIBERNATE = LoadStates.present("org.hibernate.exception.ConstraintViolationException");

  /** Called by {@link ServiceLoader}. */
  public LoadedContainers() {}

  @Override
  public Object copy(final Object source, final Class<?> declared) {
    return LoadStates.loaded(source) ? ContainerCopy.standardCopy(source, declared) : source;
  }

  @Override
  public void refill(final ContainerCopy.Refill refill) {
    final var tracked = InverseVersions.tracks(refill.owner(), refill.property());
    final var change = IdMerge.refill(refill, tracked);
    if (tracked) InverseVersions.changed(refill.owner(), refill.held(), change);
  }

  @Override
  public Object check(final ContainerCopy.Refill refill) {
    return IdMerge.check(refill);
  }

  @Override
  public String backReference(final Class<?> owner, final String property) {
    return MappedBy.of(owner, property);
  }

  @Override
  public boolean generated(final Class<?> owner, final String property) {
    return Identifiers.generated(owner, property);
  }

  @Override
  public boolean version(final Class<?> owner, final String property) {
    return Identifiers.version(owner, property);
  }

  @Override
  public Object identifier(final Object entity) {
    final var identifier = Identifiers.of(Beans.persistentClassOf(entity));
    return identifier == Identifiers.NONE ? null : identifier.of(entity);
  }

  @Override
  public RuntimeException staleVersion(
    final Object entity,
    final Object held,
    final Object sent,
    final String message
  ) {
    return StaleEdits.refusal(entity, held, sent, message);
  }

  @Override
  public ContainerCopy.Reference reference(final Class<?> owner, final String property) {
    return References.of(owner, property);
  }

  @Override
  public boolean manages(final Object resolver, final Class<?> entity) {
    return References.manages(resolver, entity);
  }

  @Override
  public Object resolve(final Object resolver, final Class<?> entity, final Object identifier) {
    return References.resolve(resolver, entity, identifier);
  }

  @Override
  public Set<Object> missing(final Object resolver, final Class<?> entity, final Map<Object, Object> references) {
    return References.missing(resolver, entity, references);
  }

  @Override
  public void changed(
    final Object owner,
    final String property,
    final Object collection,
    final boolean members,
    final List<Object> inPlace
  ) {
    if (InverseVersions.tracks(owner, property)) InverseVersions.changed(
      owner,
      collection,
      new IdMerge.Change(members, List.copyOf(inPlace))
    );
  }

  @Override
  public boolean writable(final Object container) {
    return MANAGED.get(container.getClass());
  }

  @Override
  public boolean orderStored(final Class<?> owner, final String property) {
    return OrderColumns.of(owner, property);
  }

  @Override
  public boolean reorderable(final Class<?> owner, final String property) {
    return !JoinTableOrder.of(owner, property);
  }

  @Override
  public boolean replaceable(final Class<?> owner, final String property) {
    return !Entities.managed(owner, property);
  }

  /**
   * Whether a class is a collection Hibernate manages, named rather than linked: one implementing
   * its {@code PersistentCollection}, anywhere above it.
   */
  private static final ClassValue<Boolean> MANAGED = new ClassValue<>() {
    @Override
    protected Boolean computeValue(final Class<?> type) {
      for (var each = type; each != null; each = each.getSuperclass()) {
        for (final var implemented : each.getInterfaces()) {
          if (managed(implemented)) return true;
        }
      }
      return false;
    }

    private boolean managed(final Class<?> type) {
      if (type.getName().equals("org.hibernate.collection.spi.PersistentCollection")) return true;
      for (final var above : type.getInterfaces()) if (managed(above)) return true;
      return false;
    }
  };

  @Override
  public ContainerCopy.Unique unique(final Throwable failure) {
    return HIBERNATE ? HibernateConstraints.of(failure) : null;
  }

  @Override
  public boolean active() {
    return LoadStates.AVAILABLE;
  }
}

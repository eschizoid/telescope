package io.github.eschizoid.telescope.jpa;

import jakarta.persistence.LockModeType;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import org.hibernate.SessionEventListener;
import org.hibernate.collection.spi.PersistentCollection;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.proxy.HibernateProxy;

/**
 * The increment {@link InverseVersions} records, made through the Hibernate session holding the
 * collection. A changed owner is remembered, and at the end of the session's next flush, once
 * Hibernate has written the owner's own columns, it is locked with {@link
 * LockModeType#PESSIMISTIC_FORCE_INCREMENT}, which writes the next version at once. Hibernate
 * upgrades a lock only to a stronger mode, and holds an entity its flush updated, or one already
 * incremented, at a mode as strong, so an owner whose own columns changed is incremented by its
 * UPDATE alone, and each owner once per transaction. Nothing is flushed in a transaction that rolls
 * back, so its owner keeps the version the database holds.
 *
 * <p>Linked only once {@link InverseVersions} has found Hibernate on the class path. Nothing is
 * recorded for a collection no session holds, such as one a new entity holds, nor for an owner the
 * session does not manage.
 */
final class HibernateVersions {

  /** The listener of each session that has an owner to increment at its next flush. */
  private static final Map<SessionImplementor, Owners> OWNERS = Collections.synchronizedMap(new WeakHashMap<>());

  private HibernateVersions() {}

  /** Records {@code owner} for its session's next flush where the change wrote anything. */
  static void changed(final Object owner, final Object held, final InverseVersions.Change change) {
    if (!(held instanceof PersistentCollection<?> collection)) return;
    if (!(collection.getSession() instanceof SessionImplementor session) || !session.isOpen()) return;
    final var context = session.getPersistenceContextInternal();
    final var entity = implementation(owner);
    final var entry = context.getEntry(entity);
    if (entry == null) return;
    if (!change.members() && !anyDirty(session, change.inPlace())) return;
    OWNERS.computeIfAbsent(session, Owners::listening).add(entity);
  }

  /** Whether the state of any of {@code elements} differs from the state the session loaded. */
  private static boolean anyDirty(final SessionImplementor session, final List<Object> elements) {
    final var context = session.getPersistenceContextInternal();
    for (final var element : elements) {
      final var held = implementation(element);
      final var entry = context.getEntry(held);
      if (entry == null || entry.getLoadedState() == null) return true;
      final var persister = entry.getPersister();
      final var dirty = persister.findDirty(persister.getValues(held), entry.getLoadedState(), held, session);
      if (dirty != null && dirty.length > 0) return true;
    }
    return false;
  }

  /** The entity {@code value} stands for, where it is a proxy, else {@code value}. */
  private static Object implementation(final Object value) {
    return value instanceof HibernateProxy proxy ? proxy.getHibernateLazyInitializer().getImplementation() : value;
  }

  /**
   * The owners one session increments at the end of its next flush. It holds its session weakly, as
   * the map holding it does.
   */
  private static final class Owners implements SessionEventListener {

    private static final long serialVersionUID = 1L;

    private final transient WeakReference<SessionImplementor> session;
    private final transient Set<Object> owners = Collections.newSetFromMap(new IdentityHashMap<>());

    private Owners(final SessionImplementor session) {
      this.session = new WeakReference<>(session);
    }

    static Owners listening(final SessionImplementor session) {
      final var owners = new Owners(session);
      session.addEventListeners(owners);
      return owners;
    }

    void add(final Object owner) {
      owners.add(owner);
    }

    @Override
    public void flushEnd(final int numberOfEntities, final int numberOfCollections) {
      final var current = session.get();
      if (owners.isEmpty() || current == null || !current.isOpen()) return;
      final var due = new ArrayList<>(owners);
      owners.clear();
      if (!current.isTransactionInProgress()) return;
      for (final var owner : due)
        if (current.contains(owner)) current.lock(owner, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    }
  }
}

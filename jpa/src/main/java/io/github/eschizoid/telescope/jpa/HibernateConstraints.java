package io.github.eschizoid.telescope.jpa;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.spi.BootstrapContext;
import org.hibernate.engine.jdbc.connections.spi.JdbcConnectionAccess;
import org.hibernate.engine.jdbc.spi.JdbcServices;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.integrator.spi.Integrator;
import org.hibernate.mapping.PersistentClass;
import org.hibernate.mapping.Selectable;
import org.hibernate.service.spi.SessionFactoryServiceRegistry;

/**
 * The unique constraints a refused write can be placed on, each by its name, with the one property
 * of one entity whose columns it covers, kept for each session factory from when it is built until
 * it is closed. A constraint the mapping names, a {@code @Table} unique constraint or unique index,
 * is read from the mapping the factory is built from. One the database names itself, as it names
 * the constraint of a {@code @Column(unique = true)}, is read from the database's own catalog of
 * unique indexes on the entities' tables, the first time a refusal names a constraint the mapping
 * does not: an index whose columns are those of exactly one property. A constraint covering columns
 * of several properties, or of a column several properties share, as a table holding a hierarchy of
 * entities does, and a name two entities of one factory give, are not kept, and neither is a name
 * two open factories place on different properties, so a refusal of any of them is left to the
 * application.
 *
 * <p>Hibernate reports the name the database gives in its refusal, which some databases qualify by
 * schema or follow with the index enforcing it, so a refusal is placed on a constraint where one of
 * the words it names, less any qualifier, is the name of a kept one; names are unique within a
 * schema, so no other constraint answers to it.
 *
 * <p>Registered with Hibernate through {@code ServiceLoader}; with {@code HibernateVersions}, one
 * of the classes of the module linking Hibernate, loaded by Hibernate alone.
 */
public final class HibernateConstraints implements Integrator {

  /** The table of one entity, and each of its properties by the set of its column names. */
  private record Mapped(
    Class<?> entity,
    String catalog,
    String schema,
    String table,
    Map<Set<String>, String> byColumns
  ) {}

  /** The constraints of one session factory, and whether its database's catalog is read yet. */
  private static final class Registry {

    private final Object factory;
    private final JdbcConnectionAccess connections;
    private final List<Mapped> tables;
    // Each constraint's name, lower-cased, with the entity and property it covers.
    private final Map<String, ContainerCopy.Unique> byName = new ConcurrentHashMap<>();
    // Names two entities give, which name neither.
    private final Set<String> ambiguous = ConcurrentHashMap.newKeySet();
    private volatile boolean read;

    Registry(final Object factory, final JdbcConnectionAccess connections, final List<Mapped> tables) {
      this.factory = factory;
      this.connections = connections;
      this.tables = tables;
    }

    void record(final String name, final ContainerCopy.Unique unique) {
      final var key = name.toLowerCase(Locale.ROOT);
      final var held = byName.putIfAbsent(key, unique);
      if (held != null && !held.equals(unique)) ambiguous.add(key);
    }

    /** The constraint {@code key} names here, {@link #AMBIGUOUS} where it names two, or null. */
    ContainerCopy.Unique named(final String key) {
      if (ambiguous.contains(key)) return AMBIGUOUS;
      return byName.get(key);
    }

    /**
     * Records every unique index the database's catalog holds on an entity's table whose columns
     * are those of one of its properties, once.
     */
    synchronized void readCatalog() {
      if (read) return;
      try {
        final var connection = connections.obtainConnection();
        try {
          final var catalog = connection.getMetaData();
          for (final var mapped : tables) {
            final var indexes = new HashMap<String, Set<String>>();
            final var table = mapped.table();
            for (final var spelled : List.of(table, table.toUpperCase(Locale.ROOT), table.toLowerCase(Locale.ROOT))) {
              try (var rows = catalog.getIndexInfo(mapped.catalog(), mapped.schema(), spelled, true, true)) {
                while (rows.next()) {
                  final var index = rows.getString("INDEX_NAME");
                  final var column = rows.getString("COLUMN_NAME");
                  if (index == null || column == null) continue;
                  indexes.computeIfAbsent(index, unused -> new HashSet<>()).add(column.toLowerCase(Locale.ROOT));
                }
              }
              if (!indexes.isEmpty()) break;
            }
            for (final var index : indexes.entrySet()) {
              final var property = mapped.byColumns().get(index.getValue());
              if (property != null) record(index.getKey(), new ContainerCopy.Unique(mapped.entity(), property));
            }
          }
        } finally {
          connections.releaseConnection(connection);
        }
        read = true;
      } catch (final SQLException unread) {
        // A catalog that cannot be read places nothing, and is read again on the next refusal.
      }
    }
  }

  /** Stands for a name that places a refusal on more than one property. */
  private static final ContainerCopy.Unique AMBIGUOUS = new ContainerCopy.Unique(Object.class, "");

  /** The constraints of each session factory that is open. */
  private static final List<Registry> OPEN = new CopyOnWriteArrayList<>();

  /** Called by {@code ServiceLoader}. */
  public HibernateConstraints() {}

  @Override
  public void integrate(
    final Metadata metadata,
    final BootstrapContext context,
    final SessionFactoryImplementor factory
  ) {
    final var tables = new ArrayList<Mapped>();
    final var named = new ArrayList<Map.Entry<String, ContainerCopy.Unique>>();
    for (final var entity : metadata.getEntityBindings()) {
      final var type = entity.getMappedClass();
      if (type == null) continue;
      final var byColumns = byColumns(entity);
      final var table = entity.getTable();
      tables.add(new Mapped(type, table.getCatalog(), table.getSchema(), table.getName(), byColumns));
      for (final var unique : table.getUniqueKeys().values()) {
        named(named, unique.getName(), type, byColumns, unique.getColumns());
      }
      for (final var index : table.getIndexes().values()) {
        if (index.isUnique()) named(named, index.getName(), type, byColumns, index.getSelectables());
      }
    }
    final var connections = context.getServiceRegistry().requireService(JdbcServices.class);
    final Object key = factory;
    final var registry = new Registry(key, connections.getBootstrapJdbcConnectionAccess(), List.copyOf(tables));
    for (final var entry : named) registry.record(entry.getKey(), entry.getValue());
    OPEN.add(registry);
  }

  @Override
  public void disintegrate(final SessionFactoryImplementor factory, final SessionFactoryServiceRegistry services) {
    final Object key = factory;
    OPEN.removeIf(registry -> registry.factory == key);
  }

  /** How many session factories the constraints of are kept, for a test to watch them closed. */
  static int open() {
    return OPEN.size();
  }

  /**
   * Each property of {@code entity} with columns of its own, by its columns' names, lower-cased; a
   * set of columns two properties share, as the entities of one table do, places nothing.
   */
  private static Map<Set<String>, String> byColumns(final PersistentClass entity) {
    final var byColumns = new HashMap<Set<String>, String>();
    final var shared = new HashSet<Set<String>>();
    for (final var property : entity.getPropertyClosure()) {
      final var columns = names(property.getSelectables());
      if (columns.isEmpty()) continue;
      if (byColumns.putIfAbsent(columns, property.getName()) != null) shared.add(columns);
    }
    shared.forEach(byColumns::remove);
    return byColumns;
  }

  private static Set<String> names(final List<? extends Selectable> selectables) {
    final var names = new HashSet<String>();
    for (final var selectable : selectables) {
      if (selectable.isFormula()) return Set.of();
      names.add(selectable.getText().toLowerCase(Locale.ROOT));
    }
    return names;
  }

  private static void named(
    final List<Map.Entry<String, ContainerCopy.Unique>> named,
    final String name,
    final Class<?> entity,
    final Map<Set<String>, String> byColumns,
    final List<? extends Selectable> columns
  ) {
    if (name == null) return;
    final var property = byColumns.get(names(columns));
    if (property != null) named.add(Map.entry(name, new ContainerCopy.Unique(entity, property)));
  }

  /**
   * The unique constraint {@code failure}, or an exception it was caused by, reports Hibernate
   * refused a write for, where Hibernate names it and an open session factory keeps it; null
   * otherwise.
   */
  static ContainerCopy.Unique of(final Throwable failure) {
    for (var cause = failure; cause != null; cause = cause.getCause()) {
      if (!(cause instanceof ConstraintViolationException violation)) continue;
      if (violation.getKind() != ConstraintViolationException.ConstraintKind.UNIQUE) return null;
      final var name = violation.getConstraintName();
      if (name == null) return null;
      final var found = named(name);
      if (found != null) return found == AMBIGUOUS ? null : found;
      for (final var registry : OPEN) registry.readCatalog();
      final var read = named(name);
      return read == AMBIGUOUS ? null : read;
    }
    return null;
  }

  /**
   * The kept constraint one of the words of {@code reported}, unqualified, names in the open
   * session factories, {@link #AMBIGUOUS} where it names more than one property, or null.
   */
  private static ContainerCopy.Unique named(final String reported) {
    for (final var word : reported.split("\\s+")) {
      final var key = word.substring(word.lastIndexOf('.') + 1).replace("\"", "").toLowerCase(Locale.ROOT);
      ContainerCopy.Unique found = null;
      for (final var registry : OPEN) {
        final var unique = registry.named(key);
        if (unique == null) continue;
        if (unique == AMBIGUOUS || (found != null && !found.equals(unique))) return AMBIGUOUS;
        found = unique;
      }
      if (found != null) return found;
    }
    return null;
  }
}

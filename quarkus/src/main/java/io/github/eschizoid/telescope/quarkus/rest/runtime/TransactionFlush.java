package io.github.eschizoid.telescope.quarkus.rest.runtime;

/**
 * Flushes the persistence contexts joined to the current transaction, so what is mapped inside it
 * carries what the commit writes: a version the flush increments and an identifier it generates.
 * The interceptor looks the implementation up as a bean and names no persistence type itself, so an
 * application without Hibernate ORM, where the build registers no implementation, links none of the
 * persistence API.
 */
public interface TransactionFlush {
  /** Flushes every persistence context joined to the transaction active on this thread. */
  void flush();
}

package io.github.eschizoid.telescope.quarkus.rest.runtime;

import io.quarkus.arc.InjectableBean;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

/**
 * Flushes the entity manager of every active persistence unit that has joined the current
 * transaction. The build registers it only where Hibernate ORM is present.
 */
public class EntityManagerFlush implements TransactionFlush {

  private final Instance<EntityManager> managers;

  /**
   * @param managers the entity managers of every persistence unit
   */
  @Inject
  public EntityManagerFlush(@Any final Instance<EntityManager> managers) {
    this.managers = managers;
  }

  @Override
  public void flush() {
    for (final var handle : managers.handles()) {
      if (handle.getBean() instanceof InjectableBean<?> bean && !bean.checkActive().value()) continue;
      handle.get().flush();
    }
  }
}

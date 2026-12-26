package io.github.eschizoid.telescope.quarkus.tests.stale;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * PATCHes a counter through an updater, in the transaction the call runs in, refusing a change made
 * against a version the counter no longer holds, and raises an optimistic-locking failure of its
 * own, as a flush past that check would.
 */
@Path("/counters")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class Counters {

  static final Updater<CounterChanges, Counter> CHANGES = apply(CounterChanges.class)
    .to(Counter.class)
    .ignoring(CounterChanges::version);

  @Inject
  EntityManager entityManager;

  @PATCH
  @Path("{id}")
  @Transactional
  public Counter change(@PathParam("id") final long id, final CounterChanges changes) {
    final var counter = entityManager.find(Counter.class, id);
    if (changes.version() != null && !changes.version().equals(counter.getVersion())) {
      throw new StaleEditException(counter, counter.getVersion(), changes.version());
    }
    return CHANGES.update(counter, changes);
  }

  @POST
  @Path("{id}/flush")
  public Counter flush(@PathParam("id") final long id) {
    throw new OptimisticLockException("Row was updated or deleted by another transaction");
  }
}

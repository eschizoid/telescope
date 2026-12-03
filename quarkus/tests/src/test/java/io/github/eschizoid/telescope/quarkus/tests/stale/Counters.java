package io.github.eschizoid.telescope.quarkus.tests.stale;

import static io.github.eschizoid.telescope.Telescope.edits;

import io.github.eschizoid.telescope.conversion.EditMapper;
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
 * PATCHes a counter through an edit mapper, in the transaction the call runs in, and raises an
 * optimistic-locking failure of its own, as a flush past the version check would.
 */
@Path("/counters")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class Counters {

  static final EditMapper<CounterChanges, Counter> EDITS = edits(CounterChanges.class, Counter.class);

  @Inject
  EntityManager entityManager;

  @PATCH
  @Path("{id}")
  @Transactional
  public Counter change(@PathParam("id") final long id, final CounterChanges changes) {
    return EDITS.patchInto(entityManager.find(Counter.class, id), changes);
  }

  @POST
  @Path("{id}/flush")
  public Counter flush(@PathParam("id") final long id) {
    throw new OptimisticLockException("Row was updated or deleted by another transaction");
  }
}

package io.github.eschizoid.telescope.quarkus.tests.transactions;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/** Mapped resource methods whose transaction their class declares. */
@Path("/class-orders")
@Transactional
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ClassOrders {

  @Inject
  EntityManager entityManager;

  @PATCH
  @Path("{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order change(@PathParam("number") final String number, final OrderChanges changes) {
    return OrderMappers.EDITS.patchInto(find(number), changes);
  }

  @GET
  @Path("{number}")
  @TelescopeResponse(to = OrderDto.class)
  public Order order(@PathParam("number") final String number) {
    return find(number);
  }

  private Order find(final String number) {
    return entityManager
      .createQuery("select o from Order o where o.number = :number", Order.class)
      .setParameter("number", number)
      .getSingleResult();
  }
}

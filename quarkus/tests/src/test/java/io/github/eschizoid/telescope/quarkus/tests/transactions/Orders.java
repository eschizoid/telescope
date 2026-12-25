package io.github.eschizoid.telescope.quarkus.tests.transactions;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Updater;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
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
import java.util.concurrent.CompletionStage;

/**
 * Resource methods that map an order to its response themselves, through the beans of the two
 * mapper fields, each one where the jpa module's README says to map, and each of those beside one
 * that maps where it says not to.
 */
@Path("/orders")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class Orders {

  @Inject
  EntityManager entityManager;

  @Inject
  EditMapper<OrderChanges, Order> edits;

  @Inject
  Updater<DeliveryChange, Order> changes;

  @Inject
  Mapper<Order, OrderDto> dto;

  /** Maps inside the transaction, which loads the lazy customer and lines. */
  @GET
  @Path("{number}")
  @Transactional
  public OrderDto order(@PathParam("number") final String number) {
    return dto.map(find(number));
  }

  /** Maps after the transaction that read the order has ended. */
  @GET
  @Path("{number}/after")
  public OrderDto after(@PathParam("number") final String number) {
    return dto.map(QuarkusTransaction.requiringNew().call(() -> find(number)));
  }

  /**
   * Writes the change, flushes it, then maps, so the answer carries the version the flush wrote.
   */
  @PATCH
  @Path("{number}")
  @Transactional
  public OrderDto change(@PathParam("number") final String number, final OrderChanges changes) {
    final var order = edits.patchInto(find(number), changes);
    entityManager.flush();
    return dto.map(order);
  }

  /** Writes the change and maps it before the transaction's own flush. */
  @PATCH
  @Path("{number}/unflushed")
  @Transactional
  public OrderDto changeUnflushed(@PathParam("number") final String number, final OrderChanges changes) {
    return dto.map(edits.patchInto(find(number), changes));
  }

  /** Writes the change through the updater and maps it before the transaction's own flush. */
  @PATCH
  @Path("{number}/updated-unflushed")
  @Transactional
  public OrderDto updateUnflushed(@PathParam("number") final String number, final DeliveryChange sent) {
    return dto.map(changes.update(find(number), sent));
  }

  /**
   * Maps a value that arrives after the method returned in the stage it arrives in, where Mutiny's
   * context propagation installs the method's transaction.
   */
  @GET
  @Path("{number}/uni")
  @Blocking
  @Transactional
  @CompletesAfterReturn
  public Uni<OrderDto> uni(@PathParam("number") final String number) {
    return Uni.createFrom().completionStage(AfterReturn.later(find(number))).map(dto::map);
  }

  /** Maps a value that arrives after the method returned on a thread that holds no transaction. */
  @GET
  @Path("{number}/later")
  @Blocking
  @Transactional
  @CompletesAfterReturn
  public CompletionStage<OrderDto> later(@PathParam("number") final String number) {
    return AfterReturn.later(find(number)).thenApply(dto::map);
  }

  private Order find(final String number) {
    return entityManager
      .createQuery("select o from Order o where o.number = :number", Order.class)
      .setParameter("number", number)
      .getSingleResult();
  }
}

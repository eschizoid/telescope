package io.github.eschizoid.telescope.quarkus.tests.transactions;

import io.github.eschizoid.telescope.quarkus.rest.TelescopeResponse;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.SystemException;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.eclipse.microprofile.context.ThreadContext;
import org.jboss.resteasy.reactive.RestResponse;

/** Mapped resource methods, each in a transaction of its own, one per return shape. */
@Path("/orders")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class Orders {

  @Inject
  EntityManager entityManager;

  @Inject
  TransactionManager transactions;

  @Inject
  ThreadContext threadContext;

  @PATCH
  @Path("{number}")
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public Order change(@PathParam("number") final String number, final OrderChanges changes) {
    return OrderMappers.EDITS.patchInto(find(number), changes);
  }

  @PATCH
  @Path("{number}/rollback")
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public Order rolledBack(@PathParam("number") final String number, final OrderChanges changes) throws SystemException {
    final var order = OrderMappers.EDITS.patchInto(find(number), changes);
    transactions.setRollbackOnly();
    return order;
  }

  @GET
  @Path("{number}")
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public Order order(@PathParam("number") final String number) {
    return find(number);
  }

  @GET
  @Path("{number}/optional")
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public Optional<Order> optional(@PathParam("number") final String number) {
    return Optional.of(find(number));
  }

  @GET
  @Path("{number}/response")
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public RestResponse<Order> response(@PathParam("number") final String number) {
    return RestResponse.ResponseBuilder.ok(find(number)).header("X-Order", number).build();
  }

  @GET
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public List<Order> orders() {
    return entityManager.createQuery("select o from Order o order by o.number", Order.class).getResultList();
  }

  @GET
  @Path("{number}/uni")
  @Blocking
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public Uni<Order> uni(@PathParam("number") final String number) {
    return Uni.createFrom().item(find(number)).emitOn(Infrastructure.getDefaultWorkerPool());
  }

  @GET
  @Path("{number}/stage")
  @Blocking
  @Transactional
  @TelescopeResponse(to = OrderDto.class)
  public CompletionStage<Order> stage(@PathParam("number") final String number) {
    return CompletableFuture.completedFuture(find(number));
  }

  @GET
  @Path("{number}/later")
  @Blocking
  @Transactional
  @CompletesAfterReturn
  @TelescopeResponse(to = OrderDto.class)
  public CompletionStage<Order> later(@PathParam("number") final String number) {
    return AfterReturn.later(fetched(number));
  }

  @PATCH
  @Path("{number}/later")
  @Blocking
  @Transactional
  @CompletesAfterReturn
  @TelescopeResponse(to = OrderDto.class)
  public CompletionStage<Order> changeLater(@PathParam("number") final String number, final OrderChanges changes) {
    return AfterReturn.later(OrderMappers.EDITS.patchInto(fetched(number), changes));
  }

  @GET
  @Path("{number}/later-lazy")
  @Blocking
  @Transactional
  @CompletesAfterReturn
  @TelescopeResponse(to = OrderDto.class)
  public CompletionStage<Order> laterLazy(@PathParam("number") final String number) {
    return AfterReturn.later(find(number));
  }

  @GET
  @Path("{number}/later-uni")
  @Blocking
  @Transactional
  @CompletesAfterReturn
  @TelescopeResponse(to = OrderDto.class)
  public Uni<Order> laterUni(@PathParam("number") final String number) {
    return Uni.createFrom().completionStage(AfterReturn.later(find(number)));
  }

  @GET
  @Path("{number}/later-captured")
  @Blocking
  @Transactional
  @CompletesAfterReturn
  @TelescopeResponse(to = OrderDto.class)
  public CompletionStage<Order> laterCaptured(@PathParam("number") final String number) {
    return threadContext.withContextCapture(AfterReturn.later(find(number)));
  }

  /**
   * The order with its customer and lines loaded, so a response mapped after the transaction reads
   * them.
   */
  private Order fetched(final String number) {
    return entityManager
      .createQuery(
        "select o from Order o join fetch o.customer join fetch o.lines where o.number = :number",
        Order.class
      )
      .setParameter("number", number)
      .getSingleResult();
  }

  private Order find(final String number) {
    return entityManager
      .createQuery("select o from Order o where o.number = :number", Order.class)
      .setParameter("number", number)
      .getSingleResult();
  }
}

package io.github.eschizoid.telescope.quarkus.rest.runtime;

import io.quarkus.arc.Arc;
import io.smallrye.mutiny.Uni;
import jakarta.annotation.Priority;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.transaction.Status;
import jakarta.transaction.SystemException;
import jakarta.transaction.Transaction;
import jakarta.transaction.TransactionManager;
import java.util.Arrays;
import java.util.concurrent.CompletionStage;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.server.core.CurrentRequestManager;
import org.jboss.resteasy.reactive.server.core.ResteasyReactiveRequestContext;

/**
 * Maps a mapped resource method's response inside the transaction the method runs in, while its
 * persistence context is open, so a response type that reads a lazy association reads it there. The
 * persistence contexts joined to the transaction are flushed first, while it is active, so the
 * mapped value carries what the commit writes: a version the flush increments and an identifier it
 * generates. The mapped value is left on the request for {@link TelescopeResponseFilter}, which
 * writes it in place of mapping the value again; the method still returns what it returned.
 *
 * <p>Its priority places it inside the interceptor of {@code @Transactional}, which runs at {@code
 * PLATFORM_BEFORE + 200}, and outside every interceptor of the application, so it maps the value
 * the transaction's own call returns.
 *
 * <p>A value is mapped here only on a thread the open transaction is associated with, since the
 * persistence contexts can be flushed and read only there. A value a {@code Uni} or {@code
 * CompletionStage} completes with is mapped where it arrives: on the calling thread when it is
 * already there as the method returns, and on another thread when context propagation installs the
 * transaction there, as it does for a {@code Uni}. Once the method returns, the interceptor of
 * {@code @Transactional} suspends the transaction from the calling thread and keeps it open until
 * the value arrives, so a value that arrives later on a thread without it, as a plain {@code
 * CompletableFuture} completed elsewhere does, is not mapped here; the response filter maps it
 * after the transaction has ended.
 *
 * <p>It maps only the method the request is being handled by, and only while a transaction is open;
 * any other call, a Java caller's outside a request among them, is passed through, and its value
 * mapped where the response filter writes it.
 */
@MappedInTransaction
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 300)
public class MappingInsideTransaction {

  private final TelescopeRestEndpoints endpoints;
  private final TransactionManager transactions;
  private final Instance<TransactionFlush> flushes;

  /**
   * @param endpoints the mappings resolved at startup
   * @param transactions the transaction manager the method's transaction is read from
   * @param flushes the flush of the persistence contexts, where the application has any
   */
  @Inject
  public MappingInsideTransaction(
    final TelescopeRestEndpoints endpoints,
    final TransactionManager transactions,
    final Instance<TransactionFlush> flushes
  ) {
    this.endpoints = endpoints;
    this.transactions = transactions;
    this.flushes = flushes;
  }

  /**
   * Runs the method, then maps its value inside its transaction.
   *
   * @param invocation the call
   * @return what the method returned, or for a {@code Uni} or {@code CompletionStage} one that
   *     completes with the same value once it has arrived, and been mapped where the transaction is
   *     on its thread
   * @throws Exception what the method throws
   */
  @AroundInvoke
  public Object mapInside(final InvocationContext invocation) throws Exception {
    final var returned = invocation.proceed();
    if (returned == null) return null;
    final var transaction = current();
    if (!open(transaction) || !Arc.container().requestContext().isActive()) return returned;
    final var request = CurrentRequestManager.get();
    if (request == null) return returned;
    final var info = request.getResteasyReactiveResourceInfo();
    if (
      info == null ||
      !info.getResourceClass().isInstance(invocation.getTarget()) ||
      !info.getName().equals(invocation.getMethod().getName()) ||
      !Arrays.equals(info.getParameterTypes(), invocation.getMethod().getParameterTypes())
    ) return returned;
    final var mapping = endpoints.response(info.getMethodId());
    if (mapping == null) return returned;
    if (returned instanceof CompletionStage<?> stage) return stage.thenApply(value -> {
      map(request, mapping, transaction, value);
      return value;
    });
    if (returned instanceof Uni<?> uni) return uni.invoke(value -> map(request, mapping, transaction, value));
    map(request, mapping, transaction, returned);
    return returned;
  }

  /**
   * Flushes the persistence contexts while the transaction is active, then maps the value the
   * method returned and leaves it on the request. A {@code RestResponse} is mapped by its entity,
   * and one with no entity is passed through, as is a value on a thread the open transaction is not
   * associated with.
   */
  private void map(
    final ResteasyReactiveRequestContext request,
    final ResolvedBody mapping,
    final Transaction transaction,
    final Object returned
  ) {
    final var value = returned instanceof RestResponse<?> response ? response.getEntity() : returned;
    if (value == null || !transaction.equals(current()) || !open(transaction)) return;
    if (status(transaction) == Status.STATUS_ACTIVE) for (final var flush : flushes) flush.flush();
    request.setProperty(
      TelescopeResponseFilter.MAPPED,
      new TelescopeResponseFilter.Mapped(value, mapping.apply(value))
    );
  }

  /** The transaction associated with the calling thread, or {@code null}. */
  private Transaction current() {
    try {
      return transactions.getTransaction();
    } catch (final SystemException unknown) {
      throw new IllegalStateException(unknown);
    }
  }

  private static int status(final Transaction transaction) {
    try {
      return transaction.getStatus();
    } catch (final SystemException unknown) {
      throw new IllegalStateException(unknown);
    }
  }

  /**
   * Whether the transaction's persistence context is open: it is active, or marked for rollback and
   * not yet ended. A transaction marked for rollback is not flushed, since nothing it holds is
   * written.
   */
  private static boolean open(final Transaction transaction) {
    if (transaction == null) return false;
    final var status = status(transaction);
    return status == Status.STATUS_ACTIVE || status == Status.STATUS_MARKED_ROLLBACK;
  }
}

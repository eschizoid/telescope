package io.github.eschizoid.telescope.quarkus.tests.transactions;

import jakarta.annotation.Priority;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import java.util.concurrent.CompletableFuture;

/**
 * Completes the stage a method returns through {@link #later} on a thread of its own, once every
 * interceptor of the call has returned. Its priority places it outside the interceptor of {@code
 * Transactional}, which by then has suspended the transaction from the calling thread: the value
 * arrives after the method returned, on a new thread that holds no transaction unless context
 * propagation installs one around a callback.
 */
@CompletesAfterReturn
@Interceptor
@Priority(Interceptor.Priority.PLATFORM_BEFORE + 100)
public class AfterReturn {

  private static final ThreadLocal<Runnable> PENDING = new ThreadLocal<>();

  /** A stage that completes with {@code value} once the call has returned. */
  public static <T> CompletableFuture<T> later(final T value) {
    final var stage = new CompletableFuture<T>();
    PENDING.set(() -> stage.complete(value));
    return stage;
  }

  @AroundInvoke
  public Object complete(final InvocationContext invocation) throws Exception {
    try {
      return invocation.proceed();
    } finally {
      final var pending = PENDING.get();
      PENDING.remove();
      if (pending != null) Thread.ofPlatform().start(pending);
    }
  }
}

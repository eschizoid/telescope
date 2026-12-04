package io.github.eschizoid.telescope.spring.web;

import java.lang.reflect.Method;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.interceptor.TransactionAttributeSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.ClassUtils;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Maps a mapped handler's return value inside the transaction the handler runs in, while its
 * persistence context is open, so a response type that reads a lazy association reads it there. The
 * persistence context is flushed first, unless the transaction is read-only or marked for rollback,
 * so the mapped value carries what the commit writes: a version the flush increments and an
 * identifier it generates. A transaction that rolls back writes nothing, and the mapped value
 * carries the version the entity was read at. The mapped value is left on the request for {@link
 * MappingReturnValueHandler}, which writes it in place of mapping the value again; the method still
 * returns what the handler returned.
 *
 * <p>It maps only the method the request is being handled by, and only while a transaction is
 * active; any other call is passed through, and its value mapped where Spring MVC writes it.
 */
final class MappingInsideTransaction implements MethodInterceptor {

  private final TelescopeResponses responses;
  private final TransactionAttributeSource attributes;

  MappingInsideTransaction(final TelescopeResponses responses, final TransactionAttributeSource attributes) {
    this.responses = responses;
    this.attributes = attributes;
  }

  @Override
  public Object invoke(final MethodInvocation invocation) throws Throwable {
    final var returned = invocation.proceed();
    if (returned == null || !TransactionSynchronizationManager.isActualTransactionActive()) return returned;
    final var request = RequestContextHolder.getRequestAttributes();
    if (request == null) return returned;
    final var handler = request.getAttribute(
      HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE,
      RequestAttributes.SCOPE_REQUEST
    );
    if (!(handler instanceof HandlerMethod handled)) return returned;
    final var targetClass = AopUtils.getTargetClass(invocation.getThis());
    final var method = ClassUtils.getMostSpecificMethod(invocation.getMethod(), targetClass);
    if (!method.equals(ClassUtils.getMostSpecificMethod(handled.getMethod(), targetClass))) return returned;
    final var response = responses.find(handled.getMethod());
    if (response == null || !response.shape().accepts(returned)) return returned;
    if (flushes(method, targetClass)) {
      final var status = TransactionAspectSupport.currentTransactionStatus();
      if (!status.isRollbackOnly()) status.flush();
    }
    request.setAttribute(
      MappingReturnValueHandler.MAPPED,
      new MappingReturnValueHandler.Mapped(returned, response.apply(returned)),
      RequestAttributes.SCOPE_REQUEST
    );
    return returned;
  }

  /**
   * Whether the transaction this method runs in may be flushed: the method declares one, so the
   * transaction interceptor holds its status, and it is not read-only, so the flush writes nothing
   * the transaction was declared not to write. One marked for rollback is not flushed either, so
   * the value mapped carries no version the database will not hold.
   */
  private boolean flushes(final Method method, final Class<?> targetClass) {
    final var attribute = attributes.getTransactionAttribute(method, targetClass);
    return attribute != null && !TransactionSynchronizationManager.isCurrentTransactionReadOnly();
  }
}

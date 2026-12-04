package io.github.eschizoid.telescope.spring.web;

import org.springframework.core.MethodParameter;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodReturnValueHandler;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Maps a mapped handler's return value, then hands it on as if the method had returned the response
 * type. A value {@link MappingInsideTransaction} already mapped inside the handler's transaction is
 * handed on as it mapped it, and is not mapped again. Any other handler's value, and a mapped
 * handler's value that does not have the declared shape, reaches the wrapped handler unchanged.
 */
final class MappingReturnValueHandler implements HandlerMethodReturnValueHandler {

  /** The request attribute holding the value mapped inside the handler's transaction. */
  static final String MAPPED = MappingReturnValueHandler.class.getName() + ".MAPPED";

  /**
   * A value mapped inside the handler's transaction: what the handler returned, compared by
   * identity with the value Spring MVC hands on, and what it was mapped to.
   */
  record Mapped(Object returned, Object value) {}

  private final HandlerMethodReturnValueHandler delegate;
  private final TelescopeResponses responses;

  MappingReturnValueHandler(final HandlerMethodReturnValueHandler delegate, final TelescopeResponses responses) {
    this.delegate = delegate;
    this.responses = responses;
  }

  @Override
  public boolean supportsReturnType(final MethodParameter returnType) {
    return delegate.supportsReturnType(returnType);
  }

  @Override
  public void handleReturnValue(
    final Object returnValue,
    final MethodParameter returnType,
    final ModelAndViewContainer mavContainer,
    final NativeWebRequest webRequest
  ) throws Exception {
    final var response = returnType.getMethod() == null ? null : responses.find(returnType.getMethod());
    if (response == null || !response.shape().accepts(returnValue)) {
      delegate.handleReturnValue(returnValue, returnType, mavContainer, webRequest);
      return;
    }
    delegate.handleReturnValue(
      mapped(returnValue, response, webRequest),
      new MappedReturnType(returnType, response.mappedType(), response.mappedClass()),
      mavContainer,
      webRequest
    );
  }

  /**
   * The value mapped inside the handler's transaction, where it was mapped from this very value,
   * else this value mapped now.
   */
  private static Object mapped(
    final Object returnValue,
    final ResolvedResponse response,
    final NativeWebRequest webRequest
  ) {
    final var early = webRequest.getAttribute(MAPPED, RequestAttributes.SCOPE_REQUEST);
    if (early == null) return response.apply(returnValue);
    webRequest.removeAttribute(MAPPED, RequestAttributes.SCOPE_REQUEST);
    return early instanceof Mapped inside && inside.returned() == returnValue
      ? inside.value()
      : response.apply(returnValue);
  }
}

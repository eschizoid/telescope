package io.github.eschizoid.telescope.spring.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Reads a handler parameter's request body as {@link #from()} and maps it to the parameter's type
 * before the handler runs. It replaces {@code @RequestBody}; {@code @Valid} on the parameter
 * validates the body as read, before it is mapped.
 *
 * <pre>{@code
 * @PostMapping("/api/v1/users")
 * UserDto create(@TelescopeRequestBody(from = CreateUserRequest.class) @Valid UserDto user) { ... }
 * }</pre>
 *
 * <p>The parameter may be {@code T}, {@code List<T>}, {@code Collection<T>} or {@code Set<T>}. A
 * {@link TelescopeRequest} parameter carries the body as read and as mapped, takes both types from
 * its type arguments, and needs this annotation only for {@link #required()}. The mapper is
 * resolved once, at startup, in the order {@link TelescopeResponse} describes.
 */
@Documented
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface TelescopeRequestBody {
  /**
   * The type the body is read as. The default, {@code Void.class}, means unset, which fails startup
   * on any parameter but a {@link TelescopeRequest}, whose first type argument is it and on which
   * this is refused.
   *
   * @return the wire type
   */
  Class<?> from() default Void.class;

  /**
   * Whether a body is required. A missing required body is a {@code 400}; a missing optional one
   * reaches the handler as {@code null}.
   *
   * @return whether the body is required
   */
  boolean required() default true;
}

package io.github.eschizoid.telescope.quarkus.rest;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Reads a resource method's body parameter as {@link #from()} and maps it to the parameter's type
 * before the method runs. The body is read by the reader Quarkus REST chooses for the wire type;
 * with {@code @Valid} on the parameter and {@code quarkus-hibernate-validator} present, the body is
 * validated as read, before it is mapped, and a violation answers {@code 400}.
 *
 * <pre>{@code
 * @POST
 * public RestResponse<Order> place(@TelescopeRequestBody(from = PlaceOrderV2.class) @Valid PlaceOrder command) { ... }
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
   * The type the body is read as. The default, {@code Void.class}, means unset, which the build
   * refuses on any parameter but a {@link TelescopeRequest}, whose first type argument is it and on
   * which this is refused.
   *
   * @return the wire type
   */
  Class<?> from() default Void.class;

  /**
   * Whether a body is required. A missing required body is a {@code 400}; a missing optional one
   * reaches the method as {@code null}.
   *
   * @return whether the body is required
   */
  boolean required() default true;
}

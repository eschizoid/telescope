package io.github.eschizoid.telescope.spring.web;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Maps a handler method's response body from the type the method returns to {@link #to()}. Spring
 * MVC writes the mapped value; a Java caller of the method still receives what the method returned.
 *
 * <p>Only an annotation can carry this one, so it always sits next to a request mapping: use {@link
 * TelescopeGetMapping} and its siblings. The mapper for the pair is resolved once, at startup: the
 * {@code Mapper} bean the registry holds for the pair, then the bean of the {@code @Bridge} field
 * declaring it, then a generated {@code @Bridge} or the same-name forward mapping.
 */
@Documented
@Target(ElementType.ANNOTATION_TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface TelescopeResponse {
  /**
   * The response type. The default, {@code Void.class}, means unset, which fails startup: every
   * mapped response names its type.
   *
   * @return the type the response body is mapped to
   */
  Class<?> to() default Void.class;
}

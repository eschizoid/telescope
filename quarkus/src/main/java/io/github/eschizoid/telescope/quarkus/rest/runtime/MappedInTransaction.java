package io.github.eschizoid.telescope.quarkus.rest.runtime;

import jakarta.interceptor.InterceptorBinding;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Binds {@link MappingInsideTransaction} to a resource class that routes a method annotated with
 * {@code TelescopeResponse}. The build adds it to those classes; an application never writes it.
 */
@InterceptorBinding
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface MappedInTransaction {}

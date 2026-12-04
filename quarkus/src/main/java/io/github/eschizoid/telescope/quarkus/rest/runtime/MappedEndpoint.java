package io.github.eschizoid.telescope.quarkus.rest.runtime;

/**
 * One mapped body as the build found it: a response of a resource method annotated with {@code
 * TelescopeResponse}, or the body parameter of one carrying {@code TelescopeRequestBody} or typed
 * {@code TelescopeRequest}. The build hands these to the runtime, which resolves the mapper of each
 * at startup; a record of strings, classes, flags and an enum constant is what the build can write
 * into the application for it to rebuild.
 *
 * <p>For a response, {@code source} is the type the method returns values of and {@code target} the
 * annotation's {@code to}. For a request, {@code source} is the wire type and {@code target} the
 * type the parameter holds. Either of {@code source} and {@code target} is {@code null} when only
 * {@code using} supplies it; {@code using} is {@code null} when unset.
 *
 * @param methodId the method's id as Quarkus REST keys a resource method: resource class, name and
 *     erased parameter types
 * @param where the method, and for a request the parameter, as a refusal names it
 * @param annotation the annotation's name as a refusal names it, such as {@code
 *     "@TelescopeResponse"}
 * @param request whether this is a request body rather than a response
 * @param shape where the values sit in the body
 * @param source the type the mapping reads, or {@code null} when {@code using} supplies it
 * @param target the type the mapping writes, or {@code null} when {@code using} supplies it
 * @param using the projection to map through, or {@code null}
 * @param holder whether the parameter is a {@code TelescopeRequest}
 * @param required whether a request body is required
 * @param validated whether the body is validated as read
 * @param validationPath the property path a violation of the body as read starts with, as Quarkus
 *     names a resource method's parameter, or {@code null} for a response
 */
public record MappedEndpoint(
  String methodId,
  String where,
  String annotation,
  boolean request,
  ValueShape shape,
  Class<?> source,
  Class<?> target,
  Class<?> using,
  boolean holder,
  boolean required,
  boolean validated,
  String validationPath
) {}

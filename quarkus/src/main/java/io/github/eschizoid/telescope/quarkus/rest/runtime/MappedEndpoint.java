package io.github.eschizoid.telescope.quarkus.rest.runtime;

import java.util.List;

/**
 * One mapped body as the build found it: a response of a resource method annotated with {@code
 * TelescopeResponse}, or the body parameter of one carrying {@code TelescopeRequestBody} or typed
 * {@code TelescopeRequest}. The build hands these to the runtime, which resolves the mapper of each
 * at startup; a record of strings, classes, flags and an enum constant is what the build can write
 * into the application for it to rebuild.
 *
 * <p>For a response, {@code source} is the type the method returns values of and {@code target} the
 * annotation's {@code to}. For a request, {@code source} is the wire type and {@code target} the
 * type the parameter holds.
 *
 * @param methodId the method's id as Quarkus REST keys a resource method: resource class, name and
 *     erased parameter types
 * @param where the method, and for a request the parameter, as a refusal names it
 * @param httpMethods the HTTP methods the method is routed by, sorted
 * @param paths the paths the method is served under as Quarkus REST matches them, as {@code
 *     [/orders/{number}]}, sorted
 * @param handler the resource class routing the method and the method, as {@code OrderResource#get}
 * @param parameter the parameter a request body is read into, or empty for a response
 * @param annotation the annotation's name as a refusal names it, such as {@code
 *     "@TelescopeResponse"}
 * @param request whether this is a request body rather than a response
 * @param shape where the values sit in the body
 * @param source the type the mapping reads
 * @param target the type the mapping writes
 * @param holder whether the parameter is a {@code TelescopeRequest}
 * @param required whether a request body is required
 * @param validated whether the body is validated as read
 * @param validationPath the property path a violation of the body as read starts with, as Quarkus
 *     names a resource method's parameter, or {@code null} for a response
 */
public record MappedEndpoint(
  String methodId,
  String where,
  List<String> httpMethods,
  List<String> paths,
  String handler,
  String parameter,
  String annotation,
  boolean request,
  ValueShape shape,
  Class<?> source,
  Class<?> target,
  boolean holder,
  boolean required,
  boolean validated,
  String validationPath
) {}

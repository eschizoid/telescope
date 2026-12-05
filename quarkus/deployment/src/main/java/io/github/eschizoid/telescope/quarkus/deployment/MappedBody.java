package io.github.eschizoid.telescope.quarkus.deployment;

import io.github.eschizoid.telescope.quarkus.rest.runtime.ValueShape;
import java.util.List;
import org.jboss.jandex.MethodInfo;

/**
 * One mapped body the build found, with every type named by its binary name. The runtime receives
 * it as a {@code MappedEndpoint}, once for each resource class that routes the method.
 *
 * @param methodIds the method's id for each resource class that routes it, as Quarkus REST keys a
 *     resource method
 * @param where the method, and for a request the parameter, as a refusal names it
 * @param parameter the parameter a request body is read into, or empty for a response
 * @param annotation the annotation's name as a refusal names it
 * @param request whether this is a request body rather than a response
 * @param shape where the values sit in the body
 * @param source the type the mapping reads
 * @param target the type the mapping writes
 * @param holder whether the parameter is a {@code TelescopeRequest}
 * @param required whether a request body is required
 * @param validated whether the body is validated as read
 * @param validationPath the property path a violation of a request body as read starts with, as
 *     Quarkus names a parameter of a resource method, or {@code null} for a response
 * @param method the resource method the annotation sits on
 */
public record MappedBody(
  List<String> methodIds,
  String where,
  String parameter,
  String annotation,
  boolean request,
  ValueShape shape,
  String source,
  String target,
  boolean holder,
  boolean required,
  boolean validated,
  String validationPath,
  MethodInfo method
) {}

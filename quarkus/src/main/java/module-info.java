/**
 * Quarkus 4 extension module for telescope. Provides {@link
 * io.github.eschizoid.telescope.quarkus.TelescopeProducer} and the {@link
 * io.github.eschizoid.telescope.quarkus.TelescopeMapperRegistry} bean — a typed registry indexing
 * every {@link io.github.eschizoid.telescope.conversion.Mapper} bean visible to ArC by {@code
 * (sourceClass, targetClass)} pair — a bean of every {@code @Bridge} field, the answers Quarkus
 * REST gives telescope's refusals, and telescope-jackson's module in the application's {@code
 * JsonMapper} in {@code io.github.eschizoid.telescope.quarkus.jackson}. The build steps live in the
 * {@code telescope-quarkus-deployment} artifact.
 */
module io.github.eschizoid.telescope.quarkus {
  requires transitive io.github.eschizoid.telescope;
  requires transitive jakarta.cdi;
  requires io.quarkus.arc;
  requires transitive io.smallrye.config;
  requires static io.quarkus.core;
  requires static jakarta.ws.rs;
  requires static io.github.eschizoid.telescope.jpa;
  requires static jakarta.persistence;
  requires static transitive io.github.eschizoid.telescope.jackson;
  requires static tools.jackson.databind;

  exports io.github.eschizoid.telescope.quarkus;
  exports io.github.eschizoid.telescope.quarkus.jackson;
}

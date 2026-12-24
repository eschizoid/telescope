/**
 * Quarkus 4 extension module for telescope: a bean of every {@code @Bridge} mapper field, and the
 * answers Quarkus REST gives telescope's refusals. The build steps live in the {@code
 * telescope-quarkus-deployment} artifact. It exports no package; Quarkus loads its classes from the
 * class path.
 */
module io.github.eschizoid.telescope.quarkus {
  requires transitive io.github.eschizoid.telescope;
  requires transitive jakarta.cdi;
  requires io.quarkus.arc;
  requires static jakarta.ws.rs;
  requires static io.github.eschizoid.telescope.jpa;
  requires static jakarta.persistence;
}

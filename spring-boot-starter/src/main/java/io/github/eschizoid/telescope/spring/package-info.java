/**
 * Spring Boot 4 autoconfiguration for telescope. Drop the {@code telescope-spring-boot-starter}
 * dependency on your classpath; the {@link
 * io.github.eschizoid.telescope.spring.TelescopeAutoConfiguration} activates automatically and
 * registers a bean of every {@code @Bridge} mapper field, of the field's own type.
 *
 * <p>Configuration properties live under the {@code telescope.*} namespace; see {@link
 * io.github.eschizoid.telescope.spring.TelescopeProperties}.
 */
package io.github.eschizoid.telescope.spring;

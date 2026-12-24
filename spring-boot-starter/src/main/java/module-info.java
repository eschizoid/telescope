/**
 * Spring Boot 4 autoconfig module for telescope. Provides {@link
 * io.github.eschizoid.telescope.spring.TelescopeAutoConfiguration}, which registers a bean of every
 * {@code @Bridge} mapper field, and the answers Spring MVC gives telescope's refusals.
 */
module io.github.eschizoid.telescope.spring {
  requires transitive io.github.eschizoid.telescope;
  requires transitive spring.boot;
  requires transitive spring.boot.autoconfigure;
  requires spring.context;
  requires spring.beans;
  requires spring.core;
  requires static spring.web;
  requires static spring.webmvc;
  requires static jakarta.servlet;
  requires static io.github.eschizoid.telescope.jpa;
  requires static jakarta.persistence;

  exports io.github.eschizoid.telescope.spring;
  exports io.github.eschizoid.telescope.spring.web;
}

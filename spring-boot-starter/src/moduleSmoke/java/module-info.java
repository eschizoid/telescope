/**
 * An application module that runs the starter's web auto-configuration from the module path, the
 * way a modular Spring application does. Its package is opened unqualified: Spring invokes the
 * handler, Jackson writes the response, and telescope reads the source, each from its own module.
 */
module telescope.spring.smoke {
  requires io.github.eschizoid.telescope.spring;
  requires jakarta.servlet;
  requires spring.test;
  requires spring.web;
  requires spring.webmvc;

  opens io.github.eschizoid.telescope.spring.smoke;
}

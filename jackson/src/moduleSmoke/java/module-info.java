/**
 * An application module that reads JSON through telescope-jackson from the module path, with
 * jackson-core and no databind. Its package is opened so telescope reads its records.
 */
module telescope.jackson.smoke {
  requires io.github.eschizoid.telescope.jackson;

  opens io.github.eschizoid.telescope.jackson.smoke;
}

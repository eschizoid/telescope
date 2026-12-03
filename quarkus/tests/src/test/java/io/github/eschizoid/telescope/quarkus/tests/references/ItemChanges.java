package io.github.eschizoid.telescope.quarkus.tests.references;

/** An item as a PATCH sends it: the shelf by its identifier, under the association's name. */
public record ItemChanges(Long shelf, Integer count) {}

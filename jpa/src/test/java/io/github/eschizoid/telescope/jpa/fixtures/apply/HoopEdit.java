package io.github.eschizoid.telescope.jpa.fixtures.apply;

/**
 * A hoop as a change sends it: with the identifier of the hoop it changes, or none for a new one.
 */
public record HoopEdit(Long id, String size) {}

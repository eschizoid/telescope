package io.github.eschizoid.telescope.jpa.fixtures.apply;

/** A slot as a change sends it, by the identifier of the slot it changes. */
public record SlotEdit(Long id, Integer quantity) {}

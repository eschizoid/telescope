package io.github.eschizoid.telescope.demo.nativeimage;

/** A change to one slot of a rack, naming the slot by its id; a slot sent with none is new. */
public record SlotChange(Long id, String sku, Integer count) {}

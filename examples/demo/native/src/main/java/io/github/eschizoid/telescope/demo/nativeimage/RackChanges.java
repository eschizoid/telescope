package io.github.eschizoid.telescope.demo.nativeimage;

import java.util.List;

/** A change to a rack: the slots it sends. */
public record RackChanges(List<SlotChange> slots) {}

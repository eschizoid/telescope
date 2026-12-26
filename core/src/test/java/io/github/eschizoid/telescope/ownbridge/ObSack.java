package io.github.eschizoid.telescope.ownbridge;

/** A nested pair with its own bridge, holding a container class of its own. */
public record ObSack(String label, ObBag bag) {
}

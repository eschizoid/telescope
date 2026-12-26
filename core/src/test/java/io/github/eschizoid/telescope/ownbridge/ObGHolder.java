package io.github.eschizoid.telescope.ownbridge;

/**
 * A nested pair with its own bridge, holding a bean that inherits its property from a generic base.
 */
public record ObGHolder(String label, ObGSub sub) {
}

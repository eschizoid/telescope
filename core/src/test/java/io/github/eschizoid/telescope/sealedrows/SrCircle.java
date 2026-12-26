package io.github.eschizoid.telescope.sealedrows;

/** A case whose own bridge fills the title from the label. */
public record SrCircle(String name, String label) implements SrShape {
}

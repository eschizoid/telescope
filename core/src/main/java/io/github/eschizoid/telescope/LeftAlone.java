package io.github.eschizoid.telescope;

/**
 * A property {@code property} of the class {@code owner}, or of a class extending it, that a {@code
 * mapStrict} chain's {@code ignoring} names: where the target property of its name has no way to be
 * written, the target's getter is left alone and the source property is read by nothing.
 */
record LeftAlone(Class<?> owner, String property) implements MapStep {}

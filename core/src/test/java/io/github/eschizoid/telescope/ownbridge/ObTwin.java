package io.github.eschizoid.telescope.ownbridge;


/**
 * A source declaring two targets, one of them {@link ObTwinDto}, whose simple name a class in
 * another package shares with no bridge to it.
 */
public record ObTwin(String name) {
}

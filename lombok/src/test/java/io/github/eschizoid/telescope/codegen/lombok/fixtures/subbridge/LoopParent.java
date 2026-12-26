package io.github.eschizoid.telescope.codegen.lombok.fixtures.subbridge;


/** Fixture: a plain record bridge on a cycle through an auto-derived Lombok child pair. */
public record LoopParent(String id, LoopKid kid) {}

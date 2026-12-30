package io.github.eschizoid.telescope.codegen.lombok.fixtures.nested;

/** Fixture: target side of {@link CarriedParent}. */
public record CarriedParentDto(String id, CarriedKidDto kid) {}

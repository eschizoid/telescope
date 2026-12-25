package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.Map;

/** A crate as a client sends it back, its identifier and version included. */
public record CrateCopy(Long id, Long version, Map<String, String> labels) {}

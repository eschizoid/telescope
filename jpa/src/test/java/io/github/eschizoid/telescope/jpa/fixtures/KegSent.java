package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.List;

/** A keg as a client sends it, with the version it last read. */
public record KegSent(Integer version, String label, List<TapSent> taps) {}

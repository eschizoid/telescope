package io.github.eschizoid.telescope.sealedroots;


/** A sealed source root one of whose cases renames a property through its own bridge. */
public sealed interface SbNote permits SbText, SbMark {}

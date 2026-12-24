package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.Set;

/** A {@link SetterDrawer} as an edit sends it, for the runtime path. */
public record SetterDrawerEdit(Long id, Set<DrawerLine> idLines, Set<DrawerLine> keyLines, Set<DrawerLine> dataLines) {}

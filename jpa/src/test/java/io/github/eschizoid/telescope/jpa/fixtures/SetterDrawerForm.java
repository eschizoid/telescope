package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.Set;

/** A {@link SetterDrawer} as an edit sends it, for the generated path. */
public record SetterDrawerForm(Long id, Set<DrawerLine> idLines, Set<DrawerLine> keyLines, Set<DrawerLine> dataLines) {}

package io.github.eschizoid.telescope.jpa.fixtures;

import java.util.Set;

/** A {@link AdderDrawer} as an edit sends it, for the generated path. */
public record AdderDrawerForm(Long id, Set<DrawerLine> idLines, Set<DrawerLine> keyLines, Set<DrawerLine> dataLines) {}

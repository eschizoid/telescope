package io.github.eschizoid.telescope.shop.checking;

import java.util.List;

/** A stock sheet as it is typed in. */
public record Sheet(List<SheetLine> lines) {}

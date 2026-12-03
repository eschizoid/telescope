package io.github.eschizoid.telescope.jpa.fixtures;

import static io.github.eschizoid.telescope.Telescope.edits;
import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.conversion.EditMapper;

/** The edit mappers of an entry, each naming its product by identifier, compiled into bridges. */
public final class EntryMappers {

  private EntryMappers() {}

  @Bridge
  public static final EditMapper<EntryChanges, Entry> CHANGES = edits(EntryChanges.class, Entry.class);

  @Bridge
  public static final EditMapper<EntryForm, Entry> FORM = edits(EntryForm.class, Entry.class);

  @Bridge
  public static final EditMapper<EntryRenamed, Entry> RENAMED = edits(
    EntryRenamed.class,
    Entry.class,
    to(EntryRenamed::productId, Entry::getProduct)
  );
}

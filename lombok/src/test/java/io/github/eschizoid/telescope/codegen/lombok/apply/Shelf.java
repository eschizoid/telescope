package io.github.eschizoid.telescope.codegen.lombok.apply;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;

/** A shelf holding its tags in a set, whose accessors Lombok writes. */
@Getter
@Setter
public class Shelf {

  private Set<Tag> tags = new LinkedHashSet<>();

  @Override
  public String toString() {
    return "" + tags;
  }

  /** A tag as a change sends it, by the key of the tag it changes. */
  public record TagEdit(Long id, String name, Integer weight) {}

  /** What a change of a shelf sends. */
  public record ShelfChanges(List<TagEdit> tags) {}
}

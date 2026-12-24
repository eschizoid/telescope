package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import java.util.HashSet;
import java.util.Set;

/**
 * A shelf that owns its tags, a set whose elements hash by their label, written through its setter:
 * it has no adder. Removing a tag from the set deletes its row.
 */
@Entity
public class Shelf {

  @Id
  @GeneratedValue
  private Long id;

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "shelf_id")
  private Set<Tag> tags = new HashSet<>();

  public Shelf() {}

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Set<Tag> getTags() {
    return tags;
  }

  public void setTags(final Set<Tag> tags) {
    this.tags = tags;
  }
}

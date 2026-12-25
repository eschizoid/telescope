package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;

/** A printed label, which a basket owns one of through a one-to-one association. */
@Entity
public class Label {

  @Id
  @GeneratedValue
  private Long id;

  private String text;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getText() {
    return text;
  }

  public void setText(final String text) {
    this.text = text;
  }
}

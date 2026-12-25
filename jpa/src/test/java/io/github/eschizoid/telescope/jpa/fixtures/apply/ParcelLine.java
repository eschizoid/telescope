package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** One line of a parcel, pointing back at the parcel it is in. */
@Entity
public class ParcelLine {

  @Id
  @GeneratedValue
  private Long id;

  private String name;

  @ManyToOne
  private Parcel parcel;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public Parcel getParcel() {
    return parcel;
  }

  public void setParcel(final Parcel parcel) {
    this.parcel = parcel;
  }
}

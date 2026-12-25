package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;

/** An account's profile, with a generated identifier and a version of its own. */
@Entity
public class Profile {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  private String bio;

  private String since;

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }

  public String getBio() {
    return bio;
  }

  public void setBio(final String bio) {
    this.bio = bio;
  }

  public String getSince() {
    return since;
  }

  public void setSince(final String since) {
    this.since = since;
  }
}

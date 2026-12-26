package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The properties an entity's persistence mapping generates, found once per class. */
class IdentifiersTest {

  @Test
  @DisplayName("an edit never writes a generated id or a version, and writes an assigned id")
  void generatedPropertiesAreNeverEdited() {
    assertTrue(Identifiers.generated(OnGetter.class, "id"), "a @GeneratedValue on the getter");
    assertTrue(Identifiers.generated(Uuid.class, "id"), "a Hibernate generator annotation");
    assertTrue(Identifiers.generated(Versioned.class, "version"), "a @Version");
    assertFalse(Identifiers.generated(Versioned.class, "id"), "an assigned id");
    assertFalse(Identifiers.generated(Versioned.class, "name"));
    assertFalse(Identifiers.generated(Embedded.class, "key"), "an embedded id with no generator");
    assertTrue(Identifiers.generated(Derived.class, "id"), "a generated id a mapped superclass declares");
  }

  @Entity
  public static class Versioned {

    @Id
    private Long id;

    @Version
    private long version;

    private String name;

    public Long getId() {
      return id;
    }

    public long getVersion() {
      return version;
    }

    public String getName() {
      return name;
    }
  }

  @Entity
  public static class Uuid {

    @Id
    @UuidGenerator
    private UUID id;

    public UUID getId() {
      return id;
    }
  }

  @Entity
  public static class OnGetter {

    private Long id;

    @Id
    @GeneratedValue
    public Long getId() {
      return id;
    }

    public void setId(final Long id) {
      this.id = id;
    }

    public boolean isOpen() {
      return true;
    }
  }

  @Embeddable
  public record Key(String code, int version) {}

  @Entity
  public static class Embedded {

    @EmbeddedId
    private Key key;

    public Key getKey() {
      return key;
    }

    public void setKey(final Key key) {
      this.key = key;
    }
  }

  @MappedSuperclass
  public abstract static class Base {

    @Id
    @GeneratedValue
    private Long id;

    public Long getId() {
      return id;
    }

    public void setId(final Long id) {
      this.id = id;
    }
  }

  @Entity
  public static class Derived extends Base {}
}

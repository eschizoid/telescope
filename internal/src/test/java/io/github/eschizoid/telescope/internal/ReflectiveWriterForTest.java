package io.github.eschizoid.telescope.internal;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The writer each side builds a bean with, as the auto order decides it. A composed build stands in
 * for exactly this writer, so it is what decides how a composed leaf builds that side.
 */
class ReflectiveWriterForTest {

  record Plain(String name) {}

  public static class Both {

    private String name;

    public Both() {}

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public static Builder builder() {
      return new Builder();
    }

    public static final class Builder {

      private String name;

      public Builder name(final String name) {
        this.name = name;
        return this;
      }

      public Both build() {
        final var both = new Both();
        both.name = name;
        return both;
      }
    }
  }

  public static class SettersOnly {

    private String name;

    public SettersOnly() {}

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }
  }

  public static class CtorAndSetters {

    private String name;

    public CtorAndSetters() {}

    public CtorAndSetters(final String name) {
      this.name = name;
    }

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }
  }

  @Test
  @DisplayName("an unhinted bean gets the writer the auto order picks")
  void unhintedSidesGetTheAutoOrdersWriter() {
    assertInstanceOf(Beans.SettersWriter.class, Reflective.BEANS.writerFor(SettersOnly.class));
    assertInstanceOf(Beans.BuilderWriter.class, Reflective.BEANS.writerFor(Both.class), "the builder comes first");
    assertInstanceOf(
      Beans.ConstructorWriter.class,
      Reflective.BEANS.writerFor(CtorAndSetters.class),
      "the constructor comes before the setters"
    );
    assertNull(Reflective.RECORDS.writerFor(Plain.class), "a record is rebuilt through its canonical constructor");
  }
}

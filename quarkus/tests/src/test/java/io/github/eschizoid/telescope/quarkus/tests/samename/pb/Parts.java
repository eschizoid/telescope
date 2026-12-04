package io.github.eschizoid.telescope.quarkus.tests.samename.pb;

import io.github.eschizoid.telescope.conversion.ForwardMapper;

/** What a test needs of this package's {@code Mappers}, which shares its simple name. */
public final class Parts {

  /**
   * The provider the processor generates for {@code Mappers.DTO}, which an application registers.
   */
  public static final String PROVIDER =
    "io.github.eschizoid.telescope.quarkus.tests.samename.pb.PartToPartDtoBridgeProvider";

  /** The bean name of {@code Mappers.DTO}, its class's binary name and the field's. */
  public static final String BEAN = "io.github.eschizoid.telescope.quarkus.tests.samename.pb.Mappers.DTO";

  private Parts() {}

  /** {@code Mappers.DTO}. */
  public static ForwardMapper<Part, PartDto> dto() {
    return Mappers.DTO;
  }
}

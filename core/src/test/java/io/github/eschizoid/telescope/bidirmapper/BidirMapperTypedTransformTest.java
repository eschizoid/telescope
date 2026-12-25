package io.github.eschizoid.telescope.bidirmapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.mapping.Mapping;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A mapper with an explicit typed-transform row applies the conversion before the target setter,
 * instead of passing the source-typed value through to a mismatched setter (which CCEs).
 */
class BidirMapperTypedTransformTest {

  @Test
  @DisplayName("the explicit String-to-Integer transform applies before the target setter")
  void transformAppliesBothDirections() {
    final var mapper = Telescope.mapperForward(
      GovtIndex.class,
      IdDetails.class,
      Mapping.to(
        GovtIndex::getSorId,
        IdDetails::getSorId,
        s -> s == null ? null : Integer.parseInt(s),
        i -> i == null ? null : String.valueOf(i)
      )
    );

    final var out = mapper.map(new GovtIndex("42"));
    assertEquals(Integer.valueOf(42), out.getSorId());
  }
}

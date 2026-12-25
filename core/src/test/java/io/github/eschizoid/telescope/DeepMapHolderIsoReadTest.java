package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.internal.MetadataHolderProbe;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A mapper between records that carry sibling {@code <X>Telescope} metadata holders reads each
 * component through the holders' {@code Lens} constants rather than the per-component {@code
 * Records.read} dispatch, and converts to the same value either way. A second case maps between
 * unannotated records, which take the reflective reads.
 */
class DeepMapHolderIsoReadTest {

  @ParameterizedTest
  @EnumSource(Declared.class)
  @DisplayName("both sides annotated: a mapper converts through the holder-driven structural iso")
  void bothSidesAnnotatedRoundTrip(final Declared declared) {
    final var mapper = declared.of(HolderIsoSrc.class, HolderIsoDst.class);
    final var src = new HolderIsoSrc("alice", 30);
    final var dst = mapper.map(src);
    assertEquals(new HolderIsoDst("alice", 30), dst, "forward map must produce a same-valued target record");
  }

  @Test
  @DisplayName("both sides annotated: holders are actually present (defends against fixture/codegen drift)")
  void bothSidesHaveHolders() {
    assertTrue(
      MetadataHolderProbe.probeFor(HolderIsoSrc.class).isPresent(),
      "HolderIsoSrc must have a sibling HolderIsoSrcTelescope holder on the classpath"
    );
    assertTrue(
      MetadataHolderProbe.probeFor(HolderIsoDst.class).isPresent(),
      "HolderIsoDst must have a sibling HolderIsoDstTelescope holder on the classpath"
    );
  }

  @ParameterizedTest
  @EnumSource(Declared.class)
  @DisplayName("neither side annotated: the structural-iso reflective fallback converts the same")
  void neitherSideAnnotatedRoundTrip(final Declared declared) {
    final var mapper = declared.of(HolderIsoPlainSrc.class, HolderIsoPlainDst.class);
    final var src = new HolderIsoPlainSrc("bob", 42);
    final var dst = mapper.map(src);
    assertEquals(new HolderIsoPlainDst("bob", 42), dst, "fallback forward map must produce a same-valued target");

    assertTrue(
      MetadataHolderProbe.probeFor(HolderIsoPlainSrc.class).isEmpty(),
      "HolderIsoPlainSrc should have no sibling holder — the fixture is the no-holder control"
    );
    assertTrue(
      MetadataHolderProbe.probeFor(HolderIsoPlainDst.class).isEmpty(),
      "HolderIsoPlainDst should have no sibling holder — the fixture is the no-holder control"
    );
  }

  @ParameterizedTest
  @EnumSource(Declared.class)
  @DisplayName("mixed: one side annotated, the other plain, converts the same")
  void mixedAnnotatedAndPlainRoundTrip(final Declared declared) {
    final var mapper = declared.of(HolderIsoSrc.class, HolderIsoPlainDst.class);
    final var src = new HolderIsoSrc("carol", 27);
    final var dst = mapper.map(src);
    assertEquals(new HolderIsoPlainDst("carol", 27), dst, "mixed forward map must produce a same-valued target");
  }
}

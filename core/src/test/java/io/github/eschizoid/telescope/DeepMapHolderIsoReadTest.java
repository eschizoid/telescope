package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.internal.MetadataHolderProbe;
import io.github.eschizoid.telescope.internal.MhIso;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A mapper between records that carry sibling {@code <X>Telescope} metadata holders reads each
 * component through the holders' {@code Lens} constants rather than the per-component {@code
 * Records.read} dispatch, and converts to the same value either way. A second case maps between
 * unannotated records, which take the reflective reads.
 *
 * <p>A holder serves a mapper only where a direction is built by the array leaf, which happens for
 * a record of more than 250 components, a bean whose setters fill a collection through an adder or
 * that its setters cannot build, and a constructor whose parameters are not its properties; every
 * other pair, inside a native image too, is built by the composed handle, which reads and builds
 * through the classes themselves and never asks a holder. So these tests force the array leaf with
 * {@code MhIso.DISABLE_PROPERTY}, and hold what is left of the holder's part in a mapper.
 */
class DeepMapHolderIsoReadTest {

  @BeforeEach
  void throughTheArrayLeaf() {
    System.setProperty(MhIso.DISABLE_PROPERTY, "true");
  }

  @AfterEach
  void restoreTheComposedLeaf() {
    System.clearProperty(MhIso.DISABLE_PROPERTY);
  }

  @ParameterizedTest
  @EnumSource(Declared.class)
  @DisplayName("both sides annotated: the array leaf reads through the holders' lenses")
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
  @DisplayName("neither side annotated: the array leaf reads reflectively and converts the same")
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
  @DisplayName("mixed: the array leaf reads one side through its holder, the other reflectively")
  void mixedAnnotatedAndPlainRoundTrip(final Declared declared) {
    final var mapper = declared.of(HolderIsoSrc.class, HolderIsoPlainDst.class);
    final var src = new HolderIsoSrc("carol", 27);
    final var dst = mapper.map(src);
    assertEquals(new HolderIsoPlainDst("carol", 27), dst, "mixed forward map must produce a same-valued target");
  }
}

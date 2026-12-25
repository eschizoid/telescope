package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Integration test for the deep-mapping forward branch when both sides carry sibling {@code
 * <X>Telescope} metadata holders with the {@code construct(Function<String, Object>)} method. The
 * engine's structural-iso map-to-instance branch routes through the holder's pre-baked constructor
 * instead of the reflective {@code Records.construct} / {@code Beans.BeanWriter} path.
 *
 * <p>The tests in {@link DeepMapHolderIsoReadTest} cover the backward branch (instance
 * decomposition through holder lenses). Together they eliminate the per-component reflective
 * dispatch on both sides of a holder-covered type pair.
 *
 * <p>Reuses the {@link HolderIsoSrc} / {@link HolderIsoDst} / {@link HolderIsoPlainSrc} / {@link
 * HolderIsoPlainDst} fixtures — the same holders, observed from a different angle (forward
 * construct vs backward decompose). The annotated fixtures carry the {@code construct(...)} method
 * since {@code FocusProcessor} emits it alongside the per-component lens constants.
 *
 * <p>A holder serves a mapper only where a direction is built by the array leaf, which happens for
 * a record of more than 250 components, a bean whose setters fill a collection through an adder or
 * that its setters cannot build, and a constructor whose parameters are not its properties; every
 * other pair, inside a native image too, is built by the composed handle, which reads and builds
 * through the classes themselves and never asks a holder. So these tests force the array leaf with
 * {@code MhIso.DISABLE_PROPERTY}, and hold what is left of the holder's part in a mapper.
 */
class DeepMapHolderIsoConstructTest {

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
  @DisplayName("both sides annotated: the array leaf builds through the holder-bound constructor")
  void bothSidesAnnotatedRoundTrip(final Declared declared) {
    final var mapper = declared.of(HolderIsoSrc.class, HolderIsoDst.class);
    final var src = new HolderIsoSrc("dave", 41);
    final var dst = mapper.map(src);
    assertEquals(
      new HolderIsoDst("dave", 41),
      dst,
      "forward map must produce a same-valued target via holder construct"
    );
  }

  @Test
  @DisplayName("both sides annotated: holders expose a bound constructor (defends against codegen drift)")
  void bothSidesHaveBoundConstructors() {
    final var srcHolder = MetadataHolderProbe.probeFor(HolderIsoSrc.class);
    final var dstHolder = MetadataHolderProbe.probeFor(HolderIsoDst.class);
    assertTrue(srcHolder.isPresent(), "HolderIsoSrc must have a sibling HolderIsoSrcTelescope holder on the classpath");
    assertTrue(dstHolder.isPresent(), "HolderIsoDst must have a sibling HolderIsoDstTelescope holder on the classpath");
    assertNotNull(
      srcHolder.get().constructor(),
      "HolderIsoSrcTelescope must expose a construct(Function) method bound at probe time"
    );
    assertNotNull(
      dstHolder.get().constructor(),
      "HolderIsoDstTelescope must expose a construct(Function) method bound at probe time"
    );
  }

  @Test
  @DisplayName("holder-bound constructor builds the right instance from a name-keyed function")
  void holderConstructorBuildsCorrectInstance() {
    final var holder = MetadataHolderProbe.probeFor(HolderIsoSrc.class).orElseThrow();
    final var constructor = holder.constructor();
    assertNotNull(constructor, "HolderIsoSrcTelescope must expose a construct(Function) method");
    final var built = constructor.apply(name ->
      switch (name) {
        case "name" -> "erin";
        case "age" -> 52;
        default -> throw new IllegalArgumentException("Unexpected component: " + name);
      }
    );
    assertEquals(
      new HolderIsoSrc("erin", 52),
      built,
      "holder-bound constructor must call the canonical constructor with the right components"
    );
  }

  @ParameterizedTest
  @EnumSource(Declared.class)
  @DisplayName("neither side annotated: the array leaf builds reflectively, the same")
  void neitherSideAnnotatedRoundTrip(final Declared declared) {
    final var mapper = declared.of(HolderIsoPlainSrc.class, HolderIsoPlainDst.class);
    final var src = new HolderIsoPlainSrc("frank", 19);
    final var dst = mapper.map(src);
    assertEquals(new HolderIsoPlainDst("frank", 19), dst, "fallback forward map must produce a same-valued target");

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
  @DisplayName(
    "mixed: one side annotated, the other plain — holder construct used on annotated side, fallback on plain"
  )
  void mixedAnnotatedAndPlainRoundTrip(final Declared declared) {
    final var mapper = declared.of(HolderIsoPlainSrc.class, HolderIsoDst.class);
    final var src = new HolderIsoPlainSrc("gina", 33);
    final var dst = mapper.map(src);
    assertEquals(new HolderIsoDst("gina", 33), dst, "mixed forward map must produce a same-valued target");
  }
}

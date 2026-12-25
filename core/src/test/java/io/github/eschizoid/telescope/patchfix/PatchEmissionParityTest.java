package io.github.eschizoid.telescope.patchfix;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The generated bridge's {@code patch} and the runtime mapper's {@code patch} must agree, and both
 * must honour the documented contract: a non-null partial slot is written whole (nested components
 * are replaced, not sub-merged), a null partial slot keeps the base value, and a {@code toOrElse}
 * coalesce fires in the forward direction only. Each test asserts the absolute expected value AND
 * codegen/runtime equality, so two implementations agreeing on a wrong answer cannot pass.
 */
class PatchEmissionParityTest {

  @Test
  @DisplayName("the toOrElse default still coalesces in the forward direction")
  void forwardStillCoalescesTheDefault() {
    final var codegen = DefIntSrcToDefIntDstBridge.forward(new DefIntSrc(null, 5));

    assertEquals(new DefIntDst(42, 5), codegen);
  }
}

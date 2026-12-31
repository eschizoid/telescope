package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The text of the refusals of the function a word fills its property through. The runtime mapper
 * and the processor both build them and are compared by equality, so each names the pair, the
 * property, the function and the fix in exactly these words.
 */
class ComputeMessagesTest {

  @Test
  @DisplayName("a function taking another class names the class it takes and asks for one taking the source")
  void functionOffSource() {
    assertEquals(
      "Deep map User → UserDto: compute(...) fills 'full' from a lambda, which takes Admin, and the source User" +
        " is not one. Name a method taking User, or a method of User.",
      PairingMessages.computeFunctionOffSource("User", "UserDto", "full", "a lambda", "Admin")
    );
  }
}

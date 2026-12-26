package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A value handed across unchanged into a side whose class fixes the type variable its property is
 * declared with. The suite also runs on the accessor substrate a native image uses, so both the
 * composed rebuild and its image counterpart check each value.
 */
class FixedClassWriteTest {

  public static class Base<K, V> {

    private K key;
    private V first;

    public K getKey() {
      return key;
    }

    public void setKey(final K key) {
      this.key = key;
    }

    public V getFirst() {
      return first;
    }

    public void setFirst(final V first) {
      this.first = first;
    }
  }

  /** Passes its own variable through. */
  public static class Passing<X> extends Base<String, X> {}

  /** Fixes the variable to {@code String}. */
  public static class Fixed extends Base<String, String> {}

  private static <X> Passing<X> passing(final X first) {
    final var p = new Passing<X>();
    p.setKey("k");
    p.setFirst(first);
    return p;
  }

  @Test
  @DisplayName("a chain refuses a value of another class naming the property, the class found and the class fixed")
  @SuppressWarnings({ "rawtypes", "unchecked" })
  void aChainRefusesAValueOfAnotherClass() {
    final var chain = Telescope.map((Class<Passing>) (Class) Passing.class).to(Fixed.class);
    assertEquals("a", chain.map(passing("a")).getFirst());
    final var refused = assertThrows(RuntimeException.class, () -> chain.map(passing(42)));
    final var words = PairingMessages.fixedClassMismatch(
      Fixed.class.getTypeName(),
      "first",
      "java.lang.Integer",
      "java.lang.String"
    );
    assertTrue(String.valueOf(refused.getMessage()).contains(words), refused::getMessage);
  }
}

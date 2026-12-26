package io.github.eschizoid.telescope.conversion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * How {@link ContainerCopy} copies a container through the standard policy, and how the one {@link
 * ContainerCopy.Policy} registered is found and asked for every copy.
 */
class ContainerCopyWriteTest {

  /** A target that records each element its adder is handed. */
  public static final class Owner {

    public final List<Object> added = new ArrayList<>();
  }

  private static final BiConsumer<Owner, Object> ADD = (owner, element) -> owner.added.add(element);

  /** Links that add each element through {@code adder} and tie nothing else. */
  private static ContainerCopy.Links adding(final BiConsumer<Owner, Object> adder) {
    return ContainerCopy.<Owner, Object>links(owner -> null, adder, null, null, null);
  }

  /** A list that clears and takes no element back, the window a refill with no setter can leave. */
  private static final class ClearOnly extends ArrayList<String> {

    private static final long serialVersionUID = 1L;

    ClearOnly(final List<String> items) {
      super(items);
    }

    @Override
    public boolean add(final String item) {
      throw new UnsupportedOperationException("add");
    }

    @Override
    public boolean addAll(final Collection<? extends String> items) {
      throw new UnsupportedOperationException("addAll");
    }
  }

  private static String unwritable(final Object owner, final String property, final Object held) {
    return PairingMessages.intoUnwritable(
      "into",
      "S",
      "T",
      PairingMessages.className(owner.getClass()),
      property,
      held == null ? null : held.getClass().getName()
    );
  }

  /** A map whose first {@code putAll} refuses, after the clear before it has already emptied it. */
  private static final class RefusesOnce extends HashMap<String, Integer> {

    private static final long serialVersionUID = 1L;
    private boolean refused;

    RefusesOnce(final Map<String, Integer> entries) {
      super(entries);
    }

    @Override
    public void putAll(final Map<? extends String, ? extends Integer> entries) {
      if (!refused) {
        refused = true;
        throw new UnsupportedOperationException("putAll");
      }
      super.putAll(entries);
    }
  }

  @Nested
  @DisplayName("The standard policy")
  class StandardPolicy {

    @Test
    @DisplayName("a null container copies to null, and any other through the standard copy")
    void ofCopiesThroughTheStandardCopy() {
      assertNull(ContainerCopy.of(null, List.class));
      final var source = new ArrayList<>(List.of("a"));
      final var copy = ContainerCopy.of(source, List.class);
      assertEquals(source, copy);
      assertNotSame(source, copy);
    }

    @Test
    @DisplayName("a policy that overrides nothing copies as the standard copy does")
    void theDefaultCopyIsTheStandardCopy() {
      final var source = new CopyOnWriteArrayList<>(List.of("a"));
      final var copied = new ContainerCopy.Policy() {}.copy(source, List.class);
      assertEquals(CopyOnWriteArrayList.class, copied.getClass());
      assertEquals(source, copied);
      assertNotSame(source, copied);
    }

    @Test
    @DisplayName("a policy that overrides nothing names no version")
    void theDefaultVersionAnswers() {
      assertFalse(new ContainerCopy.Policy() {}.version(Object.class, "version"));
    }
  }

  /** A second policy, which may not be registered beside the first. */
  public static final class SecondPolicy implements ContainerCopy.Policy {}

  /** A policy that does not apply in this runtime, so registering it registers nothing. */
  public static final class InactivePolicy implements ContainerCopy.Policy {

    @Override
    public Object copy(final Object source, final Class<?> declared) {
      throw new AssertionError("an inactive policy is never asked");
    }

    @Override
    public boolean active() {
      return false;
    }
  }

  /**
   * A loader that defines its own {@link ContainerCopy} and the test policies, and serves a {@code
   * META-INF/services} entry naming {@code policies}, so the class it defines loads them as the
   * policy registered.
   */
  private static URLClassLoader registering(final String... policies) throws IOException {
    final var dir = Files.createTempDirectory("container-policy");
    final var services = dir.resolve("META-INF/services/" + ContainerCopy.Policy.class.getName());
    Files.createDirectories(services.getParent());
    Files.writeString(services, String.join("\n", policies) + "\n");
    final var parent = ContainerCopyWriteTest.class.getClassLoader();
    return new URLClassLoader(new URL[] { dir.toUri().toURL() }, parent) {
      @Override
      protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
        final var own =
          name.startsWith(ContainerCopy.class.getName()) ||
          name.startsWith(ContainerCopyWriteTest.class.getName() + "$RecordingPolicy") ||
          name.startsWith(ContainerCopyWriteTest.class.getName() + "$SecondPolicy") ||
          name.startsWith(ContainerCopyWriteTest.class.getName() + "$InactivePolicy");
        if (!own) return super.loadClass(name, resolve);
        synchronized (getClassLoadingLock(name)) {
          final var loaded = findLoadedClass(name);
          if (loaded != null) return loaded;
          final var resource = name.replace('.', '/') + ".class";
          try (final var in = parent.getResourceAsStream(resource)) {
            if (in == null) throw new ClassNotFoundException(name);
            final var bytes = in.readAllBytes();
            // Defined with the domain of the class it copies, so it keeps that class's location.
            final var domain = (
              name.startsWith(ContainerCopy.class.getName()) ? ContainerCopy.class : ContainerCopyWriteTest.class
            ).getProtectionDomain();
            return defineClass(name, bytes, 0, bytes.length, domain);
          } catch (final IOException e) {
            throw new ClassNotFoundException(name, e);
          }
        }
      }
    };
  }

  /** A list whose every read throws, as a provider's lazy collection does outside its session. */
  private static final class Unreadable extends AbstractList<String> {

    @Override
    public String get(final int index) {
      throw new IllegalStateException("cannot be read");
    }

    @Override
    public int size() {
      throw new IllegalStateException("cannot be read");
    }

    @Override
    public Iterator<String> iterator() {
      throw new IllegalStateException("cannot be read");
    }

    @Override
    public Object[] toArray() {
      throw new IllegalStateException("cannot be read");
    }
  }

  /** A policy that records each copy it is handed and then does the standard thing. */
  public static final class RecordingPolicy implements ContainerCopy.Policy {

    public static final List<String> CALLS = new ArrayList<>();

    @Override
    public Object copy(final Object source, final Class<?> declared) {
      CALLS.add("copy " + declared.getSimpleName());
      return ContainerCopy.Policy.super.copy(source, declared);
    }
  }

  @Nested
  @DisplayName("A registered policy")
  class RegisteredPolicy {

    @Test
    @DisplayName("is passed over when it is not active, so another active one is the only one and is asked")
    @SuppressWarnings("unchecked")
    void anInactivePolicyIsPassedOver() throws Exception {
      try (final var loader = registering(InactivePolicy.class.getName(), RecordingPolicy.class.getName())) {
        final var copy = loader.loadClass(ContainerCopy.class.getName());
        final var calls = (List<String>) loader.loadClass(RecordingPolicy.class.getName()).getField("CALLS").get(null);
        final var source = new ArrayList<>(List.of("a"));
        assertEquals(source, copy.getMethod("of", Object.class, Class.class).invoke(null, source, List.class));
        assertEquals(List.of("copy List"), calls);
      }
    }

    @Test
    @DisplayName("is the standard one when the only one registered is not active")
    void onlyAnInactivePolicyLeavesTheStandardOne() throws Exception {
      try (final var loader = registering(InactivePolicy.class.getName())) {
        final var copy = loader.loadClass(ContainerCopy.class.getName());
        final var source = new ArrayList<>(List.of("a"));
        final var copied = copy.getMethod("of", Object.class, Class.class).invoke(null, source, List.class);
        assertEquals(source, copied);
        assertNotSame(source, copied);
      }
    }

    @Test
    @DisplayName("is the only one: two registered refuse the first container written, naming both")
    void twoRegisteredAreRefused() throws Exception {
      try (final var loader = registering(RecordingPolicy.class.getName(), SecondPolicy.class.getName())) {
        final var copy = loader.loadClass(ContainerCopy.class.getName());
        final var of = copy.getMethod("of", Object.class, Class.class);
        // Initialising the class is what fails, which a reflective call reports as it is.
        final var thrown = assertThrows(ExceptionInInitializerError.class, () ->
          of.invoke(null, List.of(), List.class)
        );
        final var refusal = thrown.getCause();
        assertEquals(
          "ContainerCopy: more than one active ContainerCopy.Policy is registered ([" +
            RecordingPolicy.class.getName() +
            ", " +
            SecondPolicy.class.getName() +
            "]); register at most one that is active.",
          refusal.getMessage()
        );
      }
    }
  }
}

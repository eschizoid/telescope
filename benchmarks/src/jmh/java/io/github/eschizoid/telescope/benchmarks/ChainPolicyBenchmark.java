package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

/**
 * A chain mapping an order into a receipt, which holds no reference to an entity, with
 * telescope-jpa's container policy registered and without it, on the generated path and the runtime
 * path. A chain whose target can hold no reference opens no check of the references a call makes,
 * so the policy costs it nothing: the allocation of each pair of rows is the same, which {@code
 * -Pjmh.profilers=gc} reports.
 *
 * <p>This module's class path carries telescope-jpa without its service registration, so each side
 * is loaded by a class loader of its own that defines telescope's classes and this module's itself:
 * {@code registered*} through one that also serves the registration, and {@code plain*} through one
 * that serves none, as {@link MergeByIdBenchmark} does.
 *
 * <p>The generated mappers are compiled with telescope-jpa on the processor's class path, as an
 * application's are, and the setup refuses to run unless a chain whose target holds a reference
 * makes one on both paths with the policy registered, and the runtime path makes none without it,
 * so the {@code registered} rows measure a policy that is there.
 *
 * <p>{@code handWritten} is the control: the receipt built by hand through the same {@link
 * Supplier}, reaching no telescope code, so no change to the chain moves it.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=ChainPolicyBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ChainPolicyBenchmark {

  private URLClassLoader registering;
  private URLClassLoader plain;
  private Supplier<Object> registeredGenerated;
  private Supplier<Object> registeredRuntime;
  private Supplier<Object> plainGenerated;
  private Supplier<Object> plainRuntime;
  private Supplier<Object> handWritten;

  @Setup(Level.Trial)
  public void setup() throws ReflectiveOperationException, IOException {
    final var services = Files.createTempDirectory("chain-policy");
    final var registration = services.resolve("META-INF/services/" + ContainerCopy.Policy.class.getName());
    Files.createDirectories(registration.getParent());
    Files.writeString(registration, "io.github.eschizoid.telescope.jpa.LoadedContainers\n");
    registering = isolated(services);
    plain = isolated(null);
    // The rows can tell the policy's cost only where the policy is there to cost something: with it
    // registered, a chain whose target holds a reference makes it one on both paths, and without
    // it the runtime path knows no reference.
    if (!makesReferences(registering, "generated") || !makesReferences(registering, "runtime")) {
      throw new IllegalStateException("a chain building a reference makes none with the policy registered");
    }
    if (makesReferences(plain, "runtime")) {
      throw new IllegalStateException("the runtime path makes a reference with no policy registered");
    }
    registeredGenerated = drive(registering, "generated");
    registeredRuntime = drive(registering, "runtime");
    plainGenerated = drive(plain, "generated");
    plainRuntime = drive(plain, "runtime");
    handWritten = drive(plain, "hand");
  }

  @TearDown(Level.Trial)
  public void tearDown() throws IOException {
    registering.close();
    plain.close();
  }

  @Benchmark
  public Object registeredGenerated() {
    return registeredGenerated.get();
  }

  @Benchmark
  public Object registeredRuntime() {
    return registeredRuntime.get();
  }

  @Benchmark
  public Object plainGenerated() {
    return plainGenerated.get();
  }

  @Benchmark
  public Object plainRuntime() {
    return plainRuntime.get();
  }

  @Benchmark
  public Object handWritten() {
    return handWritten.get();
  }

  /**
   * The drive of {@code mode} from {@code loader}, run once and checked against the hand-written
   * receipt.
   */
  @SuppressWarnings("unchecked")
  private static Supplier<Object> drive(final ClassLoader loader, final String mode)
    throws ReflectiveOperationException {
    final var type = loader.loadClass(CpDrive.class.getName());
    if (type == CpDrive.class) throw new IllegalStateException("the drive was not loaded apart");
    final var drive = (Supplier<Object>) type.getConstructor(String.class).newInstance(mode);
    final var hand = (Supplier<Object>) type.getConstructor(String.class).newInstance("hand");
    if (!drive.get().equals(hand.get())) throw new IllegalStateException(mode + " maps another receipt");
    return drive;
  }

  /** Whether the parcel chain of {@code mode}, loaded from {@code loader}, makes a reference. */
  private static boolean makesReferences(final ClassLoader loader, final String mode)
    throws ReflectiveOperationException {
    return (boolean) loader
      .loadClass(CpDrive.class.getName())
      .getMethod("makesReferences", String.class)
      .invoke(null, mode);
  }

  /**
   * A loader over this JVM's class path that defines telescope's classes and this module's itself,
   * and serves {@code services}, a directory of service registrations, where it is not null.
   */
  private static URLClassLoader isolated(final Path services) throws MalformedURLException {
    final var urls = new ArrayList<URL>();
    if (services != null) urls.add(services.toUri().toURL());
    for (final var entry : System.getProperty("java.class.path").split(File.pathSeparator))
      urls.add(Path.of(entry).toUri().toURL());
    final var parent = ChainPolicyBenchmark.class.getClassLoader();
    return new URLClassLoader(urls.toArray(URL[]::new), parent) {
      @Override
      protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
        if (!name.startsWith("io.github.eschizoid.telescope.")) return super.loadClass(name, resolve);
        synchronized (getClassLoadingLock(name)) {
          final var loaded = findLoadedClass(name);
          if (loaded != null) return loaded;
          final var found = findClass(name);
          if (resolve) resolveClass(found);
          return found;
        }
      }
    };
  }
}

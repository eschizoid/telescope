package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * A property filled by {@code fromService(Bean::method)}, a method of a bean the mapper is bound
 * to, against the same property filled by {@code from(Static::method)}, a static method taking the
 * source, on both paths. A bound bean should cost what the static method costs, in time and in
 * allocation: {@code with} binds the bean once, and a call hands it to the method it calls.
 *
 * <p>The {@code _generated} rows run the classes telescope-codegen writes for {@link SrvMappers},
 * the served one bound with {@code with(namer)}, and the {@code _runtime} rows the same
 * chains on the runtime path. {@code served_handwritten} builds the target with the getters and the
 * bean's call written out; no change to telescope moves it, so it is the control a run is read
 * against.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=ServiceBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class ServiceBenchmark {

  private SrvPerson person;
  private SrvNamer namer;
  private Mapper<SrvPerson, SrvServedCard> servedGenerated;
  private Mapper<SrvPerson, SrvServedCard> servedRuntime;

  @Setup
  public void setup() {
    person = new SrvPerson("ada", "lovelace", 36);
    namer = new SrvNamer();
    servedGenerated = SrvMappers.SERVED.with(namer);
    servedRuntime = SrvMappers.Runtime.SERVED.with(namer);
    CodePaths.generated(SrvMappers.STATIC.explain(), servedGenerated.explain());
    CodePaths.runtime(SrvMappers.Runtime.STATIC.explain(), servedRuntime.explain());
    final var expected = served_handwritten();
    if (!expected.equals(served_generated()) || !expected.equals(served_runtime())) throw new IllegalStateException(
      "a served chain maps " + person + " otherwise than by hand"
    );
  }

  @Benchmark
  public SrvServedCard served_handwritten() {
    return new SrvServedCard(person.first(), person.last(), person.age(), namer.full(person));
  }

  @Benchmark
  public SrvCard static_generated() {
    return SrvMappers.STATIC.map(person);
  }

  @Benchmark
  public SrvServedCard served_generated() {
    return servedGenerated.map(person);
  }

  @Benchmark
  public SrvCard static_runtime() {
    return SrvMappers.Runtime.STATIC.map(person);
  }

  @Benchmark
  public SrvServedCard served_runtime() {
    return servedRuntime.map(person);
  }
}

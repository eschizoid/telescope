package io.github.eschizoid.telescope.benchmarks;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/**
 * One container whose every element changes type, mapped across cardinality: by the class
 * telescope-codegen writes for its chain in {@link CaMappers}, by the same chain on the runtime
 * path, and by a loop written by hand into a container sized for its elements, which no change to
 * telescope moves, so it is the control a run is read against.
 *
 * <p>{@code SORTED_SET} builds a container ordered by its elements, so each converted element is
 * compared before it goes in; {@code SET} beside it is the same conversion with no order to keep.
 * Each mapping is set up once, so the rows measure using a mapper, never building one.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=ContainerAllocationBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Thread)
public class ContainerAllocationBenchmark {

  @Param({ "0", "16", "256", "4096" })
  public int size;

  @Param({ "LIST", "COPY_ON_WRITE", "MAP", "SET", "SORTED_SET" })
  public String kind;

  private Function<Object, Object> generated;
  private Function<Object, Object> runtime;
  private Function<Object, Object> hand;
  private Object source;

  @Setup
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public void setup() {
    final var values = new ArrayList<CaValue>(size);
    for (int i = 0; i < size; i++) values.add(new CaValue(i));
    final Mapper generatedMapper;
    final Mapper runtimeMapper;
    switch (kind) {
      case "LIST" -> {
        source = new CaLists(values);
        generatedMapper = CaMappers.LIST;
        runtimeMapper = CaMappers.Runtime.LIST;
        hand = in -> {
          final var from = ((CaLists) in).values();
          final List<CaValueDto> out = new ArrayList<>(from.size());
          for (final var value : from) out.add(new CaValueDto(value.n()));
          return new CaListsDto(out);
        };
      }
      case "COPY_ON_WRITE" -> {
        source = new CaCopies(new CopyOnWriteArrayList<>(values));
        generatedMapper = CaMappers.COPY_ON_WRITE;
        runtimeMapper = CaMappers.Runtime.COPY_ON_WRITE;
        hand = in -> {
          final var from = ((CaCopies) in).values();
          final var out = new ArrayList<CaValueDto>(from.size());
          for (final var value : from) out.add(new CaValueDto(value.n()));
          return new CaCopiesDto(new CopyOnWriteArrayList<>(out));
        };
      }
      case "MAP" -> {
        final var map = LinkedHashMap.<Integer, CaValue>newLinkedHashMap(size);
        for (final var value : values) map.put(value.n(), value);
        source = new CaMaps(map);
        generatedMapper = CaMappers.MAP;
        runtimeMapper = CaMappers.Runtime.MAP;
        hand = in -> {
          final var from = ((CaMaps) in).values();
          final var out = LinkedHashMap.<Integer, CaValueDto>newLinkedHashMap(from.size());
          for (final var entry : from.entrySet()) out.put(entry.getKey(), new CaValueDto(entry.getValue().n()));
          return new CaMapsDto(out);
        };
      }
      case "SET" -> {
        source = new CaSets(new LinkedHashSet<>(values));
        generatedMapper = CaMappers.SET;
        runtimeMapper = CaMappers.Runtime.SET;
        hand = in -> {
          final var from = ((CaSets) in).values();
          final var out = LinkedHashSet.<CaValueDto>newLinkedHashSet(from.size());
          for (final var value : from) out.add(new CaValueDto(value.n()));
          return new CaSetsDto(out);
        };
      }
      case "SORTED_SET" -> {
        final var ranked = new TreeSet<CaRanked>();
        for (int i = 0; i < size; i++) ranked.add(new CaRanked(i));
        source = new CaSorteds(ranked);
        generatedMapper = CaMappers.SORTED_SET;
        runtimeMapper = CaMappers.Runtime.SORTED_SET;
        hand = in -> {
          final var out = new TreeSet<CaRankedDto>();
          for (final var value : ((CaSorteds) in).values()) out.add(new CaRankedDto(value.n()));
          return new CaSortedsDto(out);
        };
      }
      default -> throw new IllegalArgumentException(kind);
    }
    CodePaths.generated(generatedMapper.explain());
    CodePaths.runtime(runtimeMapper.explain());
    generated = generatedMapper::map;
    runtime = runtimeMapper::map;
    final var expected = hand.apply(source);
    for (final var mapping : List.of(generated, runtime)) {
      if (!expected.equals(mapping.apply(source))) throw new IllegalStateException(
        kind + " maps otherwise than by hand"
      );
    }
  }

  @Benchmark
  public Object generated() {
    return generated.apply(source);
  }

  @Benchmark
  public Object runtime() {
    return runtime.apply(source);
  }

  @Benchmark
  public Object handWritten() {
    return hand.apply(source);
  }
}

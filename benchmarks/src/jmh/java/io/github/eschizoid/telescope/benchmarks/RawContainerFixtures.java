package io.github.eschizoid.telescope.benchmarks;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.util.List;

/**
 * Raw container subtypes, the shape {@code class ImageUrls extends ArrayList<ImageUrl>}, which no
 * other benchmark fixture has. A raw subtype declares only its implicit no-argument constructor,
 * because Java does not inherit constructors, so a mapper cannot size it from the source the way it
 * sizes a JDK implementation.
 *
 * <p>The element types differ across the pair, so each element is converted in a loop rather than
 * copied by {@code addAll} or {@code putAll}: that loop is where a hash container grows its table
 * repeatedly instead of once.
 *
 * <p>The {@code plain} field is the mixed shape, an interface on the source side and a raw subtype
 * on the target side.
 */
record RawUrlA(String url) {}

record RawUrlB(String url) {}

record RawHolderA(RawListA urls, RawMapA index, List<RawUrlA> plain) {}

record RawHolderB(RawListB urls, RawMapB index, RawListB plain) {}

/**
 * The chain {@link RawContainerBenchmark} measures, whose code telescope-codegen writes, and the
 * same chain in a nested class, for which none is written, so it runs on the runtime path.
 */
interface RawMappers {
  Mapper<RawHolderA, RawHolderB> HOLDER = map(RawHolderA.class).to(RawHolderB.class);

  final class Runtime {

    private Runtime() {}

    static final Mapper<RawHolderA, RawHolderB> HOLDER = map(RawHolderA.class).to(RawHolderB.class);
  }
}

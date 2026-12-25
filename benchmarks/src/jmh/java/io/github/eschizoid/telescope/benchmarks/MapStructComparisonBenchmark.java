package io.github.eschizoid.telescope.benchmarks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;

/**
 * A bean mapped into a record four ways, on the same objects at five tiers: by hand, by MapStruct's
 * generated mapper, by the class telescope-codegen writes for a {@code map(...).to(...)} chain, and
 * by the same chain on the runtime path, with no generated code.
 *
 * <ul>
 *   <li>{@code flat_*}: five scalar properties.
 *   <li>{@code nested_*}: two scalars and one nested object.
 *   <li>{@code deep_*}: three levels and two lists, a company of two departments of three teams.
 *   <li>{@code set_*} and {@code map_*}: a {@code Set} and a {@code Map} of 100 teams, past the top
 *       of a power-of-two band, so a hash table sized from the element count resizes and one sized
 *       for it does not. A list has no table, so only these two tiers show how a rebuild sizes one.
 * </ul>
 *
 * <p>The rows of each tier:
 *
 * <ul>
 *   <li>{@code _handwritten}: the reads, the null checks MapStruct makes and the constructor calls
 *       written out, with each container sized for its elements. No change to telescope or
 *       MapStruct moves it, so it is the control a run is read against.
 *   <li>{@code _mapstruct}: MapStruct 1.6.3's generated implementation, held in a static {@code
 *       INSTANCE}, its interface declaring one method per pair and no {@code @Mapping}.
 *   <li>{@code _telescope_generated}: the chain a field of {@link McChainMappers} holds, running
 *       the class telescope-codegen wrote for it.
 *   <li>{@code _telescope_runtime}: the same chain in {@link McChainMappers.Runtime}, which runs on
 *       the runtime path, as a chain does where the processor did not compile it.
 * </ul>
 *
 * <p>The setup refuses to run when a generated row would run on the runtime path, a runtime row
 * would run generated code, or any row maps another value than the hand-written one.
 *
 * <pre>{@code
 * ./gradlew :benchmarks:jmh -Pjmh.includes=MapStructComparisonBenchmark -Pjmh.profilers=gc
 * }</pre>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class MapStructComparisonBenchmark {

  /** Past the top of a power-of-two band, where a table built from an element count resizes. */
  private static final int CONTAINER_SIZE = 100;

  private McFlatBean flat;
  private McNestedBean nested;
  private McCompanyBean deep;
  private McSetBean set;
  private McMapBean map;

  @Setup
  public void setup() {
    flat = new McFlatBean(42L, "alice@example.com", "Alice", 30, true);
    nested = new McNestedBean(7L, "bob@example.com", new McAddressBean("123 Main St", "Brooklyn", "11201"));
    deep = company();
    final var teams = LinkedHashSet.<McTeamBean>newLinkedHashSet(CONTAINER_SIZE);
    final var teamsByName = LinkedHashMap.<String, McTeamBean>newLinkedHashMap(CONTAINER_SIZE);
    for (var i = 0; i < CONTAINER_SIZE; i++) {
      teams.add(new McTeamBean("team" + i, i));
      teamsByName.put("k" + i, new McTeamBean("team" + i, i));
    }
    set = new McSetBean("acme", teams);
    map = new McMapBean("acme", teamsByName);
    CodePaths.generated(
      McChainMappers.FLAT.explain(),
      McChainMappers.NESTED.explain(),
      McChainMappers.DEEP.explain(),
      McChainMappers.SET.explain(),
      McChainMappers.MAP.explain()
    );
    CodePaths.runtime(
      McChainMappers.Runtime.FLAT.explain(),
      McChainMappers.Runtime.NESTED.explain(),
      McChainMappers.Runtime.DEEP.explain(),
      McChainMappers.Runtime.SET.explain(),
      McChainMappers.Runtime.MAP.explain()
    );
    same(flatHand(), McFlatMapStruct.INSTANCE.toRec(flat), McChainMappers.FLAT.map(flat));
    same(flatHand(), McChainMappers.Runtime.FLAT.map(flat));
    same(nestedHand(), McNestedMapStruct.INSTANCE.toRec(nested), McChainMappers.NESTED.map(nested));
    same(nestedHand(), McChainMappers.Runtime.NESTED.map(nested));
    same(deepHand(), McDeepMapStruct.INSTANCE.toRec(deep), McChainMappers.DEEP.map(deep));
    same(deepHand(), McChainMappers.Runtime.DEEP.map(deep));
    same(setHand(), McContainerMapStruct.INSTANCE.toSetRec(set), McChainMappers.SET.map(set));
    same(setHand(), McChainMappers.Runtime.SET.map(set));
    same(mapHand(), McContainerMapStruct.INSTANCE.toMapRec(map), McChainMappers.MAP.map(map));
    same(mapHand(), McChainMappers.Runtime.MAP.map(map));
  }

  private static void same(final Object expected, final Object... produced) {
    for (final var each : produced)
      if (!expected.equals(each)) throw new IllegalStateException(each + " differs from " + expected);
  }

  // ---------- flat ----------

  @Benchmark
  public void flat_handwritten(final Blackhole bh) {
    bh.consume(flatHand());
  }

  @Benchmark
  public void flat_mapstruct(final Blackhole bh) {
    bh.consume(McFlatMapStruct.INSTANCE.toRec(flat));
  }

  @Benchmark
  public void flat_telescope_generated(final Blackhole bh) {
    bh.consume(McChainMappers.FLAT.map(flat));
  }

  @Benchmark
  public void flat_telescope_runtime(final Blackhole bh) {
    bh.consume(McChainMappers.Runtime.FLAT.map(flat));
  }

  private McFlatRec flatHand() {
    final var bean = flat;
    return new McFlatRec(bean.getId(), bean.getEmail(), bean.getName(), bean.getAge(), bean.isActive());
  }

  // ---------- nested ----------

  @Benchmark
  public void nested_handwritten(final Blackhole bh) {
    bh.consume(nestedHand());
  }

  @Benchmark
  public void nested_mapstruct(final Blackhole bh) {
    bh.consume(McNestedMapStruct.INSTANCE.toRec(nested));
  }

  @Benchmark
  public void nested_telescope_generated(final Blackhole bh) {
    bh.consume(McChainMappers.NESTED.map(nested));
  }

  @Benchmark
  public void nested_telescope_runtime(final Blackhole bh) {
    bh.consume(McChainMappers.Runtime.NESTED.map(nested));
  }

  private McNestedRec nestedHand() {
    final var bean = nested;
    final var address = bean.getAddress();
    return new McNestedRec(
      bean.getId(),
      bean.getEmail(),
      address == null ? null : new McAddressRec(address.getStreet(), address.getCity(), address.getZip())
    );
  }

  // ---------- deep ----------

  @Benchmark
  public void deep_handwritten(final Blackhole bh) {
    bh.consume(deepHand());
  }

  @Benchmark
  public void deep_mapstruct(final Blackhole bh) {
    bh.consume(McDeepMapStruct.INSTANCE.toRec(deep));
  }

  @Benchmark
  public void deep_telescope_generated(final Blackhole bh) {
    bh.consume(McChainMappers.DEEP.map(deep));
  }

  @Benchmark
  public void deep_telescope_runtime(final Blackhole bh) {
    bh.consume(McChainMappers.Runtime.DEEP.map(deep));
  }

  private McCompanyRec deepHand() {
    final var company = deep;
    final var departments = company.getDepartments();
    List<McDeptRec> deptRecs = null;
    if (departments != null) {
      deptRecs = new ArrayList<>(departments.size());
      for (final var department : departments) deptRecs.add(department == null ? null : dept(department));
    }
    return new McCompanyRec(company.getName(), deptRecs);
  }

  private static McDeptRec dept(final McDeptBean department) {
    final var teams = department.getTeams();
    List<McTeamRec> teamRecs = null;
    if (teams != null) {
      teamRecs = new ArrayList<>(teams.size());
      for (final var team : teams)
        teamRecs.add(team == null ? null : new McTeamRec(team.getName(), team.getHeadcount()));
    }
    return new McDeptRec(department.getName(), teamRecs);
  }

  // ---------- Set of 100 ----------

  @Benchmark
  public void set_handwritten(final Blackhole bh) {
    bh.consume(setHand());
  }

  @Benchmark
  public void set_mapstruct(final Blackhole bh) {
    bh.consume(McContainerMapStruct.INSTANCE.toSetRec(set));
  }

  @Benchmark
  public void set_telescope_generated(final Blackhole bh) {
    bh.consume(McChainMappers.SET.map(set));
  }

  @Benchmark
  public void set_telescope_runtime(final Blackhole bh) {
    bh.consume(McChainMappers.Runtime.SET.map(set));
  }

  private McSetRec setHand() {
    final var holder = set;
    final var teams = holder.getTeams();
    LinkedHashSet<McTeamRec> teamRecs = null;
    if (teams != null) {
      teamRecs = LinkedHashSet.newLinkedHashSet(teams.size());
      for (final var team : teams)
        teamRecs.add(team == null ? null : new McTeamRec(team.getName(), team.getHeadcount()));
    }
    return new McSetRec(holder.getName(), teamRecs);
  }

  // ---------- Map of 100 ----------

  @Benchmark
  public void map_handwritten(final Blackhole bh) {
    bh.consume(mapHand());
  }

  @Benchmark
  public void map_mapstruct(final Blackhole bh) {
    bh.consume(McContainerMapStruct.INSTANCE.toMapRec(map));
  }

  @Benchmark
  public void map_telescope_generated(final Blackhole bh) {
    bh.consume(McChainMappers.MAP.map(map));
  }

  @Benchmark
  public void map_telescope_runtime(final Blackhole bh) {
    bh.consume(McChainMappers.Runtime.MAP.map(map));
  }

  private McMapRec mapHand() {
    final var holder = map;
    final var teams = holder.getTeams();
    LinkedHashMap<String, McTeamRec> teamRecs = null;
    if (teams != null) {
      teamRecs = LinkedHashMap.newLinkedHashMap(teams.size());
      for (final var entry : teams.entrySet()) {
        final var team = entry.getValue();
        teamRecs.put(entry.getKey(), team == null ? null : new McTeamRec(team.getName(), team.getHeadcount()));
      }
    }
    return new McMapRec(holder.getName(), teamRecs);
  }

  // ---------- fixtures ----------

  private static McCompanyBean company() {
    final var teamsA = List.of(new McTeamBean("Platform", 8), new McTeamBean("Tools", 5), new McTeamBean("Infra", 7));
    final var teamsB = List.of(new McTeamBean("Frontend", 6), new McTeamBean("Mobile", 4), new McTeamBean("Design", 3));
    final var departments = List.of(new McDeptBean("Engineering", teamsA), new McDeptBean("Product", teamsB));
    return new McCompanyBean("Acme", departments);
  }
}

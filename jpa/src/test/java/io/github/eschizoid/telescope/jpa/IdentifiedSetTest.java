package io.github.eschizoid.telescope.jpa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.jpa.fixtures.AdderDrawer;
import io.github.eschizoid.telescope.jpa.fixtures.AdderDrawerEdit;
import io.github.eschizoid.telescope.jpa.fixtures.AdderDrawerForm;
import io.github.eschizoid.telescope.jpa.fixtures.DataLine;
import io.github.eschizoid.telescope.jpa.fixtures.DrawerLine;
import io.github.eschizoid.telescope.jpa.fixtures.DrawerMappers;
import io.github.eschizoid.telescope.jpa.fixtures.IdLine;
import io.github.eschizoid.telescope.jpa.fixtures.KeyLine;
import io.github.eschizoid.telescope.jpa.fixtures.SetterDrawer;
import io.github.eschizoid.telescope.jpa.fixtures.SetterDrawerEdit;
import io.github.eschizoid.telescope.jpa.fixtures.SetterDrawerForm;
import io.github.eschizoid.telescope.jpa.fixtures.Shop;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A set of entities equal by their identifier, the common kind, written in place by an edit mapper:
 * two held lines changed, one left out and one new line added are written as such, on into and
 * patchInto, on the generated path and the runtime path, through an adder and through a setter. A
 * line equal to another of the same identifier through {@code Objects.equals}, one equal only when
 * both carry one, and one equal by every property as Lombok's {@code @Data} writes it each hold the
 * same answer. Every converted line carries no identifier, since an edit mapper writes no generated
 * one, so the conversions of an identifier-equal line are all equal to each other while the lines
 * they are written into are not.
 */
class IdentifiedSetTest {

  private static Shop shop;

  @BeforeAll
  static void open() {
    shop = Shop.open("identified-set");
  }

  @AfterAll
  static void close() {
    shop.close();
  }

  private static <D> List<Function<D, Set<?>>> setsOf(
    final Function<D, Set<IdLine>> ids,
    final Function<D, Set<KeyLine>> keys,
    final Function<D, Set<DataLine>> data
  ) {
    return List.of(ids::apply, keys::apply, data::apply);
  }

  private static Long idOf(final Object line) {
    return switch (line) {
      case IdLine l -> l.getId();
      case KeyLine l -> l.getId();
      case DataLine l -> l.getId();
      default -> throw new IllegalArgumentException(String.valueOf(line));
    };
  }

  private static String skuOf(final Object line) {
    return switch (line) {
      case IdLine l -> l.getSku();
      case KeyLine l -> l.getSku();
      case DataLine l -> l.getSku();
      default -> throw new IllegalArgumentException(String.valueOf(line));
    };
  }

  private static int quantityOf(final Object line) {
    return switch (line) {
      case IdLine l -> l.getQuantity();
      case KeyLine l -> l.getQuantity();
      case DataLine l -> l.getQuantity();
      default -> throw new IllegalArgumentException(String.valueOf(line));
    };
  }

  /** What an edit sends for {@code held}: a and b with new quantities, c left out, d new. */
  private static Set<DrawerLine> sent(final Collection<?> held) {
    final var sent = new LinkedHashSet<DrawerLine>();
    for (final var line : held) {
      switch (skuOf(line)) {
        case "a" -> sent.add(new DrawerLine(idOf(line), "a", 10));
        case "b" -> sent.add(new DrawerLine(idOf(line), "b", 20));
        default -> {
        }
      }
    }
    sent.add(new DrawerLine(null, "d", 4));
    return sent;
  }

  /** Each line of {@code set} by its sku, with its quantity. */
  private static Map<String, Integer> quantities(final Collection<?> set) {
    final var quantities = new TreeMap<String, Integer>();
    for (final var line : set) quantities.put(skuOf(line), quantityOf(line));
    return quantities;
  }

  private static String entities() {
    final var statistics = shop.statistics();
    return (
      statistics.getEntityInsertCount() +
      " INSERT, " +
      statistics.getEntityUpdateCount() +
      " UPDATE, " +
      statistics.getEntityDeleteCount() +
      " DELETE"
    );
  }

  /**
   * Seeds a drawer through {@code fill}, writes it through {@code write} with what {@link #sent}
   * makes of each set, and checks what each set then holds and what the flush issued.
   */
  private static <D> void writesInPlace(
    final String path,
    final Class<D> type,
    final Function<Shop, Long> seed,
    final List<Function<D, Set<?>>> sets,
    final BiConsumer<D, List<Set<DrawerLine>>> write
  ) {
    final var id = seed.apply(shop);
    shop.withEntity(
      type,
      id,
      drawer -> {
        for (final var set : sets) set.apply(drawer).size();
        return null;
      },
      drawer -> {
        final var kept = new IdentityHashMap<Object, Boolean>();
        final var sent = new ArrayList<Set<DrawerLine>>();
        for (final var set : sets) {
          for (final var line : set.apply(drawer)) if (!skuOf(line).equals("c")) kept.put(line, true);
          sent.add(sent(set.apply(drawer)));
        }
        write.accept(drawer, sent);
        for (final var set : sets) {
          final var held = set.apply(drawer);
          final var kind = held.isEmpty() ? "" : held.iterator().next().getClass().getSimpleName();
          assertEquals(Map.of("a", 10, "b", 20, "d", 4), quantities(held), () -> path + ", " + kind);
          for (final var line : held)
            if (!skuOf(line).equals("d")) assertSame(
              Boolean.TRUE,
              kept.get(line),
              () -> path + ", " + kind + ": the held line " + skuOf(line) + " was replaced"
            );
        }
        return null;
      }
    );
    assertEquals("3 INSERT, 6 UPDATE, 3 DELETE", entities(), path);
  }

  // Each line is persisted before a set takes it: lines equal by their identifier are all equal
  // while none has one, and a set holding them before then would keep one.
  private static Long seedAdder(final Shop shop) {
    return shop.inSession(session -> {
      final var drawer = new AdderDrawer();
      session.persist(drawer);
      for (final var sku : List.of("a", "b", "c")) {
        final var id = new IdLine(sku, 1);
        final var key = new KeyLine(sku, 1);
        final var data = new DataLine(sku, 1);
        session.persist(id);
        session.persist(key);
        session.persist(data);
        drawer.addIdLine(id);
        drawer.addKeyLine(key);
        drawer.addDataLine(data);
      }
      return drawer.getId();
    });
  }

  private static Long seedSetter(final Shop shop) {
    return shop.inSession(session -> {
      final var drawer = new SetterDrawer();
      session.persist(drawer);
      for (final var sku : List.of("a", "b", "c")) {
        final var id = new IdLine(sku, 1);
        final var key = new KeyLine(sku, 1);
        final var data = new DataLine(sku, 1);
        session.persist(id);
        session.persist(key);
        session.persist(data);
        drawer.getIdLines().add(id);
        drawer.getKeyLines().add(key);
        drawer.getDataLines().add(data);
      }
      return drawer.getId();
    });
  }

  /** Each path's write of an adder drawer, by name. */
  private static Map<String, BiConsumer<AdderDrawer, List<Set<DrawerLine>>>> adderPaths() {
    final Map<String, BiConsumer<AdderDrawer, List<Set<DrawerLine>>>> paths = new LinkedHashMap<>();
    paths.put("generated into", (d, s) ->
      DrawerMappers.ADDER_FORM.into(d, new AdderDrawerForm(d.getId(), s.get(0), s.get(1), s.get(2)))
    );
    paths.put("generated patchInto", (d, s) ->
      DrawerMappers.ADDER_FORM.patchInto(d, new AdderDrawerForm(null, s.get(0), s.get(1), s.get(2)))
    );
    paths.put("runtime into", (d, s) ->
      DrawerMappers.ADDER_EDIT.into(d, new AdderDrawerEdit(d.getId(), s.get(0), s.get(1), s.get(2)))
    );
    paths.put("runtime patchInto", (d, s) ->
      DrawerMappers.ADDER_EDIT.patchInto(d, new AdderDrawerEdit(null, s.get(0), s.get(1), s.get(2)))
    );
    return paths;
  }

  /** Each path's write of a setter drawer, by name. */
  private static Map<String, BiConsumer<SetterDrawer, List<Set<DrawerLine>>>> setterPaths() {
    final Map<String, BiConsumer<SetterDrawer, List<Set<DrawerLine>>>> paths = new LinkedHashMap<>();
    paths.put("generated into", (d, s) ->
      DrawerMappers.SETTER_FORM.into(d, new SetterDrawerForm(d.getId(), s.get(0), s.get(1), s.get(2)))
    );
    paths.put("generated patchInto", (d, s) ->
      DrawerMappers.SETTER_FORM.patchInto(d, new SetterDrawerForm(null, s.get(0), s.get(1), s.get(2)))
    );
    paths.put("runtime into", (d, s) ->
      DrawerMappers.SETTER_EDIT.into(d, new SetterDrawerEdit(d.getId(), s.get(0), s.get(1), s.get(2)))
    );
    paths.put("runtime patchInto", (d, s) ->
      DrawerMappers.SETTER_EDIT.patchInto(d, new SetterDrawerEdit(null, s.get(0), s.get(1), s.get(2)))
    );
    return paths;
  }

  @Test
  @DisplayName("through an adder, two changed lines, one left out and one new are written as such, on every path")
  void throughAnAdder() {
    final var sets = setsOf(AdderDrawer::getIdLines, AdderDrawer::getKeyLines, AdderDrawer::getDataLines);
    for (final var path : adderPaths().entrySet())
      writesInPlace(path.getKey(), AdderDrawer.class, IdentifiedSetTest::seedAdder, sets, path.getValue());
  }

  @Test
  @DisplayName("through a setter, two changed lines, one left out and one new are written as such, on every path")
  void throughASetter() {
    final var sets = setsOf(SetterDrawer::getIdLines, SetterDrawer::getKeyLines, SetterDrawer::getDataLines);
    for (final var path : setterPaths().entrySet())
      writesInPlace(path.getKey(), SetterDrawer.class, IdentifiedSetTest::seedSetter, sets, path.getValue());
  }

  /** What an edit sends for {@code held}: every held line as it is, and two new lines. */
  private static Set<DrawerLine> twoNew(final Collection<?> held) {
    final var sent = new LinkedHashSet<DrawerLine>();
    for (final var line : held) sent.add(new DrawerLine(idOf(line), skuOf(line), quantityOf(line)));
    sent.add(new DrawerLine(null, "d", 4));
    sent.add(new DrawerLine(null, "e", 5));
    return sent;
  }

  /**
   * Seeds a drawer, sends it two new lines in each set, and checks that the write is refused naming
   * the set of lines equal by a null identifier, before anything is written.
   */
  private static <D> void twoNewLinesAreRefused(
    final String path,
    final Class<D> type,
    final Function<Shop, Long> seed,
    final List<Function<D, Set<?>>> sets,
    final BiConsumer<D, List<Set<DrawerLine>>> write
  ) {
    final var id = seed.apply(shop);
    shop.withEntity(
      type,
      id,
      drawer -> {
        for (final var set : sets) set.apply(drawer).size();
        return null;
      },
      drawer -> {
        final var sent = new ArrayList<Set<DrawerLine>>();
        for (final var set : sets) sent.add(twoNew(set.apply(drawer)));
        final var refused = assertThrows(IllegalArgumentException.class, () -> write.accept(drawer, sent), path);
        assertTrue(refused.getMessage().contains("'idLines'"), refused::getMessage);
        for (final var set : sets)
          assertEquals(
            Map.of("a", 1, "b", 1, "c", 1),
            quantities(set.apply(drawer)),
            () -> path + ": a set was written"
          );
        return null;
      }
    );
    assertEquals("0 INSERT, 0 UPDATE, 0 DELETE", entities(), path);
  }

  @Test
  @DisplayName(
    "two new lines equal by their null identifier are refused before anything is written, through an adder and a setter"
  )
  void twoNewLinesEqualByANullIdentifier() {
    final var adderSets = setsOf(AdderDrawer::getIdLines, AdderDrawer::getKeyLines, AdderDrawer::getDataLines);
    for (final var path : adderPaths().entrySet())
      twoNewLinesAreRefused(
        "adder, " + path.getKey(),
        AdderDrawer.class,
        IdentifiedSetTest::seedAdder,
        adderSets,
        path.getValue()
      );
    final var setterSets = setsOf(SetterDrawer::getIdLines, SetterDrawer::getKeyLines, SetterDrawer::getDataLines);
    for (final var path : setterPaths().entrySet())
      twoNewLinesAreRefused(
        "setter, " + path.getKey(),
        SetterDrawer.class,
        IdentifiedSetTest::seedSetter,
        setterSets,
        path.getValue()
      );
  }
}

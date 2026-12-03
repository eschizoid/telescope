package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.edits;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.EditMapper;
import io.github.eschizoid.telescope.jpa.edits.StaleEditException;
import io.github.eschizoid.telescope.jpa.fixtures.assigned.Bin;
import io.github.eschizoid.telescope.jpa.fixtures.assigned.BinListSent;
import io.github.eschizoid.telescope.jpa.fixtures.assigned.BinMappers;
import io.github.eschizoid.telescope.jpa.fixtures.assigned.BinSent;
import io.github.eschizoid.telescope.jpa.fixtures.assigned.Part;
import io.github.eschizoid.telescope.jpa.fixtures.assigned.PartSent;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins, on both paths, that an element whose identifier the application assigns is checked against
 * the held element it names when the sent and converted collections do not line up: a set sent into
 * a set, and a list sent into a set. Each converted element is paired with the sent element naming
 * the same identifier, so a stale one refuses the edit before anything is written, a current one is
 * written in place, one identifier sent twice is refused, and an element naming no held one is
 * added. A version on a getter is checked as one on a field, and an entity with no identifier is
 * named without one.
 */
class AssignedIdentifierVersionTest {

  /** The runtime edit mappers of the same pairs. */
  static final class Runtime {

    static final EditMapper<BinSent, Bin> SET = edits(BinSent.class, Bin.class);

    static final EditMapper<BinListSent, Bin> LIST = edits(BinListSent.class, Bin.class);

    static final EditMapper<PartSent, Part> PART = edits(PartSent.class, Part.class);
  }

  /** A write of parts into a bin, through one mapper, by one operation. */
  private record Write(String name, BiConsumer<Bin, List<PartSent>> apply) {}

  private static List<Write> writes() {
    final var writes = new ArrayList<Write>();
    final Map<String, EditMapper<BinSent, Bin>> sets = Map.of("generated", BinMappers.SET, "runtime", Runtime.SET);
    final Map<String, EditMapper<BinListSent, Bin>> lists = Map.of(
      "generated",
      BinMappers.LIST,
      "runtime",
      Runtime.LIST
    );
    for (final var path : List.of("generated", "runtime")) {
      final var set = sets.get(path);
      final var list = lists.get(path);
      writes.add(new Write(path + " set into", (bin, parts) -> set.into(bin, new BinSent(0L, Set.copyOf(parts)))));
      writes.add(
        new Write(path + " set patchInto", (bin, parts) -> set.patchInto(bin, new BinSent(0L, Set.copyOf(parts))))
      );
      writes.add(new Write(path + " list into", (bin, parts) -> list.into(bin, new BinListSent(0L, parts))));
      writes.add(new Write(path + " list patchInto", (bin, parts) -> list.patchInto(bin, new BinListSent(0L, parts))));
    }
    return writes;
  }

  /** A bin at version 0 holding parts a1 and a2, each at version 1. */
  private static Bin held() {
    final var bin = new Bin(1L, 0L);
    for (final var sku : List.of("a1", "a2")) {
      final var part = new Part(sku, 1L, 1);
      part.setBin(bin);
      bin.getParts().add(part);
    }
    return bin;
  }

  private static Map<String, Part> bySku(final Collection<Part> parts) {
    final var bySku = new HashMap<String, Part>();
    for (final var part : parts) bySku.put(part.getSku(), part);
    return bySku;
  }

  @Test
  @DisplayName("a stale part, sent in a set or a list into the bin's set, refuses the edit before anything is written")
  void aStalePartIsRefused() {
    for (final var write : writes()) {
      final var bin = held();
      final var before = bySku(bin.getParts());
      final var refused = assertThrows(StaleEditException.class, () ->
        write.apply().accept(bin, List.of(new PartSent("a1", 1L, 9), new PartSent("a2", 0L, 9)))
      );
      assertEquals(
        "Part a2 has changed since the edit read it: Part.version is 1, and the edit sends 0. Read it again and" +
          " resend the edit.",
        refused.getMessage(),
        write.name()
      );
      assertSame(before.get("a2"), refused.getEntity(), write.name());
      assertEquals(before, bySku(bin.getParts()), write.name() + ": the bin holds the parts it held");
      for (final var part : bin.getParts()) assertEquals(1, part.getQuantity(), write.name() + ": nothing is written");
    }
  }

  @Test
  @DisplayName("current parts are written into the held ones, and a part naming no held one is added")
  void currentPartsAreWrittenInPlace() {
    for (final var write : writes()) {
      final var bin = held();
      final var before = bySku(bin.getParts());
      write.apply().accept(bin, List.of(new PartSent("a1", 1L, 7), new PartSent("a3", null, 3)));
      final var after = bySku(bin.getParts());
      assertEquals(Set.of("a1", "a3"), after.keySet(), write.name());
      assertSame(before.get("a1"), after.get("a1"), write.name() + ": written in place");
      assertEquals(7, after.get("a1").getQuantity(), write.name());
      assertEquals(3, after.get("a3").getQuantity(), write.name());
    }
  }

  @Test
  @DisplayName("a part sent with no identifier is added beside the current one it pairs nothing with")
  void aPartWithNoIdentifierIsAdded() {
    for (final var write : writes()) {
      final var bin = held();
      final var before = bySku(bin.getParts());
      write.apply().accept(bin, List.of(new PartSent("a1", 1L, 7), new PartSent(null, null, 5)));
      final var after = bySku(bin.getParts());
      assertEquals(2, after.size(), write.name());
      assertSame(before.get("a1"), after.get("a1"), write.name());
      assertEquals(7, after.get("a1").getQuantity(), write.name());
      assertEquals(5, after.get(null).getQuantity(), write.name());
    }
  }

  @Test
  @DisplayName("one identifier sent twice in a list into a set is refused, before anything is written")
  void anIdentifierSentTwiceIsRefused() {
    for (final var write : writes()) {
      if (!write.name().contains("list")) continue;
      final var bin = held();
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        write.apply().accept(bin, List.of(new PartSent("a1", 1L, 7), new PartSent("a1", 1L, 8)))
      );
      assertTrue(refused.getMessage().contains("Two converted elements carry the identifier a1 of Part"), write.name());
      assertEquals(1, bySku(bin.getParts()).get("a1").getQuantity(), write.name());
    }
  }

  /** An entity whose version is declared on its getter. */
  @Entity
  public static class Dial {

    private Long id;
    private Long version;
    private String label;

    public Dial() {}

    public Dial(final Long id, final Long version) {
      this.id = id;
      this.version = version;
    }

    @Id
    @GeneratedValue
    public Long getId() {
      return id;
    }

    @Version
    public Long getVersion() {
      return version;
    }

    public String getLabel() {
      return label;
    }

    public void setLabel(final String label) {
      this.label = label;
    }
  }

  public record DialSent(Long version, String label) {}

  /** A class that is no entity, so has no identifier to be named by, holding a version. */
  public static class Gauge {

    @Version
    private Long version;

    private String label;

    public Gauge() {}

    public Gauge(final Long version) {
      this.version = version;
    }

    public Long getVersion() {
      return version;
    }

    public String getLabel() {
      return label;
    }

    public void setLabel(final String label) {
      this.label = label;
    }
  }

  public record GaugeSent(Long version, String label) {}

  @Test
  @DisplayName("a version declared on a getter is checked, and an entity with no identifier is named without one")
  void aGetterVersionAndANamelessEntity() {
    final var dials = edits(DialSent.class, Dial.class);
    final var dial = new Dial(5L, 2L);
    assertEquals(
      "Dial 5 has changed since the edit read it: Dial.version is 2, and the edit sends 1. Read it again and resend" +
        " the edit.",
      assertThrows(StaleEditException.class, () -> dials.patchInto(dial, new DialSent(1L, "x"))).getMessage()
    );
    dials.patchInto(dial, new DialSent(2L, "x"));
    assertEquals("x", dial.getLabel());

    final var gauges = edits(GaugeSent.class, Gauge.class);
    final var gauge = new Gauge(2L);
    assertEquals(
      "Gauge has changed since the edit read it: Gauge.version is 2, and the edit sends 1. Read it again and resend" +
        " the edit.",
      assertThrows(StaleEditException.class, () -> gauges.patchInto(gauge, new GaugeSent(1L, "x"))).getMessage()
    );
  }

  @Test
  @DisplayName("a trace says the version is checked against the held one, and never written")
  void aTraceSaysTheVersionIsChecked() {
    final var trace = edits(DialSent.class, Dial.class).trace(new DialSent(1L, "x")).toString();
    assertTrue(trace.contains("checked against the held version, never written"), trace);
  }
}

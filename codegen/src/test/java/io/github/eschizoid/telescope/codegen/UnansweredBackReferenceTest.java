package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A back-reference a {@code @OneToMany(mappedBy)} names that no container policy answers, as where
 * telescope-jpa is absent: each element a chain makes for the collection is read once the
 * collection is written, and one that points at no owner is refused, naming its place. An owner
 * whose setter points each element at itself, an element whose own conversion fills the
 * back-reference from what was sent, and a change that makes no element are not refused. With
 * telescope-jpa the module answers the declaration and every element points at its owner. The build
 * runs these tests both ways, and each scenario gives one answer on both paths.
 */
class UnansweredBackReferenceTest {

  /** Whether telescope-jpa is on the class path, so {@code mappedBy} names a back-reference. */
  private static final boolean JPA = present("io.github.eschizoid.telescope.jpa.LoadedContainers");

  private static boolean present(final String name) {
    try {
      Class.forName(name);
      return true;
    } catch (final ClassNotFoundException absent) {
      return false;
    }
  }

  private static final String HEAD = """
    package unans;

    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.Updater;
    import jakarta.persistence.*;
    import java.util.*;

    """;

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("unans." + name, HEAD + text);
  }

  private static final String RACK = """
    public class Rack {
      @OneToMany(mappedBy = "rack") private List<Slot> slots = new ArrayList<>();
      public List<Slot> getSlots() { return slots; }
      public void setSlots(List<Slot> v) { slots = v; }
    }
    """;

  private static final String SLOT = """
    public class Slot {
      private Long id;
      private String code;
      @ManyToOne private Rack rack;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public String getCode() { return code; }
      public void setCode(String v) { code = v; }
      public Rack getRack() { return rack; }
      public void setRack(Rack v) { rack = v; }
    }
    """;

  /** An owner whose setter points each element at itself. */
  private static final String TIED = """
    public class Tied {
      @OneToMany(mappedBy = "tied") private List<Peg> pegs = new ArrayList<>();
      public List<Peg> getPegs() { return pegs; }
      public void setPegs(List<Peg> v) { pegs = v; for (final var peg : v) peg.setTied(this); }
    }
    """;

  private static final String PEG = """
    public class Peg {
      private String code;
      @ManyToOne private Tied tied;
      public String getCode() { return code; }
      public void setCode(String v) { code = v; }
      public Tied getTied() { return tied; }
      public void setTied(Tied v) { tied = v; }
    }
    """;

  private static final String MODEL = """
    public final class Model {
      private Model() {}

      static final Mapper<SlotIn, Slot> NEW_SLOT = map(SlotIn.class).to(Slot.class).set(Slot::getId).to(null).set(Slot::getRack).to(null);
      static final Mapper<RackIn, Rack> NEW_RACK = map(RackIn.class).to(Rack.class).each(Rack::getSlots, NEW_SLOT);
      static final Mapper<PegIn, Peg> NEW_PEG = map(PegIn.class).to(Peg.class).set(Peg::getTied).to(null);
      static final Mapper<TiedIn, Tied> NEW_TIED = map(TiedIn.class).to(Tied.class).each(Tied::getPegs, NEW_PEG);
      static final Updater<SlotEdit, Slot> SLOT = apply(SlotEdit.class).to(Slot.class).matching(Slot::getId).protect(Slot::getRack);
      static final Updater<RackEdit, Rack> RACK = apply(RackEdit.class).to(Rack.class).each(Rack::getSlots, SLOT);

      private static String slots(final Rack rack) {
        final var out = new StringJoiner(", ");
        for (final var slot : rack.getSlots()) {
          out.add(slot.getCode() + (slot.getRack() == rack ? " at rack" : slot.getRack() == null ? " at none" : " at another"));
        }
        return out.toString();
      }

      private static String refused(final RuntimeException refused) {
        return refused.getMessage();
      }

      public static String made() {
        try {
          return slots(NEW_RACK.map(new RackIn(List.of(new SlotIn("a"), new SlotIn("b")))));
        } catch (final RuntimeException refused) {
          return refused(refused);
        }
      }

      public static String tiedByTheSetter() {
        final var tied = NEW_TIED.map(new TiedIn(List.of(new PegIn("p"))));
        return tied.getPegs().get(0).getCode() + (tied.getPegs().get(0).getTied() == tied ? " at tied" : " at none");
      }

      private static Rack held() {
        final var rack = new Rack();
        final var slot = new Slot();
        slot.setId(1L);
        slot.setCode("a");
        slot.setRack(rack);
        rack.getSlots().add(slot);
        return rack;
      }

      public static String heldChanged() {
        final var rack = held();
        RACK.update(rack, new RackEdit(List.of(new SlotEdit(1L, "b"))));
        return slots(rack);
      }

      public static String madeByAnUpdate() {
        final var rack = held();
        try {
          RACK.update(rack, new RackEdit(List.of(new SlotEdit(1L, "a"), new SlotEdit(null, "c"))));
          return slots(rack);
        } catch (final RuntimeException refused) {
          return refused(refused);
        }
      }
    }
    """;

  private static ApplyColumns columns;

  private static String both(final String scenario) {
    if (columns == null) columns = new ApplyColumns(
      source("Rack", RACK),
      source("Slot", SLOT),
      source("Tied", TIED),
      source("Peg", PEG),
      source("SlotIn", "public record SlotIn(String code) {}\n"),
      source("RackIn", "public record RackIn(List<SlotIn> slots) {}\n"),
      source("PegIn", "public record PegIn(String code) {}\n"),
      source("TiedIn", "public record TiedIn(List<PegIn> pegs) {}\n"),
      source("SlotEdit", "public record SlotEdit(Long id, String code) {}\n"),
      source("RackEdit", "public record RackEdit(List<SlotEdit> slots) {}\n"),
      source("Model", MODEL)
    );
    final var runtime = ApplyColumns.run(columns.runtime, "unans.Model", scenario);
    assertEquals(
      runtime,
      ApplyColumns.run(columns.generated, "unans.Model", scenario),
      scenario + ": both paths agree"
    );
    return runtime;
  }

  /** The refusal of the slot at {@code place} that points at no rack. */
  private static String refusal(final String place) {
    return (
      "cannot fill Rack." +
      place +
      ": @OneToMany(mappedBy = \"rack\") says each Slot points back, and nothing here sets Slot.rack\n\n" +
      "  WRITE  io.github.eschizoid:telescope-jpa\n" +
      "         on the class path\n" +
      "  OR     addSlot(Slot) to Rack\n" +
      "         that sets Slot.rack"
    );
  }

  @Test
  @DisplayName("a mapper making elements that point at no owner is refused, naming the first one's place")
  void madeElementsPointingNowhereAreRefused() {
    assertEquals(JPA ? "a at rack, b at rack" : refusal("slots[0]"), both("made"));
  }

  /**
   * With telescope-jpa the owner fills the back-reference, so a conversion that fills it from what
   * was sent is refused when the mapper is built; without the module it is kept.
   */
  private static final String SENT = """
    public final class Sent {
      private Sent() {}

      static final Mapper<SentSlot, Slot> SENT_SLOT = map(SentSlot.class).to(Slot.class).set(Slot::getId).to(null);
      static final Mapper<SentRack, Rack> SENT_RACK = map(SentRack.class).to(Rack.class).each(Rack::getSlots, SENT_SLOT);

      public static String filled() {
        final var other = new Rack();
        final var rack = SENT_RACK.map(new SentRack(List.of(new SentSlot("a", other))));
        final var slot = rack.getSlots().get(0);
        return slot.getCode() + (slot.getRack() == other ? " at the sent rack" : " at another");
      }
    }
    """;

  /** An owner whose adder takes each element in and leaves its back-reference as it is. */
  private static final String FORGETFUL = """
    public class Bin {
      @OneToMany(mappedBy = "bin") private List<Item> items = new ArrayList<>();
      public List<Item> getItems() { return items; }
      public void setItems(List<Item> v) { items = v; }
      public void addItem(Item item) { items.add(item); }
    }
    """;

  private static final String ITEM = """
    public class Item {
      private String code;
      @ManyToOne private Bin bin;
      public String getCode() { return code; }
      public void setCode(String v) { code = v; }
      public Bin getBin() { return bin; }
      public void setBin(Bin v) { bin = v; }
    }
    """;

  private static final String FORGOT = """
    public final class Forgot {
      private Forgot() {}

      static final Mapper<ItemIn, Item> NEW_ITEM = map(ItemIn.class).to(Item.class).set(Item::getBin).to(null);
      static final Mapper<BinIn, Bin> NEW_BIN = map(BinIn.class).to(Bin.class).each(Bin::getItems, NEW_ITEM);

      public static String made() {
        try {
          final var bin = NEW_BIN.map(new BinIn(List.of(new ItemIn("i"))));
          return bin.getItems().get(0).getCode() + (bin.getItems().get(0).getBin() == bin ? " at bin" : " at none");
        } catch (final RuntimeException refused) {
          return refused.getMessage().lines().findFirst().orElse("");
        }
      }
    }
    """;

  @Test
  @DisplayName("without telescope-jpa, an owner whose adder leaves the back-reference unset is refused on both paths")
  void anAdderThatForgetsIsRefused() {
    assumeFalse(JPA, "with telescope-jpa the module answers the back-reference");
    final var forgot = new ApplyColumns(
      source("Bin", FORGETFUL),
      source("Item", ITEM),
      source("ItemIn", "public record ItemIn(String code) {}\n"),
      source("BinIn", "public record BinIn(List<ItemIn> items) {}\n"),
      source("Forgot", FORGOT)
    );
    final var refused =
      "cannot fill Bin.items[0]: @OneToMany(mappedBy = \"bin\") says each Item points back, and nothing here sets" +
      " Item.bin";
    assertEquals(refused, ApplyColumns.run(forgot.runtime, "unans.Forgot", "made"));
    assertEquals(refused, ApplyColumns.run(forgot.generated, "unans.Forgot", "made"));
  }

  @Test
  @DisplayName("without telescope-jpa, an element whose conversion fills the back-reference from what was sent is kept")
  void anElementFilledFromTheSentIsKept() {
    assumeFalse(JPA, "with telescope-jpa the owner fills the back-reference, and one sent is refused");
    final var sent = new ApplyColumns(
      source("Rack", RACK),
      source("Slot", SLOT),
      source("SentSlot", "public record SentSlot(String code, Rack rack) {}\n"),
      source("SentRack", "public record SentRack(List<SentSlot> slots) {}\n"),
      source("Sent", SENT)
    );
    assertEquals("a at the sent rack", ApplyColumns.run(sent.runtime, "unans.Sent", "filled"));
    assertEquals("a at the sent rack", ApplyColumns.run(sent.generated, "unans.Sent", "filled"));
  }

  @Test
  @DisplayName("an owner whose setter points each element at itself is not refused")
  void anOwnerTyingItsElementsIsKept() {
    assertEquals("p at tied", both("tiedByTheSetter"));
  }

  @Test
  @DisplayName("an update changing only held elements makes none, and is not refused")
  void anUpdateMakingNothingIsKept() {
    assertEquals("b at rack", both("heldChanged"));
  }

  @Test
  @DisplayName("an update making an element that points at no owner is refused, naming its place")
  void anUpdateMakingAnElementPointingNowhereIsRefused() {
    assertEquals(JPA ? "a at rack, c at rack" : refusal("slots[1]"), both("madeByAnUpdate"));
  }
}

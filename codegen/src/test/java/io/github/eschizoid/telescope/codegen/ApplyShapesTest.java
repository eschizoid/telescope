package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Objects whose shape a change has to handle with care, on both paths: a type that contains itself,
 * a getter that gives a copy or a view, properties named like the generated code's own names, a
 * primitive key, a key a word writes, and containers that refuse what was sent or cannot change.
 */
class ApplyShapesTest {

  private static final String HEAD = """
    package shapes;

    import static io.github.eschizoid.telescope.Telescope.apply;

    import io.github.eschizoid.telescope.conversion.Updater;
    import java.util.*;

    """;

  private static ApplyColumns columns;

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(
      source("Node", NODE),
      source("Lines", LINES),
      source("Named", NAMED),
      source("Keys", KEYS),
      source("Kinds", KINDS),
      source("Twins", TWINS),
      source("Pair", PAIR)
    );
  }

  /**
   * Class {@code name} of package {@code shapes}, whose mappers a top-level interface beside it
   * holds, naming its nested classes through an import of them.
   */
  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source(
      "shapes." + name,
      HEAD.replace("import java.util.*;", "import java.util.*;\nimport shapes." + name + ".*;") + text
    );
  }

  @Test
  @DisplayName("every updater here has generated code, so the generated column runs it")
  void generated() {
    for (final var name : List.of(
      "NodeMappers_NODE",
      "NodeMappers_LOOP",
      "LinesMappers_LINE",
      "LinesMappers_VIEWED",
      "LinesMappers_COPIED",
      "LinesMappers_STUCK",
      "NamedMappers_NAMED",
      "KeysMappers_LINE",
      "KeysMappers_ORDER",
      "KeysMappers_ROW",
      "KeysMappers_SHEET",
      "KindsMappers_LINE",
      "KindsMappers_ORDER",
      "TwinsMappers_ONE",
      "TwinsMappers_TWO"
    )) {
      assertTrue(
        columns.processed.generated().containsKey("shapes." + name),
        () -> name + " in " + columns.processed.generated().keySet()
      );
    }
  }

  /** What {@code scenario} of class {@code type} gives, the same on both paths. */
  private static String both(final String type, final String scenario) {
    final var runtime = ApplyColumns.run(columns.runtime, "shapes." + type, scenario);
    final var generated = ApplyColumns.run(columns.generated, "shapes." + type, scenario);
    assertEquals(runtime, generated, scenario + ": the runtime path and the generated code agree");
    return runtime;
  }

  private static final String NODE = """
    public class Node {
      private String name;
      private Node next;
      public Node() {}
      public Node(String name, Node next) { this.name = name; this.next = next; }
      public String getName() { return name; }
      public void setName(String v) { name = v; }
      public Node getNext() { return next; }
      public void setNext(Node v) { next = v; }
      public String toString() { return name + (next == null ? "" : ">" + next); }

      public record Sent(String name, Sent next) {}

      /** A sent class that can be made to contain itself. */
      public static class Loop {
        private String name;
        private Loop next;
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public Loop getNext() { return next; }
        public void setNext(Loop v) { next = v; }
      }

      public static String threeDeep() {
        final var held = new Node("a", new Node("b", new Node("c", null)));
        NodeMappers.NODE.update(held, new Sent(null, new Sent(null, new Sent("C2", null))));
        final var replaced = new Node("a", new Node("b", new Node("c", null)));
        NodeMappers.NODE.replace(replaced, new Sent("A", new Sent("B", null)));
        final var built = new Node("a", null);
        NodeMappers.NODE.update(built, new Sent("A", new Sent("B", new Sent("C", new Sent("D", null)))));
        return held + " " + replaced + " " + built;
      }

      public static String containsItself() {
        final var loop = new Loop();
        loop.setName("x");
        loop.setNext(loop);
        final var held = new Node("a", new Node("b", null));
        try {
          NodeMappers.LOOP.update(held, loop);
          return "written " + held;
        } catch (RuntimeException e) {
          return e.getClass().getSimpleName() + ": " + e.getMessage() + " | " + held;
        }
      }
    }

    interface NodeMappers {
      Updater<Sent, Node> NODE = apply(Sent.class).to(Node.class);
      Updater<Loop, Node> LOOP = apply(Loop.class).to(Node.class);
    }
    """;

  @Test
  @DisplayName("a type that contains itself is changed at every depth, and one sent containing itself is refused")
  void recursive() {
    assertEquals("a>b>C2 A>B A>B>C>D", both("Node", "threeDeep"));
    assertEquals(
      "RefusedValueException: NodeMappers.LOOP could not change the Node: next.next is not allowed to contain itself | a>b",
      both("Node", "containsItself")
    );
  }

  private static final String LINES = """
    public class Lines {
      public static class Line {
        private Long id;
        private int qty;
        public Line() {}
        public Line(Long id, int qty) { this.id = id; this.qty = qty; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public int getQty() { return qty; }
        public void setQty(int v) { qty = v; }
        public String toString() { return id + "x" + qty; }
      }
      public record LineEdit(Long id, Integer qty) {}

      /** A getter giving a view of the list it holds, a new one on each call. */
      public static class Viewed {
        private List<Line> lines = new ArrayList<>(List.of(new Line(1L, 1), new Line(2L, 2)));
        public List<Line> getLines() { return Collections.unmodifiableList(lines); }
        public void setLines(List<Line> v) { lines = new ArrayList<>(v); }
        public String toString() { return "" + lines; }
      }
      public record ViewedEdit(List<LineEdit> lines) {}

      /** Getters giving copies. */
      public static class Copied {
        private List<Line> lines = new ArrayList<>(List.of(new Line(1L, 1)));
        private List<String> tags = new ArrayList<>(List.of("a"));
        public List<Line> getLines() { return new ArrayList<>(lines); }
        public void setLines(List<Line> v) { lines = new ArrayList<>(v); }
        public List<String> getTags() { return new ArrayList<>(tags); }
        public void setTags(List<String> v) { tags = new ArrayList<>(v); }
        public String toString() { return lines + " " + tags; }
      }
      public record CopiedEdit(List<LineEdit> lines, List<String> tags) {}

      /** A getter giving a copy, and no setter. */
      public static class Stuck {
        private List<String> tags = new ArrayList<>(List.of("a"));
        public List<String> getTags() { return new ArrayList<>(tags); }
        public String toString() { return "" + tags; }
      }
      public record StuckEdit(List<String> tags) {}

      public static String viewed() {
        final var matched = new Viewed();
        LinesMappers.VIEWED.update(matched, new ViewedEdit(List.of(new LineEdit(1L, 9))));
        final var added = new Viewed();
        LinesMappers.VIEWED.update(added, new ViewedEdit(List.of(new LineEdit(null, 3))));
        final var replaced = new Viewed();
        LinesMappers.VIEWED.replace(replaced, new ViewedEdit(List.of(new LineEdit(2L, 5))));
        return matched + " " + added + " " + replaced;
      }

      public static String copied() {
        final var held = new Copied();
        LinesMappers.COPIED.update(held, new CopiedEdit(List.of(new LineEdit(null, 3)), List.of("x")));
        return held.toString();
      }

      public static String stuck() {
        final var held = new Stuck();
        try {
          LinesMappers.STUCK.update(held, new StuckEdit(List.of("x")));
          return "written " + held;
        } catch (IllegalStateException e) {
          return e.getMessage() + " | " + held;
        }
      }
    }

    interface LinesMappers {
      Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class).matching(Line::getId);
      Updater<ViewedEdit, Viewed> VIEWED = apply(ViewedEdit.class).to(Viewed.class).each(Viewed::getLines, LINE);
      Updater<CopiedEdit, Copied> COPIED = apply(CopiedEdit.class).to(Copied.class).each(Copied::getLines, LINE);
      Updater<StuckEdit, Stuck> STUCK = apply(StuckEdit.class).to(Stuck.class);
    }
    """;

  @Test
  @DisplayName("a getter giving a view or a copy is written through the setter, and refused by name without one")
  void gettersGivingCopies() {
    assertEquals("[1x9, 2x2] [1x1, 2x2, nullx3] [2x5]", both("Lines", "viewed"));
    assertEquals("[1x1, nullx3] [x]", both("Lines", "copied"));
    assertEquals(
      "LinesMappers.STUCK cannot write into Stuck.tags: it holds no collection; nothing was written\n" +
        "\n" +
        "  WRITE  public void setTags(… tags)\n" +
        "         a setter to give it one | [a]",
      both("Lines", "stuck")
    );
  }

  private static final String NAMED = """
    public class Named {
      public static class Catalog { public String mk(Sent s) { return "B"; } }
      public static class Held {
        private Long id = 1L;
        private String catalog = "c";
        private String key = "k";
        private String writes = "w";
        private String held = "h";
        private String sent = "s";
        private String made = "m";
        private String v1 = "1";
        private String name = "n";
        private String code = "o";
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public String getCatalog() { return catalog; }
        public void setCatalog(String v) { catalog = v; }
        public String getKey() { return key; }
        public void setKey(String v) { key = v; }
        public String getWrites() { return writes; }
        public void setWrites(String v) { writes = v; }
        public String getHeld() { return held; }
        public void setHeld(String v) { held = v; }
        public String getSent() { return sent; }
        public void setSent(String v) { sent = v; }
        public String getMade() { return made; }
        public void setMade(String v) { made = v; }
        public String getV1() { return v1; }
        public void setV1(String v) { v1 = v; }
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public String getCode() { return code; }
        public void setCode(String v) { code = v; }
        public String toString() { return catalog + key + writes + held + sent + made + v1 + name + code; }
      }
      public record Sent(Long id, String catalog, String key, String writes, String held, String sent, String made, String v1, String code) {}

      public static String named() {
        final var held = new Held();
        NamedMappers.NAMED.with(new Catalog()).replace(held, new Sent(1L, "C", "K", "W", "H", "S", "M", "2", "O"));
        return held.toString();
      }
    }

    interface NamedMappers {
      Updater<Sent, Held> NAMED = apply(Sent.class).to(Held.class)
        .matching(Held::getId)
        .set(Held::getName).fromService(Catalog::mk);
    }
    """;

  /** Two updaters of one pair in one package, which the processor refuses naming both. */
  private static final String TWINS = """
    public class Twins {
      public static class Box {
        private String a;
        public String getA() { return a; }
        public void setA(String v) { a = v; }
        public String toString() { return a; }
      }
      public static class One { public record Edit(String a) {} }
      public static class Two { public record Edit(String a) {} }

      public static String twins() {
        final var box = new Box();
        TwinsMappers.ONE.update(box, new One.Edit("1"));
        final var first = box.toString();
        TwinsMappers.TWO.update(box, new Two.Edit("2"));
        return first + box;
      }
    }

    interface TwinsMappers {
      Updater<One.Edit, Box> ONE = apply(One.Edit.class).to(Box.class);
      Updater<Two.Edit, Box> TWO = apply(Two.Edit.class).to(Box.class);
    }
    """;

  @Test
  @DisplayName("no property or class name a developer chooses clashes with a name of the generated code")
  void names() {
    assertEquals("CKWHSM2BO", both("Named", "named"));
    assertEquals("12", both("Twins", "twins"));
  }

  @Test
  @DisplayName(
    "two updaters of one pair work side by side, in one class and in two, each in code named after its field"
  )
  void twoUpdatersOfOnePair() {
    assertEquals("Z9 Z8 Z7", both("Pair", "pair"));
    for (final var name : List.of("PairMappers_USER", "PairMappers_ADMIN", "PairAdminMappers_OWNER")) {
      assertTrue(columns.processed.generated().containsKey("shapes." + name), name);
    }
  }

  private static final String PAIR = """
    public class Pair {
      public static class Line {
        private String sku = "A";
        private Integer qty = 1;
        public String getSku() { return sku; }
        public void setSku(String v) { sku = v; }
        public Integer getQty() { return qty; }
        public void setQty(Integer v) { qty = v; }
        public String toString() { return sku + qty; }
      }
      public record Edit(String sku, Integer qty) {}

      public static String pair() {
        final var user = new Line();
        PairMappers.USER.update(user, new Edit("Z", 9));
        final var admin = new Line();
        PairMappers.ADMIN.update(admin, new Edit("Z", 8));
        final var owner = new Line();
        PairAdminMappers.OWNER.update(owner, new Edit("Z", 7));
        return user + " " + admin + " " + owner;
      }
    }

    interface PairMappers {
      Updater<Edit, Line> USER = apply(Edit.class).to(Line.class);
      Updater<Edit, Line> ADMIN = apply(Edit.class).to(Line.class).set(Line::getQty).from(Edit::qty);
    }

    interface PairAdminMappers {
      Updater<Edit, Line> OWNER = apply(Edit.class).to(Line.class).set(Line::getSku).from(Edit::sku);
    }
    """;

  private static final String KEYS = """
    public class Keys {
      public static class Ids { int next = 100; public Long next() { return (long) next++; } }
      public static class Line {
        private Long id;
        private String sku;
        public Line() {}
        public Line(Long id, String sku) { this.id = id; this.sku = sku; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public String getSku() { return sku; }
        public void setSku(String v) { sku = v; }
        public String toString() { return id + ":" + sku; }
      }
      public record LineEdit(Long id, String sku) {}
      public static class Order {
        private List<Line> lines = new ArrayList<>(List.of(new Line(1L, "a"), new Line(2L, "b")));
        public List<Line> getLines() { return lines; }
        public void setLines(List<Line> v) { lines = v; }
        public String toString() { return "" + lines; }
      }
      public record OrderEdit(List<LineEdit> lines) {}

      /** A key held primitive, which is 0 on a line not yet saved. */
      public static class Row {
        private long id;
        private Integer qty;
        public Row() {}
        public Row(long id, Integer qty) { this.id = id; this.qty = qty; }
        public long getId() { return id; }
        public void setId(long v) { id = v; }
        public Integer getQty() { return qty; }
        public void setQty(Integer v) { qty = v; }
        public String toString() { return id + "x" + qty; }
      }
      public record RowEdit(Long id, Integer qty) {}
      public static class Sheet {
        private List<Row> rows = new ArrayList<>(List.of(new Row(1, 1)));
        public List<Row> getRows() { return rows; }
        public void setRows(List<Row> v) { rows = v; }
        public String toString() { return "" + rows; }
      }
      public record SheetEdit(List<RowEdit> rows) {}

      public static String keyWritten() {
        final var orders = KeysMappers.ORDER.with(new Ids());
        final var updated = new Order();
        orders.update(updated, new OrderEdit(List.of(new LineEdit(1L, "x"), new LineEdit(null, "n"))));
        final var replaced = new Order();
        orders.replace(replaced, new OrderEdit(List.of(new LineEdit(1L, "x"), new LineEdit(null, "n"))));
        return updated + " " + replaced;
      }

      public static String primitiveKey() {
        final var sheet = new Sheet();
        KeysMappers.SHEET.update(sheet, new SheetEdit(List.of(new RowEdit(1L, 9), new RowEdit(null, 2))));
        KeysMappers.SHEET.update(sheet, new SheetEdit(List.of(new RowEdit(null, 3), new RowEdit(0L, 4))));
        KeysMappers.SHEET.update(sheet, new SheetEdit(List.of(new RowEdit(1L, 5))));
        return sheet.toString();
      }
    }

    interface KeysMappers {
      Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class)
        .matching(Line::getId)
        .set(Line::getId).fromService(Ids::next);
      Updater<OrderEdit, Order> ORDER = apply(OrderEdit.class).to(Order.class).each(Order::getLines, LINE);
      Updater<RowEdit, Row> ROW = apply(RowEdit.class).to(Row.class).matching(Row::getId);
      Updater<SheetEdit, Sheet> SHEET = apply(SheetEdit.class).to(Sheet.class).each(Sheet::getRows, ROW);
    }
    """;

  @Test
  @DisplayName("a word writing the key a matching names writes new lines alone, and a primitive key of 0 names no line")
  void keys() {
    assertEquals("[1:x, 2:b, 100:n] [1:x, 101:n]", both("Keys", "keyWritten"));
    assertEquals("[1x5, 0x2, 0x3, 0x4]", both("Keys", "primitiveKey"));
  }

  private static final String KINDS = """
    public class Kinds {
      public static class Line {
        private Long id;
        public Line() {}
        public Line(Long id) { this.id = id; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public String toString() { return "L" + id; }
      }
      public record LineEdit(Long id) {}
      public static class Order {
        private Set<Line> lines;
        private SortedSet<String> tags;
        private Map<String, String> attrs;
        private List<String> notes;
        public Set<Line> getLines() { return lines; }
        public void setLines(Set<Line> v) { lines = v; }
        public SortedSet<String> getTags() { return tags; }
        public void setTags(SortedSet<String> v) { tags = v; }
        public Map<String, String> getAttrs() { return attrs; }
        public void setAttrs(Map<String, String> v) { attrs = v; }
        public List<String> getNotes() { return notes; }
        public void setNotes(List<String> v) { notes = v; }
        public String toString() {
          return kind(lines) + " " + kind(tags) + " " + kind(attrs) + " " + kind(notes);
        }
        static String kind(Object value) {
          return value == null ? "null" : value.getClass().getSimpleName() + value;
        }
      }
      public record OrderEdit(List<LineEdit> lines, SortedSet<String> tags, Map<String, String> attrs, List<String> notes) {}


      static String run(Order held, OrderEdit sent) {
        try {
          KindsMappers.ORDER.update(held, sent);
          return held.toString();
        } catch (RuntimeException e) {
          return e.getClass().getSimpleName() + ": " + e.getMessage() + " | " + held;
        }
      }

      public static String noneHeld() {
        return run(new Order(), new OrderEdit(List.of(new LineEdit(null)), new TreeSet<>(List.of("b", "a")), Map.of("k", "v"), List.of("n")));
      }

      public static String fixedHeld() {
        final var held = new Order();
        held.setLines(Set.of(new Line(1L)));
        held.setTags(Collections.unmodifiableSortedSet(new TreeSet<>(Comparator.<String>reverseOrder())));
        held.setAttrs(Map.of("k", "v"));
        held.setNotes(Arrays.asList("a", "b"));
        return run(held, new OrderEdit(List.of(new LineEdit(null)), new TreeSet<>(List.of("b", "a")), Map.of("k", "w"), List.of("n")));
      }

      public static String refusing() {
        final var held = new Order();
        held.setTags(new TreeSet<>(List.of("a")));
        final var attrs = new java.util.concurrent.ConcurrentHashMap<String, String>(Map.of("k", "v"));
        held.setAttrs(attrs);
        final var sentAttrs = new HashMap<String, String>();
        sentAttrs.put("k", null);
        // An update sending null under a key changes nothing; a replace writes the null.
        final var updated = run(held, new OrderEdit(null, null, sentAttrs, null));
        try {
          KindsMappers.ORDER.replace(held, new OrderEdit(null, null, sentAttrs, null));
          return updated + " / " + held;
        } catch (RuntimeException e) {
          return updated + " / " + e.getClass().getSimpleName() + ": " + e.getMessage() + " | " + held;
        }
      }
    }

    interface KindsMappers {
      Updater<LineEdit, Line> LINE = apply(LineEdit.class).to(Line.class).matching(Line::getId);
      Updater<OrderEdit, Order> ORDER = apply(OrderEdit.class).to(Order.class).each(Order::getLines, LINE);
    }
    """;

  @Test
  @DisplayName(
    "a new container is of the property's declared kind and keeps the comparator of the one held, and what a kind refuses is refused before anything is written"
  )
  void kinds() {
    // A line edit sends only its key, so an update sending one with none sends nothing and adds
    // none.
    assertEquals("null TreeSet[a, b] LinkedHashMap{k=v} ArrayList[n]", both("Kinds", "noneHeld"));
    assertEquals("Set12[L1] TreeSet[b, a] LinkedHashMap{k=w} ArrayList[n]", both("Kinds", "fixedHeld"));
    assertEquals(
      "null TreeSet[a] ConcurrentHashMap{k=v} null / RefusedValueException: KindsMappers.ORDER could not change the" +
        " Order: attrs is not what attrs can hold | null TreeSet[a] ConcurrentHashMap{k=v} null",
      both("Kinds", "refusing")
    );
  }
}

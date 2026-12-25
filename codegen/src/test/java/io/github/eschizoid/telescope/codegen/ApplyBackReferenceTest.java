package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The back-reference {@code @OneToMany(mappedBy)} names, on both paths: written through the
 * element's setter where it has one, else left to the owner's adder and remover, which set and
 * clear it themselves, and refused by name where nothing can. Without telescope-jpa no declaration
 * names a back-reference, so the adder and remover alone tie an element to its owner and nothing is
 * refused; the build runs these tests both ways.
 */
class ApplyBackReferenceTest {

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

  private static JavaFileObject source(final String name, final String text) {
    return ProcessorHarness.source("bref." + name, HEAD + text);
  }

  private static final String HEAD = """
    package bref;

    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.Updater;
    import jakarta.persistence.*;
    import java.util.*;

    """;

  /** An owner whose adder and remover tie a part with no setter for its owner. */
  private static final String BOX = """
    @Entity
    public class Box {
      @Id @GeneratedValue private Long id;
      @OneToMany(mappedBy = "box") private List<Part> parts = new ArrayList<>();
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public List<Part> getParts() { return parts; }
      public void addPart(Part part) { parts.add(part); part.box = this; }
      public void removePart(Part part) { parts.remove(part); part.box = null; }
    }
    """;

  private static final String PART = """
    @Entity
    public class Part {
      @Id @GeneratedValue private Long id;
      private String name;
      @ManyToOne Box box;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public String getName() { return name; }
      public void setName(String v) { name = v; }
      public Box getBox() { return box; }
    }
    """;

  /** A set of items equal by their code, which a change may rename, tied by adder and remover. */
  private static final String CRATE = """
    @Entity
    public class Crate {
      @Id @GeneratedValue private Long id;
      @OneToMany(mappedBy = "crate") private Set<Item> items = new HashSet<>();
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public Set<Item> getItems() { return items; }
      public void addItem(Item item) { items.add(item); item.crate = this; }
      public void removeItem(Item item) { items.remove(item); item.crate = null; }
    }
    """;

  private static final String ITEM = """
    @Entity
    public class Item {
      @Id @GeneratedValue private Long id;
      private String code;
      @ManyToOne Crate crate;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public String getCode() { return code; }
      public void setCode(String v) { code = v; }
      public Crate getCrate() { return crate; }
      @Override public boolean equals(Object o) { return o instanceof Item i && Objects.equals(code, i.code); }
      @Override public int hashCode() { return Objects.hashCode(code); }
    }
    """;

  /** A part whose owner has no adder, and whose own setter for it has no getter beside it. */
  private static final String SHELF = """
    @Entity
    public class Shelf {
      @Id @GeneratedValue private Long id;
      @OneToMany(mappedBy = "shelf") private List<Book> books = new ArrayList<>();
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public List<Book> getBooks() { return books; }
      public void setBooks(List<Book> v) { books = v; }
    }
    """;

  private static final String BOOK = """
    @Entity
    public class Book {
      @Id @GeneratedValue private Long id;
      private String title;
      @ManyToOne private Shelf shelf;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public String getTitle() { return title; }
      public void setTitle(String v) { title = v; }
      public void setShelf(Shelf v) { shelf = v; }
      public Shelf owner() { return shelf; }
    }
    """;

  private static final String MODEL = """
    public final class Model {
      private Model() {}

      public record PartEdit(Long id, String name) {}
      public record BoxEdit(List<PartEdit> parts) {}
      public record PartIn(String name) {}
      public record BoxIn(List<PartIn> parts) {}
      public record ItemEdit(Long id, String code) {}
      public record CrateEdit(Set<ItemEdit> items) {}
      public record BookIn(String title) {}
      public record ShelfIn(List<BookIn> books) {}

      static final Updater<PartEdit, Part> PART = apply(PartEdit.class).to(Part.class).matching(Part::getId);
      static final Updater<BoxEdit, Box> BOX = apply(BoxEdit.class).to(Box.class).each(Box::getParts, PART);
      static final Mapper<PartIn, Part> NEW_PART = map(PartIn.class).to(Part.class);
      static final Mapper<BoxIn, Box> NEW_BOX = map(BoxIn.class).to(Box.class).each(Box::getParts, NEW_PART);
      static final Updater<ItemEdit, Item> ITEM = apply(ItemEdit.class).to(Item.class).matching(Item::getId);
      static final Updater<CrateEdit, Crate> CRATE = apply(CrateEdit.class).to(Crate.class).each(Crate::getItems, ITEM);
      static final Mapper<BookIn, Book> NEW_BOOK = map(BookIn.class).to(Book.class);
      static final Mapper<ShelfIn, Shelf> NEW_SHELF = map(ShelfIn.class).to(Shelf.class).each(Shelf::getBooks, NEW_BOOK);

      private static String shown(final Box box) {
        final var out = new StringBuilder();
        for (final var part : box.getParts()) out.append(part.getName()).append(part.getBox() == box ? " at box " : " lost ");
        return out.toString().trim();
      }

      public static String adder() {
        final var box = new Box();
        final var lid = new Part();
        lid.setId(1L);
        lid.setName("lid");
        box.addPart(lid);
        BOX.update(box, new BoxEdit(List.of(new PartEdit(1L, "top"), new PartEdit(null, "side"))));
        final var side = box.getParts().get(1);
        final var updated = shown(box);
        BOX.replace(box, new BoxEdit(List.of(new PartEdit(1L, "top"))));
        final var built = NEW_BOX.map(new BoxIn(List.of(new PartIn("base"))));
        return updated + " | " + shown(box) + ", side " + (side.getBox() == null ? "untied" : "tied") + " | " + shown(built);
      }

      public static String renamed() {
        final var crate = new Crate();
        final var held = new Item();
        held.setId(1L);
        held.setCode("a");
        crate.addItem(held);
        final var other = new Item();
        other.setId(2L);
        other.setCode("x");
        crate.addItem(other);
        CRATE.update(crate, new CrateEdit(Set.of(new ItemEdit(1L, "b"), new ItemEdit(null, "c"))));
        final var added = crate.getItems().stream().filter(i -> "c".equals(i.getCode())).findFirst().orElseThrow();
        final var updated = codes(crate) + ", c " + (added.getCrate() == crate ? "at crate" : "lost");
        CRATE.replace(crate, new CrateEdit(Set.of(new ItemEdit(1L, "d"))));
        return updated + " | " + codes(crate) + ", c " + (added.getCrate() == null ? "untied" : "tied") + ", x " +
          (other.getCrate() == null ? "untied" : "tied");
      }

      private static String codes(final Crate crate) {
        return crate.getItems().stream().map(i -> i.getCode() + (i.getCrate() == crate ? "" : "!")).sorted().toList().toString();
      }

      public static String setterAlone() {
        final var shelf = NEW_SHELF.map(new ShelfIn(List.of(new BookIn("odyssey"))));
        return shelf.getBooks().get(0).getTitle() + (shelf.getBooks().get(0).owner() == shelf ? " on shelf" : " on none");
      }
    }
    """;

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      source("Box", BOX),
      source("Part", PART),
      source("Crate", CRATE),
      source("Item", ITEM),
      source("Shelf", SHELF),
      source("Book", BOOK),
      source("Model", MODEL),
    };
  }

  private static ApplyColumns columns;

  private static String both(final String scenario) {
    if (columns == null) columns = new ApplyColumns(model());
    final var runtime = ApplyColumns.run(columns.runtime, "bref.Model", scenario);
    assertEquals(runtime, ApplyColumns.run(columns.generated, "bref.Model", scenario), scenario + ": both paths agree");
    return runtime;
  }

  @Test
  @DisplayName(
    "a back-reference with no setter is set and cleared by the owner's adder and remover, by update, replace and map"
  )
  void setByTheAdder() {
    assertEquals("top at box side at box | top at box, side untied | base at box", both("adder"));
  }

  @Test
  @DisplayName(
    "in a set whose elements a change renames, a new element goes in through the adder and a leaving one out through" +
      " the remover"
  )
  void renamedSet() {
    assertEquals("[b, c, x], c at crate | [d], c untied, x untied", both("renamed"));
  }

  @Test
  @DisplayName("a mapper writes a back-reference through its setter, with no getter beside it")
  void setterAlone() {
    assertEquals(JPA ? "odyssey on shelf" : "odyssey on none", both("setterAlone"));
  }

  @Test
  @DisplayName("an updater whose back-reference nothing can set is refused by name, on both paths")
  void updaterRefused() {
    assertEquals(
      JPA
        ? """
          Mappers.M: Part.box, the back-reference Box.parts names, has no setter, and nothing else can point an \
          element at its owner or untie one taken out
            Add setBox(Box) to Part, or addPart(Part) and removePart(Part) to Box"""
        : "[]",
      ApplyGuaranteesTest.refused(
        "Updater<PartEdit, Part> PART = apply(PartEdit.class).to(Part.class).matching(Part::getId);\n" +
          "  Updater<BoxEdit, Box> M = apply(BoxEdit.class).to(Box.class).each(Box::getParts, PART);",
        "import jakarta.persistence.*;\n\n" +
          BOX.replace(
            "      public void addPart(Part part) { parts.add(part); part.box = this; }\n" +
              "      public void removePart(Part part) { parts.remove(part); part.box = null; }\n",
            "      public void setParts(List<Part> v) { parts = v; }\n"
          ),
        "import jakarta.persistence.*;\n\n" + PART,
        "public record PartEdit(Long id, String name) {}",
        "public record BoxEdit(List<PartEdit> parts) {}"
      )
    );
  }

  @Test
  @DisplayName("a mapper whose back-reference nothing can set is refused by name, on both paths")
  void mapperRefused() {
    final var sources = new JavaFileObject[] {
      source("Shelf", SHELF),
      source("Book", BOOK.replace("      public void setShelf(Shelf v) { shelf = v; }\n", "")),
      source("BookIn", "public record BookIn(String title) {}\n"),
      source("ShelfIn", "public record ShelfIn(List<BookIn> books) {}\n"),
      source(
        "ShelfMappers",
        """
        public final class ShelfMappers {
          private ShelfMappers() {}

          static final Mapper<BookIn, Book> NEW_BOOK = map(BookIn.class).to(Book.class);
          static final Mapper<ShelfIn, Shelf> NEW_SHELF = map(ShelfIn.class).to(Shelf.class).each(Shelf::getBooks, NEW_BOOK);
        }
        """
      ),
      source(
        "Use",
        """
        public final class Use {
          private Use() {}

          public static String run() {
            try {
              final var shelf = ShelfMappers.NEW_SHELF.map(new ShelfIn(List.of(new BookIn("odyssey"))));
              return shelf.getBooks().get(0).owner() == shelf ? "on shelf" : "on none";
            } catch (final ExceptionInInitializerError failed) {
              return failed.getCause().getMessage();
            } catch (final RuntimeException refused) {
              return refused.getMessage();
            }
          }
        }
        """
      ),
    };
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), sources);
    final var atRuntime = ApplyColumns.run(ApplyColumns.loader(plain), "bref.Use", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), sources);
    final var errors = new ArrayList<String>();
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    final var refusal = """
      Shelf.books: Book.shelf, the back-reference Shelf.books names, has no setter, and Shelf has no adder to point \
      an element at its owner
        Add setShelf(Shelf) to Book, or addBook(Book) to Shelf""";
    assertEquals(JPA ? refusal : "on none", atRuntime, "the runtime path");
    assertEquals(JPA ? List.of(refusal) : List.of(), errors, "the processor refuses in the runtime path's words");
  }
}

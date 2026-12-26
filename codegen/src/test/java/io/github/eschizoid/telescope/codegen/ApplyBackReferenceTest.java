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
 * names a back-reference, so the adder and remover alone tie an element to its owner, and an owner
 * with no adder is refused, naming the module; the build runs these tests both ways.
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
    public class Box {
      @OneToMany(mappedBy = "box") private List<Part> parts = new ArrayList<>();
      public List<Part> getParts() { return parts; }
      public void addPart(Part part) { parts.add(part); part.box = this; }
      public void removePart(Part part) { parts.remove(part); part.box = null; }
    }
    """;

  private static final String PART = """
    public class Part {
      private Long id;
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
    public class Crate {
      @OneToMany(mappedBy = "crate") private Set<Item> items = new HashSet<>();
      public Set<Item> getItems() { return items; }
      public void addItem(Item item) { items.add(item); item.crate = this; }
      public void removeItem(Item item) { items.remove(item); item.crate = null; }
    }
    """;

  private static final String ITEM = """
    public class Item {
      private Long id;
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
    public class Shelf {
      @OneToMany(mappedBy = "shelf") private List<Book> books = new ArrayList<>();
      public List<Book> getBooks() { return books; }
      public void setBooks(List<Book> v) { books = v; }
    }
    """;

  private static final String BOOK = """
    public class Book {
      private String title;
      @ManyToOne private Shelf shelf;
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
      public record PartIn(Long id, String name) {}
      public record BoxIn(List<PartIn> parts) {}
      public record ItemEdit(Long id, String code) {}
      public record CrateEdit(Set<ItemEdit> items) {}

      static final Updater<PartEdit, Part> PART = apply(PartEdit.class).to(Part.class).matching(Part::getId);
      static final Updater<BoxEdit, Box> BOX = apply(BoxEdit.class).to(Box.class).each(Box::getParts, PART);
      static final Mapper<PartIn, Part> NEW_PART = map(PartIn.class).to(Part.class);
      static final Mapper<BoxIn, Box> NEW_BOX = map(BoxIn.class).to(Box.class).each(Box::getParts, NEW_PART);
      static final Updater<ItemEdit, Item> ITEM = apply(ItemEdit.class).to(Item.class).matching(Item::getId);
      static final Updater<CrateEdit, Crate> CRATE = apply(CrateEdit.class).to(Crate.class).each(Crate::getItems, ITEM);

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
        final var built = NEW_BOX.map(new BoxIn(List.of(new PartIn(null, "base"))));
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
    }
    """;

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      source("Box", BOX),
      source("Part", PART),
      source("Crate", CRATE),
      source("Item", ITEM),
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

  /**
   * What a shelf mapped from one book makes of the book's owner, or the refusal, on the runtime
   * path and in the processor's errors, the book declared as {@code book}.
   */
  private static List<Object> shelf(final String book) {
    final var sources = new JavaFileObject[] {
      source("Shelf", SHELF),
      source("Book", book),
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
    final var generated = processed.success()
      ? ApplyColumns.run(ApplyColumns.loader(processed), "bref.Use", "run")
      : null;
    return List.of(atRuntime, errors, String.valueOf(generated));
  }

  /** The refusal of a shelf whose books point back at it where telescope-jpa is absent. */
  private static final String UNANSWERED = """
    ShelfMappers.NEW_SHELF cannot fill Shelf.books: @OneToMany(mappedBy = "shelf") says each Book points back, and \
    nothing here sets Book.shelf

        Write  io.github.eschizoid:telescope-jpa  on the class path
        or     addBook(Book) to Shelf             that sets Book.shelf""";

  @Test
  @DisplayName(
    "a mapper writes a back-reference through its setter, with no getter beside it, and is refused without telescope-jpa"
  )
  void setterAlone() {
    assertEquals(
      JPA ? List.of("on shelf", List.of(), "on shelf") : List.of(UNANSWERED, List.of(UNANSWERED), "null"),
      shelf(BOOK)
    );
  }

  @Test
  @DisplayName("an updater whose back-reference nothing can set is refused by name, on both paths")
  void updaterRefused() {
    assertEquals(
      JPA
        ? """
          Mappers.M cannot point an element at its owner: Part.box, which Box.parts names, has no setter

              Write  setBox(Box) to Part
              or     addPart(Part) and removePart(Part) to Box"""
        : """
          Mappers.M cannot fill Box.parts: @OneToMany(mappedBy = "box") says each Part points back, and nothing here \
          sets Part.box

              Write  io.github.eschizoid:telescope-jpa  on the class path
              or     addPart(Part) to Box               that sets Part.box""",
      ApplyGuaranteesTest.refused(
        "Updater<PartEdit, Part> PART = apply(PartEdit.class).to(Part.class).matching(Part::getId);\n" +
          "  Updater<BoxEdit, Box> M = apply(BoxEdit.class).to(Box.class).each(Box::getParts, PART);",
        "import jakarta.persistence.*;\n\n" +
          BOX.replace(
            "  public void addPart(Part part) { parts.add(part); part.box = this; }\n" +
              "  public void removePart(Part part) { parts.remove(part); part.box = null; }\n",
            "  public void setParts(List<Part> v) { parts = v; }\n"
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
    final var refusal = """
      Shelf.books: Book.shelf, the back-reference Shelf.books names, has no setter, and Shelf has no adder to point \
      an element at its owner
        Add setShelf(Shelf) to Book, or addBook(Book) to Shelf""";
    assertEquals(
      JPA ? List.of(refusal, List.of(refusal), "null") : List.of(UNANSWERED, List.of(UNANSWERED), "null"),
      shelf(BOOK.replace("  public void setShelf(Shelf v) { shelf = v; }\n", ""))
    );
  }
}

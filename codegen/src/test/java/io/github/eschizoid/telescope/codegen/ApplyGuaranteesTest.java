package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a mapper of {@code apply(...).to(...)} guarantees about the object it is handed and the
 * mapper itself, on both paths: a held subclass is written through its own setters, a removed
 * element keeps a pointer nothing declares a back-reference, a refusal names where its value was
 * sent, {@code with} refuses by name, {@code explain()} says what the updater runs and calls, and
 * an {@code each} naming an updater not set yet, a sealed held class and a word writing a version
 * are refused alike.
 */
class ApplyGuaranteesTest {

  private static final String HEAD = """
    package g;

    import static io.github.eschizoid.telescope.Telescope.apply;
    import static io.github.eschizoid.telescope.Telescope.map;

    import io.github.eschizoid.telescope.conversion.Mapper;
    import io.github.eschizoid.telescope.conversion.RefusedValueException;
    import io.github.eschizoid.telescope.conversion.Updater;
    import java.util.*;
    import g.Model.*;

    """;

  private static final String MODEL = """
    public final class Model {
      private Model() {}

      public static class Held {
        private String name;
        private List<Line> lines = new ArrayList<>();
        private Set<Line> tags = new LinkedHashSet<>();
        private Map<String, Line> byKey = new HashMap<>();
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public List<Line> getLines() { return lines; }
        public void setLines(List<Line> v) { lines = v; }
        public Set<Line> getTags() { return tags; }
        public void setTags(Set<Line> v) { tags = v; }
        public Map<String, Line> getByKey() { return byKey; }
        public void setByKey(Map<String, Line> v) { byKey = v; }
      }

      /** A held class whose setter does more than its superclass's. */
      public static class Special extends Held {
        @Override public void setName(String v) { super.setName(v + "!"); }
      }

      public static class Line {
        private Long id;
        private int quantity;
        private String price;
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public int getQuantity() { return quantity; }
        public void setQuantity(int v) { quantity = v; }
        public String getPrice() { return price; }
        public void setPrice(String v) { price = v; }
      }

      public record LineSent(Long id, Integer quantity) {}
      public record NameSent(String name) {}
      public record Sent(String name, List<LineSent> lines, Set<LineSent> tags, Map<String, LineSent> byKey) {}

      /** A bean refusing a quantity of 13. */
      public static class Catalog {
        public String price(LineSent line) {
          if (Integer.valueOf(13).equals(line.quantity())) throw new RefusedValueException("quantity", "unlucky");
          return "p" + line.quantity();
        }
      }

      public static class Clock {
        public String now(Sent sent) { return "t"; }
      }

      /** An owner of kids that point at it, with no back-reference declared. */
      public static class Owner {
        private List<Kid> kids = new ArrayList<>();
        public List<Kid> getKids() { return kids; }
        public void setKids(List<Kid> v) { kids = v; }
      }

      public static class Kid {
        private Long id;
        private String name;
        private Owner owner;
        public Kid() {}
        public Kid(Long id, String name, Owner owner) { this.id = id; this.name = name; this.owner = owner; }
        public Long getId() { return id; }
        public void setId(Long v) { id = v; }
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public Owner getOwner() { return owner; }
        public void setOwner(Owner v) { owner = v; }
      }

      public record KidSent(Long id, String name) {}

      /** An abstract held class, whose objects are of the classes that extend it. */
      public abstract static class Part {
        private String name;
        public String getName() { return name; }
        public void setName(String v) { name = v; }
      }

      public static class Bolt extends Part {}

      /** A sealed class with instances of its own. */
      public static sealed class Bin permits Tray {
        private String name;
        public String getName() { return name; }
        public void setName(String v) { name = v; }
      }

      public static final class Tray extends Bin {}

      public enum Co { A, B }

      /** A held object of a property each converted from the sent one by a step. */
      public static class Typed {
        private Co co;
        private Integer count;
        private String label;
        public Co getCo() { return co; }
        public void setCo(Co v) { co = v; }
        public Integer getCount() { return count; }
        public void setCount(Integer v) { count = v; }
        public String getLabel() { return label; }
        public void setLabel(String v) { label = v; }
      }

      public record TypedSent(String co, String count, Integer label) {}

      public static String converted() {
        final var typed = new Typed();
        Mappers.TYPED.update(typed, new TypedSent("B", "7", 3));
        return typed.getCo() + " " + typed.getCount() + " " + typed.getLabel();
      }

      /** A spot of a bay, keyed by a code the application assigns. */
      public static class Spot {
        private String code;
        private Integer quantity;
        public String getCode() { return code; }
        public void setCode(String v) { code = v; }
        public Integer getQuantity() { return quantity; }
        public void setQuantity(Integer v) { quantity = v; }
      }

      public static class Bay {
        private List<Spot> spots = new ArrayList<>();
        public List<Spot> getSpots() { return spots; }
        public void setSpots(List<Spot> v) { spots = v; }
      }

      public record SpotChange(String code, String newCode, Integer quantity) {}

      public record BayChange(List<SpotChange> spots) {}

      public static String assignedKeys() {
        final var bay = new Bay();
        final var held = new Spot();
        held.setCode("a");
        held.setQuantity(1);
        bay.getSpots().add(held);
        Mappers.BAY.update(bay, new BayChange(List.of(new SpotChange("a", null, 5), new SpotChange(null, "b", 2))));
        final var out = new StringBuilder();
        for (final var spot : bay.getSpots()) out.append(spot.getCode()).append(':').append(spot.getQuantity()).append(' ');
        return out + run(() -> Mappers.BAY.update(bay, new BayChange(List.of(new SpotChange("c", null, 1)))));
      }

      public static String concreteSealed() {
        final var bin = new Bin();
        final var tray = new Tray();
        Mappers.BIN.update(bin, new PartSent("b"));
        Mappers.BIN.replace(tray, new PartSent("t"));
        return bin.getName() + " " + tray.getName();
      }

      public record PartSent(String name) {}

      public static String abstractHeld() {
        final var bolt = new Bolt();
        Mappers.PART.update(bolt, new PartSent("m8"));
        Mappers.PART.replace(bolt, new PartSent(bolt.getName() + "x"));
        return bolt.getClass().getSimpleName() + " " + bolt.getName();
      }
      public record OwnerSent(List<KidSent> kids) {}

      static String run(final Runnable work) {
        try {
          work.run();
          return "ok";
        } catch (final RuntimeException e) {
          return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
      }

      public static String subclass() {
        final var held = new Special();
        Mappers.PLAIN.update(held, new NameSent("ada"));
        return held.getName();
      }

      public static String unpointed() {
        final var owner = new Owner();
        final var kept = new Kid(1L, "a", owner);
        final var removed = new Kid(2L, "b", owner);
        owner.getKids().addAll(List.of(kept, removed));
        Mappers.OWNER.replace(owner, new OwnerSent(List.of(new KidSent(1L, "a2"), new KidSent(null, "c"))));
        final var out = new StringBuilder();
        for (final var kid : owner.getKids()) out.append(kid.getName()).append(kid.getOwner() == owner ? "->owner " : "->none ");
        return out + "removed " + removed.getName() + (removed.getOwner() == owner ? "->owner" : "->none");
      }

      public static String withRefusals() {
        return String.join(
          "\\n",
          run(() -> Mappers.PRICED.with((Object) null)),
          run(() -> Mappers.PRICED.with(new Catalog(), "x")),
          run(() -> Mappers.PRICED.with(new Catalog(), new Catalog(), new Clock())),
          run(() -> Mappers.PRICED.with()),
          run(() -> Mappers.PRICED.with(new Catalog())),
          run(() -> Mappers.PRICED.update(new Held(), new Sent(null, List.of(new LineSent(null, 1)), null, null))),
          Mappers.PRICED.services().toString()
        );
      }

      public static String positions() {
        final var bound = Mappers.PRICED.with(new Catalog(), new Clock());
        final var mapped = new Held();
        mapped.getByKey().put("k", new Line());
        final var sentMap = new HashMap<String, LineSent>();
        sentMap.put("k", new LineSent(null, null));
        return String.join(
          "\\n",
          run(() -> bound.update(new Held(), new Sent(null, List.of(new LineSent(null, 1), new LineSent(null, 13)), null, null))),
          run(() -> bound.update(new Held(), new Sent(null, List.of(new LineSent(null, null), new LineSent(null, 13)), null, null))),
          run(() -> bound.update(new Held(), new Sent(null, null, new LinkedHashSet<>(List.of(new LineSent(null, 1), new LineSent(null, 13))), null))),
          run(() -> bound.replace(mapped, new Sent("n", List.of(), Set.of(), sentMap)))
        );
      }

      public static String explained() {
        return Mappers.PRICED.explain() + "\\n--\\n" + Mappers.PRICED.with(new Catalog(), new Clock()).explain();
      }
    }

    interface Mappers {
      Updater<NameSent, Held> PLAIN = apply(NameSent.class).to(Held.class);

      Updater<PartSent, Part> PART = apply(PartSent.class).to(Part.class);

      Updater<PartSent, Bin> BIN = apply(PartSent.class).to(Bin.class);

      Updater<TypedSent, Typed> TYPED = apply(TypedSent.class)
        .to(Typed.class)
        .set(Typed::getCo)
        .from(TypedSent::co, Co::valueOf)
        .set(Typed::getCount)
        .from(TypedSent::count, Integer::valueOf)
        .set(Typed::getLabel)
        .from(TypedSent::label, String::valueOf);

      Updater<SpotChange, Spot> SPOT = apply(SpotChange.class)
        .to(Spot.class)
        .matching(Spot::getCode)
        .setOnce(Spot::getCode)
        .from(SpotChange::newCode);

      Updater<BayChange, Bay> BAY = apply(BayChange.class).to(Bay.class).each(Bay::getSpots, SPOT);

      Updater<KidSent, Kid> KID = apply(KidSent.class).to(Kid.class).matching(Kid::getId).protect(Kid::getOwner);

      Updater<OwnerSent, Owner> OWNER = apply(OwnerSent.class).to(Owner.class).each(Owner::getKids, KID);

      Updater<LineSent, Line> LINE = apply(LineSent.class)
        .to(Line.class)
        .matching(Line::getId)
        .setOnce(Line::getPrice)
        .fromService(Catalog::price);

      Updater<LineSent, Line> BY_KEY = apply(LineSent.class).to(Line.class).protect(Line::getPrice);

      Updater<Sent, Held> PRICED = apply(Sent.class)
        .to(Held.class)
        .each(Held::getLines, LINE)
        .each(Held::getTags, LINE)
        .each(Held::getByKey, BY_KEY)
        .set(Held::getName)
        .fromService(Clock::now)
        .ignoring(Sent::name);
    }
    """;

  private static ApplyColumns columns;

  @BeforeAll
  static void compile() {
    columns = new ApplyColumns(ProcessorHarness.source("g.Model", HEAD + MODEL));
  }

  /** What {@code scenario} of the model gives, the same on both paths. */
  private static String both(final String scenario) {
    final var runtime = ApplyColumns.run(columns.runtime, "g.Model", scenario);
    final var generated = ApplyColumns.run(columns.generated, "g.Model", scenario);
    assertEquals(runtime, generated, scenario + ": the runtime path and the generated code agree");
    return runtime;
  }

  /**
   * The refusal of field {@code M}, {@code mapper}, over the classes {@code models} declares in
   * package {@code r}, the same on both paths: the runtime path's the first time it is used, the
   * processor's at compile time; or what it needs where both accept it.
   */
  static String refused(final String mapper, final String... models) {
    final var sources = new ArrayList<JavaFileObject>();
    for (final var model : models) {
      final var name = model.replaceFirst("(?s)^.*?(?:class|record|interface|enum)\\s+(\\w+).*$", "$1");
      sources.add(ProcessorHarness.source("r." + name, "package r;\n\nimport java.util.*;\n\n" + model));
    }
    sources.add(
      ProcessorHarness.source(
        "r.Mappers",
        """
          package r;

          import static io.github.eschizoid.telescope.Telescope.apply;
          import static io.github.eschizoid.telescope.Telescope.map;

          import io.github.eschizoid.telescope.conversion.Mapper;
          import io.github.eschizoid.telescope.conversion.Updater;

          public interface Mappers {
          """ +
          "  " +
          mapper +
          "\n}\n"
      )
    );
    sources.add(
      ProcessorHarness.source(
        "r.Use",
        """
        package r;

        public final class Use {
          public static String run() {
            try {
              return Mappers.M.services().toString();
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """
      )
    );
    final var array = sources.toArray(JavaFileObject[]::new);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), array);
    assertTrue(plain.success(), plain::errorMessages);
    final var atRuntime = ApplyColumns.run(ApplyColumns.loader(plain), "r.Use", "run");
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), array);
    final var errors = new ArrayList<String>();
    // javac indents each line of a message after the first by two spaces.
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    assertEquals(
      atRuntime.startsWith("[") ? List.of() : List.of(atRuntime),
      errors,
      "the processor refuses in the runtime path's words"
    );
    return atRuntime;
  }

  @Test
  @DisplayName("a held object of a subclass is written through the subclass's own setters")
  void aHeldSubclassIsWrittenThroughItsOwnSetters() {
    assertEquals("ada!", both("subclass"));
  }

  @Test
  @DisplayName(
    "a replace removing a kid leaves the owner it points at, since nothing declares a back-reference, and a new kid" +
      " points at none"
  )
  void noBackReferenceIsGuessed() {
    assertEquals("a2->owner c->none removed b->owner", both("unpointed"));
  }

  @Test
  @DisplayName("with(...) refuses a null, a value nothing calls, two values for one service and a service not given")
  void withRefusesByName() {
    assertEquals(
      """
      IllegalArgumentException: Mappers.PRICED.with(...) got null as its first value, and takes a Clock and a Catalog
      IllegalArgumentException: Mappers.PRICED.with(...) takes a Clock and a Catalog, and got a String
      IllegalArgumentException: Mappers.PRICED.with(...) got two Catalog, and takes one
      IllegalArgumentException: Mappers.PRICED.with(...) also needs a Clock: set(Held::getName).fromService(Clock::now) calls it

        WRITE  Mappers.PRICED.with(clock, catalog)
      IllegalArgumentException: Mappers.PRICED.with(...) also needs a Clock: set(Held::getName).fromService(Clock::now) calls it

        WRITE  Mappers.PRICED.with(clock, catalog)
      IllegalStateException: Mappers.PRICED cannot run without a Clock: set(Held::getName).fromService(Clock::now) calls it

        WRITE  inject Updater<Sent, Held>
               with Spring or Quarkus, which give it its services
        OR     Mappers.PRICED.with(clock, catalog)
               anywhere else, as in a test: PRICED calls a Clock and a Catalog
      [class g.Model$Clock, class g.Model$Catalog]""",
      both("withRefusals")
    );
  }

  @Test
  @DisplayName("a refusal names the element of a list by its index, an element of a set by the set, a map's by its key")
  void refusalsNameWhereTheValueWasSent() {
    assertEquals(
      """
      RefusedValueException: Mappers.PRICED could not change the Held: lines[1].quantity was refused, unlucky
      RefusedValueException: Mappers.PRICED could not change the Held: lines[1].quantity was refused, unlucky
      RefusedValueException: Mappers.PRICED could not change the Held: tags.quantity was refused, unlucky
      RefusedValueException: Mappers.PRICED could not change the Held: byKey[k].quantity is missing""",
      both("positions")
    );
  }

  @Test
  @DisplayName(
    "explain() says which path runs, and each service the updater calls, bound or not, the same on both paths"
  )
  void explainSaysWhatRunsAndWhatIsCalled() {
    final var runtime = ApplyColumns.run(columns.runtime, "g.Model", "explained");
    final var generated = ApplyColumns.run(columns.generated, "g.Model", "explained");
    final var parts = runtime.split("\n--\n");
    assertTrue(parts[0].startsWith("Mappers.PRICED changes a Held with a Sent\n"), runtime);
    assertTrue(parts[0].contains("the Clock service's now, asked for each Sent; no Clock given yet\n"), runtime);
    assertTrue(parts[1].contains("the Clock service's now, asked for each Sent\n"), runtime);
    assertTrue(parts[0].contains("each one by LINE; lines not sent stay on update; no Catalog given yet\n"), runtime);
    assertEquals(parts[0].replace("; no Clock given yet", "").replace("; no Catalog given yet", ""), parts[1]);
    assertEquals(
      runtime.replace("at run time: telescope-codegen did not compile g.Mappers", "generated code"),
      generated
    );
  }

  @Test
  @DisplayName(
    "an each naming an updater declared after its own field is refused for the null it is handed, the processor" +
      " naming the field and where to move it"
  )
  void anUpdaterDeclaredLaterIsRefused() {
    final var owner =
      "public class Owner { private List<Kid> kids = new ArrayList<>(); public List<Kid> getKids() { return kids; }" +
      " public void setKids(List<Kid> v) { kids = v; } }";
    final var kid =
      "public class Kid { private Long id; private String name; public Long getId() { return id; }" +
      " public void setId(Long v) { id = v; } public String getName() { return name; }" +
      " public void setName(String v) { name = v; } }";
    assertEquals(
      List.of(
        """
        Mappers.M cannot use the updater in each(Owner::getKids, …): that field is still null

          WRITE  that updater above M
                 if Mappers declares it below M
          OR     that updater in a class of its own
                 if its class and Mappers use each other
          OR     take kids out of OwnerSent
                 if it is M itself""",
        """
        Mappers.M cannot use Mappers.LATER: LATER is declared below M, and is still null when M is made

          WRITE  LATER above M
                 in Mappers"""
      ),
      onEachPath(
        "Updater<OwnerSent, Owner> M = apply(OwnerSent.class).to(Owner.class).each(Owner::getKids, Mappers.LATER);\n" +
          "  Updater<KidSent, Kid> LATER = apply(KidSent.class).to(Kid.class).matching(Kid::getId);",
        owner,
        kid,
        "public record OwnerSent(List<KidSent> kids) {}",
        "public record KidSent(Long id, String name) {}"
      )
    );
    assertEquals(
      """
      Mappers.M cannot use itself in each(Owner::getKids, …): M is still null while it is made

        WRITE  take kids out of OwnerSent
               and change that list in your service""",
      onEachPath(
        "Updater<OwnerSent, Owner> M = apply(OwnerSent.class).to(Owner.class).each(Owner::getKids, Mappers.M);",
        owner.replace("List<Kid>", "List<Owner>"),
        "public record OwnerSent(List<OwnerSent> kids) {}"
      ).get(1)
    );
  }

  private static final String LINES_ORDER =
    "public class Order { private List<Line> lines = new ArrayList<>(); public List<Line> getLines() { return lines; }" +
    " public void setLines(List<Line> v) { lines = v; } }";

  private static final String LINE =
    "public class Line { private Long id; private Integer qty; public Long getId() { return id; }" +
    " public void setId(Long v) { id = v; } public Integer getQty() { return qty; }" +
    " public void setQty(Integer v) { qty = v; } }";

  private static final String LINE_SENT = "public record LineSent(Long id, Integer qty) {}";

  private static final String LINE_UPDATER =
    "Updater<LineSent, Line> LINE = apply(LineSent.class).to(Line.class).matching(Line::getId);\n  ";

  @Test
  @DisplayName("a setOnce changing each element through an updater is refused, offering the each that compiles")
  void setOnceThroughAnUpdaterOfElements() {
    assertEquals(
      """
      Mappers.M cannot use setOnce for lines: setOnce writes a new object once, and LINE changes the elements of a list

        WRITE  .each(Order::getLines, Mappers.LINE)
        AND    .setOnce(…)
               in Mappers.LINE, for what only a new Line gets""",
      refused(
        LINE_UPDATER +
          "Updater<OrderSent, Order> M = apply(OrderSent.class).to(Order.class)" +
          ".setOnce(Order::getLines).from(OrderSent::lines, LINE);",
        LINES_ORDER,
        LINE,
        LINE_SENT,
        "public record OrderSent(List<LineSent> lines) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        LINE_UPDATER +
          "Updater<OrderSent, Order> M = apply(OrderSent.class).to(Order.class).each(Order::getLines, Mappers.LINE);",
        LINES_ORDER,
        LINE,
        LINE_SENT,
        "public record OrderSent(List<LineSent> lines) {}"
      )
    );
  }

  @Test
  @DisplayName("an each whose sent class lacks the collection is refused, offering the declaration that compiles")
  void eachOfNothingSent() {
    assertEquals(
      """
      Mappers.M cannot read lines: OrderSent has no lines

        WRITE  List<LineSent> lines
               in OrderSent""",
      refused(
        LINE_UPDATER +
          "Updater<OrderSent, Order> M = apply(OrderSent.class).to(Order.class).each(Order::getLines, LINE)" +
          ".ignoring(OrderSent::note);",
        LINES_ORDER,
        LINE,
        LINE_SENT,
        "public record OrderSent(String note) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        LINE_UPDATER +
          "Updater<OrderSent, Order> M = apply(OrderSent.class).to(Order.class).each(Order::getLines, LINE)" +
          ".ignoring(OrderSent::note);",
        LINES_ORDER,
        LINE,
        LINE_SENT,
        "public record OrderSent(String note, List<LineSent> lines) {}"
      )
    );
  }

  /**
   * The refusal of field {@code M}, holding {@code mapper}, on the runtime path, then the
   * processor's errors, joined: what each path says where one tells apart what the other cannot.
   */
  private static List<String> onEachPath(final String mapper, final String... models) {
    final var sources = new ArrayList<JavaFileObject>();
    for (final var model : models) {
      final var name = model.replaceFirst("(?s)^.*?(?:class|record|interface|enum)\\s+(\\w+).*$", "$1");
      sources.add(ProcessorHarness.source("r." + name, "package r;\n\nimport java.util.*;\n\n" + model));
    }
    sources.add(
      ProcessorHarness.source(
        "r.Mappers",
        """
          package r;

          import static io.github.eschizoid.telescope.Telescope.apply;

          import io.github.eschizoid.telescope.conversion.Updater;

          public interface Mappers {
          """ +
          "  " +
          mapper +
          "\n}\n"
      )
    );
    sources.add(
      ProcessorHarness.source(
        "r.Use",
        """
        package r;

        public final class Use {
          public static String run() {
            try {
              return Mappers.M.services().toString();
            } catch (RuntimeException e) {
              return e.getMessage();
            }
          }
        }
        """
      )
    );
    final var array = sources.toArray(JavaFileObject[]::new);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), array);
    assertTrue(plain.success(), plain::errorMessages);
    final var processed = ProcessorHarness.compileFully(List.of(new MapperProcessor()), List.of(), array);
    final var errors = new ArrayList<String>();
    for (final var error : processed.errors()) errors.add(error.getMessage(Locale.ROOT).replace("\n  ", "\n"));
    return List.of(ApplyColumns.run(ApplyColumns.loader(plain), "r.Use", "run"), String.join("\n\n", errors));
  }

  @Test
  @DisplayName(
    "a held class that is sealed and abstract is refused by name, an interface and a class alike, and a sealed class" +
      " with instances of its own is changed"
  )
  void aSealedHeldClassIsRefused() {
    assertEquals("b t", both("concreteSealed"));
    assertEquals(
      """
      Mappers.M cannot change a Pet: it is sealed, and an updater changes one class

        WRITE  …
               an updater for each class Pet permits, picked in your service by the class held""",
      refused(
        "Updater<PetSent, Pet> M = apply(PetSent.class).to(Pet.class);",
        "public sealed interface Pet permits Cat { String getName(); void setName(String v); }",
        "public final class Cat implements Pet { private String name; public String getName() { return name; }" +
          " public void setName(String v) { name = v; } }",
        "public record PetSent(String name) {}"
      )
    );
    assertEquals(
      """
      Mappers.M cannot change an Animal: it is sealed, and an updater changes one class

        WRITE  …
               an updater for each class Animal permits, picked in your service by the class held""",
      refused(
        "Updater<PetSent, Animal> M = apply(PetSent.class).to(Animal.class);",
        "public sealed abstract class Animal permits Cow { private String name; public String getName() {" +
          " return name; } public void setName(String v) { name = v; } }",
        "public final class Cow extends Animal {}",
        "public record PetSent(String name) {}"
      )
    );
  }

  private static final String CUP = """
    @jakarta.persistence.Entity
    public class Cup {
      @jakarta.persistence.Id @jakarta.persistence.GeneratedValue private Long id;
      @jakarta.persistence.Version private Long version;
      private String name;
      public Long getId() { return id; }
      public void setId(Long v) { id = v; }
      public Long getVersion() { return version; }
      public void setVersion(Long v) { version = v; }
      public String getName() { return name; }
      public void setName(String v) { name = v; }
    }
    """;

  @Test
  @DisplayName("an updater of an abstract class changes the object held, and one that makes elements is refused")
  void anAbstractHeldClassIsRefusedWhereOneWouldBeMade() {
    assertEquals("Bolt m8x", both("abstractHeld"));
    assertEquals(
      """
      Mappers.M cannot make a new Line: it is abstract

        WRITE  …
               an updater for each class that extends Line
        OR     take .matching(Line::getId) out
               the updater then only changes what is held""",
      refused(
        "Updater<LineSent, Line> M = apply(LineSent.class).to(Line.class).matching(Line::getId);",
        "public abstract class Line { private Long id; private String name; public Long getId() { return id; }" +
          " public void setId(Long v) { id = v; } public String getName() { return name; }" +
          " public void setName(String v) { name = v; } }",
        "public record LineSent(Long id, String name) {}"
      )
    );
  }

  @Test
  @DisplayName(
    "a property of another type converts by name as map converts it, a from naming the step runs, and a pair map" +
      " refuses is refused with the line map proposes"
  )
  void aConversionByNameOffersTheStepThatWorks() {
    assertEquals("B 7 3", both("converted"));
    final var held =
      "public class H { private Co c; private Integer n; private String s; public Co getC() { return c; }" +
      " public void setC(Co v) { c = v; } public Integer getN() { return n; } public void setN(Integer v) { n = v; }" +
      " public String getS() { return s; } public void setS(String v) { s = v; } }";
    assertEquals(
      "[]",
      refused(
        "Updater<X, H> M = apply(X.class).to(H.class);",
        held,
        "public record X(String c, String n, Integer s) {}",
        "public enum Co { A, B }"
      )
    );
    assertEquals(
      "[]",
      refused(
        "Updater<X, H> M = apply(X.class).to(H.class);",
        held,
        "public record X(Ko c) {}",
        "public enum Co { A, B }",
        "public enum Ko { A, B }"
      )
    );
    assertEquals(
      """
      Mappers.M cannot write H.n: X.n is a Boolean, and H.n is an Integer

        FIELD  TYPE     CHANGED BY
        n      Integer  X.n, a Boolean

        WRITE  .set(H::getN).from(X::n, …)
               a static method of yours that takes a Boolean and gives an Integer
        OR     take n out of X""",
      refused(
        "Updater<X, H> M = apply(X.class).to(H.class);",
        held,
        "public record X(Boolean n) {}",
        "public enum Co { A, B }"
      )
    );
  }

  @Test
  @DisplayName(
    "with keys the application assigns, a new element sends its key under another name, and a key no element holds" +
      " is refused"
  )
  void anAssignedKeyIsSentUnderAnotherName() {
    assertEquals(
      "a:5 b:2 RefusedValueException: Mappers.BAY could not change the Bay: spots[0].code is unknown",
      both("assignedKeys")
    );
  }

  @Test
  @DisplayName("a word writing an entity's version is refused, in an updater and in a mapper alike")
  void aWordWritingTheVersionIsRefused() {
    final var inAnUpdater = """
      Mappers.M cannot write Cup.version: the persistence provider writes the version

        WRITE  take .set(Cup::getVersion) out
               compare the version the client read with Cup.version in your service""";
    assertEquals(
      inAnUpdater,
      refused(
        "Updater<CupSent, Cup> M = apply(CupSent.class).to(Cup.class).set(Cup::getVersion).to(1L);",
        CUP,
        "public record CupSent(String name) {}"
      )
    );
    assertEquals(
      inAnUpdater,
      refused(
        "Updater<CupSent, Cup> M = apply(CupSent.class).to(Cup.class).set(Cup::getVersion).from(CupSent::rev);",
        CUP,
        "public record CupSent(String name, Long rev) {}"
      )
    );
    assertEquals(
      """
      Mappers.M cannot write Cup.version: the persistence provider writes the version

        WRITE  take .set(Cup::getVersion) out
               the provider gives a new object its first version""",
      refused(
        "Mapper<CupSent, Cup> M = map(CupSent.class).to(Cup.class).set(Cup::getVersion).to(1L);",
        CUP,
        "public record CupSent(String name) {}"
      )
    );
  }

  @Test
  @DisplayName("a version sent and not named in ignoring is refused, saying to leave it to the service")
  void aSentVersionIsIgnored() {
    assertEquals(
      """
      Mappers.M cannot use CupSent.version: the persistence provider writes Cup.version

        WRITE  .ignoring(CupSent::version)
               compared with Cup.version in your service""",
      refused(
        "Updater<CupSent, Cup> M = apply(CupSent.class).to(Cup.class);",
        CUP,
        "public record CupSent(String name, Long version) {}"
      )
    );
    assertEquals(
      "[]",
      refused(
        "Updater<CupSent, Cup> M = apply(CupSent.class).to(Cup.class).ignoring(CupSent::version);",
        CUP,
        "public record CupSent(String name, Long version) {}"
      )
    );
  }
}

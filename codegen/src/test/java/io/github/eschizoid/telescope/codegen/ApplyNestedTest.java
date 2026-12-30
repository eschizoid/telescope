package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A nested object changed, or made, by an updater of its own, {@code set(Player::getSettings)
 * .from(PlayerChanges::settings, SETTINGS)}, on both paths: a held object keeps what was not sent,
 * and one made where none is held is complete, at every depth.
 */
class ApplyNestedTest {

  private static JavaFileObject[] model() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "nest.Player",
        """
        package nest;

        public class Player {
          private String id;
          private String name;
          private Settings settings;

          public String getId() { return id; }
          public void setId(String v) { id = v; }
          public String getName() { return name; }
          public void setName(String v) { name = v; }
          public Settings getSettings() { return settings; }
          public void setSettings(Settings v) { settings = v; }

          @Override
          public String toString() { return id + " " + name + " " + settings; }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Settings",
        """
        package nest;

        import java.time.Instant;

        public class Settings {
          private String theme;
          private boolean sound;
          private Instant since;
          private Display display;

          public String getTheme() { return theme; }
          public void setTheme(String v) { theme = v; }
          public boolean isSound() { return sound; }
          public void setSound(boolean v) { sound = v; }
          public Instant getSince() { return since; }
          public void setSince(Instant v) { since = v; }
          public Display getDisplay() { return display; }
          public void setDisplay(Display v) { display = v; }

          @Override
          public String toString() {
            return "[" + theme + "/" + (sound ? "sound" : "quiet") + " since " + since + " " + display + "]";
          }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Display",
        """
        package nest;

        public class Display {
          private Integer size;
          private String made;
          private Font font;

          public Integer getSize() { return size; }
          public void setSize(Integer v) { size = v; }
          public String getMade() { return made; }
          public void setMade(String v) { made = v; }
          public Font getFont() { return font; }
          public void setFont(Font v) { font = v; }

          @Override
          public String toString() { return "(" + size + " " + made + " " + font + ")"; }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Font",
        """
        package nest;

        import java.time.Instant;

        public class Font {
          private String family;
          private Instant since;

          public String getFamily() { return family; }
          public void setFamily(String v) { family = v; }
          public Instant getSince() { return since; }
          public void setSince(Instant v) { since = v; }

          @Override
          public String toString() { return family + " since " + since; }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Node",
        """
        package nest;

        public class Node {
          private String name;
          private Node child;

          public String getName() { return name; }
          public void setName(String v) { name = v; }
          public Node getChild() { return child; }
          public void setChild(Node v) { child = v; }

          @Override
          public String toString() { return name + (child == null ? "" : ">" + child); }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Link",
        """
        package nest;

        public class Link {
          private String name;
          private String made;
          private Link next;

          public String getName() { return name; }
          public void setName(String v) { name = v; }
          public String getMade() { return made; }
          public void setMade(String v) { made = v; }
          public Link getNext() { return next; }
          public void setNext(Link v) { next = v; }

          @Override
          public String toString() { return name + "(" + made + ")" + (next == null ? "" : ">" + next); }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Owner",
        """
        package nest;

        public class Owner {
          private String label;
          private Node root;

          public String getLabel() { return label; }
          public void setLabel(String v) { label = v; }
          public Node getRoot() { return root; }
          public void setRoot(Node v) { root = v; }

          @Override
          public String toString() { return label + " " + root; }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Keeper",
        """
        package nest;

        import java.util.Map;
        import java.util.TreeMap;

        public class Keeper {
          private String name;
          private Map<String, Pet> pets = new TreeMap<>();

          public String getName() { return name; }
          public void setName(String v) { name = v; }
          public Map<String, Pet> getPets() { return pets; }
          public void setPets(Map<String, Pet> v) { pets = v; }

          @Override
          public String toString() { return name + " " + pets; }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Pet",
        """
        package nest;

        import java.time.Instant;

        public class Pet {
          private String name;
          private int legs;
          private Instant since;

          public String getName() { return name; }
          public void setName(String v) { name = v; }
          public int getLegs() { return legs; }
          public void setLegs(int v) { legs = v; }
          public Instant getSince() { return since; }
          public void setSince(Instant v) { since = v; }

          @Override
          public String toString() { return name + "/" + legs + " since " + since; }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Changes",
        """
        package nest;

        import java.util.Map;

        public final class Changes {
          private Changes() {}

          public record KeeperChanges(String name, Map<String, PetChanges> pets) {}
          public record PetChanges(String name, Integer legs) {}

          public record PlayerChanges(String name, SettingsChanges settings) {}
          public record SettingsChanges(String theme, Boolean sound, DisplayChanges display) {}
          public record DisplayChanges(Integer size, FontChanges font) {}
          public record FontChanges(String family) {}
          public record NodeChanges(String name, NodeChanges child) {}
          public record OwnerChanges(String label, NodeChanges root) {}
          public record LinkChanges(String name, LinkChanges next) {}
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Defaults",
        """
        package nest;

        public final class Defaults {
          private Defaults() {}

          public static Settings settings() {
            final var settings = new Settings();
            settings.setTheme("default");
            return settings;
          }
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Mappers",
        """
        package nest;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;
        import java.time.Clock;
        import nest.Changes.*;

        public interface Mappers {
          Updater<FontChanges, Font> FONT = apply(FontChanges.class)
            .to(Font.class)
            .setOnce(Font::getSince)
            .fromService(Clock::instant);

          Updater<DisplayChanges, Display> DISPLAY = apply(DisplayChanges.class)
            .to(Display.class)
            .setOnce(Display::getMade)
            .to("made")
            .set(Display::getFont)
            .from(DisplayChanges::font, FONT);

          Updater<DisplayChanges, Display> DISPLAY_ONCE = apply(DisplayChanges.class)
            .to(Display.class)
            .protect(Display::getMade)
            .setOnce(Display::getFont)
            .from(DisplayChanges::font, FONT);

          Updater<SettingsChanges, Settings> SETTINGS_ONCE = apply(SettingsChanges.class)
            .to(Settings.class)
            .protect(Settings::getSince)
            .set(Settings::getDisplay)
            .from(SettingsChanges::display, DISPLAY_ONCE);

          Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class)
            .to(Settings.class)
            .setOnce(Settings::getSince)
            .fromService(Clock::instant)
            .set(Settings::getDisplay)
            .from(SettingsChanges::display, DISPLAY);

          Updater<PlayerChanges, Player> PLAYER = apply(PlayerChanges.class)
            .to(Player.class)
            .set(Player::getSettings)
            .from(PlayerChanges::settings, SETTINGS);

          Updater<PlayerChanges, Player> DEFAULTED = apply(PlayerChanges.class)
            .to(Player.class)
            .set(Player::getSettings)
            .from(PlayerChanges::settings, SETTINGS)
            .orElse(Defaults::settings);

          Updater<PetChanges, Pet> PET = apply(PetChanges.class).to(Pet.class).setOnce(Pet::getSince).fromService(Clock::instant);

          Updater<KeeperChanges, Keeper> KEEPER = apply(KeeperChanges.class).to(Keeper.class).each(Keeper::getPets, PET);

          Updater<NodeChanges, Node> TREE = apply(NodeChanges.class).to(Node.class);

          Updater<LinkChanges, Link> LINK = apply(LinkChanges.class).to(Link.class).setOnce(Link::getMade).to("made");

          Updater<OwnerChanges, Owner> OWNER = apply(OwnerChanges.class)
            .to(Owner.class)
            .set(Owner::getRoot)
            .from(OwnerChanges::root, TREE);
        }
        """
      ),
      ProcessorHarness.source(
        "nest.Scenarios",
        """
        package nest;

        import io.github.eschizoid.telescope.conversion.Updater;
        import java.time.Clock;
        import java.time.Instant;
        import java.time.ZoneOffset;
        import java.util.HashMap;
        import java.util.List;
        import java.util.Map;
        import nest.Changes.*;

        public final class Scenarios {
          private Scenarios() {}

          private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
          private static final Instant THEN = Instant.parse("2020-01-01T00:00:00Z");

          private static Updater<PlayerChanges, Player> player() {
            return Mappers.PLAYER.with(CLOCK);
          }

          private static Player held() {
            final var font = new Font();
            font.setFamily("serif");
            font.setSince(THEN);
            final var display = new Display();
            display.setSize(10);
            display.setMade("old");
            display.setFont(font);
            final var settings = new Settings();
            settings.setTheme("light");
            settings.setSince(THEN);
            settings.setDisplay(display);
            final var player = new Player();
            player.setId("p1");
            player.setName("ann");
            player.setSettings(settings);
            return player;
          }

          private static Player bare() {
            final var player = new Player();
            player.setId("p1");
            player.setName("ann");
            return player;
          }

          public static String madeWhole() {
            return String.valueOf(
              player()
                .update(
                  bare(),
                  new PlayerChanges(
                    null,
                    new SettingsChanges("dark", true, new DisplayChanges(12, new FontChanges("mono")))
                  )
                )
            );
          }

          public static String madeAsSent() {
            final var made = player().update(bare(), new PlayerChanges(null, new SettingsChanges("dark", false, null)));
            final var held = bare();
            try {
              player().update(held, new PlayerChanges("bob", new SettingsChanges("dark", null, null)));
              return made + " | written " + held;
            } catch (RuntimeException e) {
              return made + " | " + e.getMessage() + " | " + held;
            }
          }

          public static String changedInPlace() {
            final var held = held();
            final var settings = held.getSettings();
            final var font = settings.getDisplay().getFont();
            player()
              .update(
                held,
                new PlayerChanges(null, new SettingsChanges("dark", null, new DisplayChanges(null, new FontChanges("mono"))))
              );
            return held + " same " + (held.getSettings() == settings && settings.getDisplay().getFont() == font);
          }

          public static String updateSendingNull() {
            return String.valueOf(player().update(held(), new PlayerChanges("bob", null)));
          }

          public static String updateSendingNothing() {
            return String.valueOf(player().update(bare(), new PlayerChanges(null, new SettingsChanges(null, null, null))));
          }

          public static String nothingAtDepth() {
            final var held = held();
            held.getSettings().setDisplay(null);
            final var nothing = new DisplayChanges(null, new FontChanges(null));
            return String.valueOf(player().update(held, new PlayerChanges(null, new SettingsChanges(null, null, nothing))));
          }

          public static String replaceSendingNull() {
            return String.valueOf(player().replace(held(), new PlayerChanges("bob", null)));
          }

          public static String replaceHeld() {
            return String.valueOf(player().replace(held(), new PlayerChanges("bob", new SettingsChanges("dark", true, null))));
          }

          public static String orElse() {
            final var defaulted = Mappers.DEFAULTED.with(CLOCK);
            return (
              defaulted.replace(held(), new PlayerChanges("bob", null)) +
              " | " +
              defaulted.update(held(), new PlayerChanges("bob", null))
            );
          }

          public static String refusedInTheMiddle() {
            final var held = held();
            try {
              player().replace(held, new PlayerChanges("bob", new SettingsChanges("dark", null, null)));
              return "written " + held;
            } catch (RuntimeException e) {
              return e.getMessage() + " | " + held;
            }
          }

          public static String services() {
            return Mappers.PLAYER.services() + " " + Mappers.SETTINGS.services() + " " + Mappers.DISPLAY.services();
          }

          private static Keeper keeper() {
            final var keeper = new Keeper();
            keeper.setName("kim");
            for (final var name : List.of("fifi", "rex")) {
              final var pet = new Pet();
              pet.setName(name);
              pet.setLegs(4);
              pet.setSince(THEN);
              keeper.getPets().put(name, pet);
            }
            return keeper;
          }

          private static Updater<KeeperChanges, Keeper> keepers() {
            return Mappers.KEEPER.with(CLOCK);
          }

          public static String mapUpdated() {
            final var keeper = keeper();
            final var pets = keeper.getPets();
            final var rex = pets.get("rex");
            final var sent = new HashMap<String, PetChanges>();
            sent.put("rex", new PetChanges("Rex", null));
            sent.put("tom", new PetChanges("Tom", 3));
            sent.put("fifi", null);
            sent.put("none", new PetChanges(null, null));
            keepers().update(keeper, new KeeperChanges(null, sent));
            return keeper + " same " + (keeper.getPets() == pets && pets.get("rex") == rex);
          }

          public static String mapReplaced() {
            final var keeper = keeper();
            final var pets = keeper.getPets();
            keepers().replace(keeper, new KeeperChanges("kay", Map.of("rex", new PetChanges("Rex", 3))));
            return keeper + " same " + (keeper.getPets() == pets);
          }

          public static String mapMade() {
            final var keeper = new Keeper();
            keeper.setPets(null);
            keepers().update(keeper, new KeeperChanges(null, Map.of("tom", new PetChanges("Tom", 3))));
            return keeper.toString();
          }

          public static String mapRefused() {
            final var keeper = keeper();
            try {
              keepers().update(keeper, new KeeperChanges("kay", Map.of("tom", new PetChanges("Tom", null))));
              return "written " + keeper;
            } catch (RuntimeException e) {
              return e.getMessage() + " | " + keeper;
            }
          }

          private static Link links() {
            final var b = new Link();
            b.setName("b");
            b.setMade("old");
            final var a = new Link();
            a.setName("a");
            a.setMade("old");
            a.setNext(b);
            return a;
          }

          public static String setOnceThroughAnUpdater() {
            final var once = Mappers.SETTINGS_ONCE.with(CLOCK);
            final var held = held().getSettings();
            final var font = held.getDisplay().getFont();
            once.update(held, new SettingsChanges(null, null, new DisplayChanges(null, new FontChanges("mono"))));
            final var made = new Settings();
            once.update(made, new SettingsChanges(null, null, new DisplayChanges(11, new FontChanges("mono"))));
            return held.getDisplay() + " same " + (held.getDisplay().getFont() == font) + " | " + made.getDisplay();
          }

          public static String ownWordsBelow() {
            final var updated = Mappers.LINK.update(
              links(),
              new LinkChanges("A", new LinkChanges(null, new LinkChanges("c", null)))
            );
            final var replaced = Mappers.LINK.replace(links(), new LinkChanges("A", new LinkChanges("B", null)));
            final var made = new Link();
            Mappers.LINK.replace(made, new LinkChanges("x", new LinkChanges("y", null)));
            return updated + " | " + replaced + " | " + made;
          }

          public static String selfContaining() {
            final var b = new Node();
            b.setName("b");
            final var a = new Node();
            a.setName("a");
            a.setChild(b);
            final var owner = new Owner();
            owner.setLabel("o");
            owner.setRoot(a);
            Mappers.OWNER.update(
              owner,
              new OwnerChanges(null, new NodeChanges(null, new NodeChanges("B", new NodeChanges("c", null))))
            );
            final var made = new Owner();
            Mappers.OWNER.update(made, new OwnerChanges("p", new NodeChanges("x", new NodeChanges("y", null))));
            return owner + " | " + made + " | same " + (owner.getRoot() == a && a.getChild() == b);
          }
        }
        """
      ),
    };
  }

  private static ApplyColumns columns;

  /** The two columns of the model, compiled once. */
  private static ApplyColumns columns() {
    if (columns == null) columns = new ApplyColumns(model());
    return columns;
  }

  /** What scenario {@code method} returns, the same on both paths. */
  private static String run(final String method) {
    final var runtime = ApplyColumns.run(columns().runtime, "nest.Scenarios", method);
    assertEquals(runtime, ApplyColumns.run(columns().generated, "nest.Scenarios", method), "both paths agree");
    return runtime;
  }

  @Test
  @DisplayName("each updater named for a nested object gets code of its own, which the owner's calls")
  void generated() {
    final var generated = columns().processed.generated();
    for (final var field : List.of(
      "FONT",
      "DISPLAY",
      "SETTINGS",
      "PLAYER",
      "DEFAULTED",
      "PET",
      "KEEPER",
      "LINK",
      "TREE",
      "OWNER"
    )) {
      assertTrue(generated.containsKey("nest.Mappers_" + field), () -> field + " in " + generated.keySet());
    }
    assertTrue(generated.get("nest.Mappers_PLAYER").contains("Mappers_SETTINGS.prepareUpdate("));
    assertTrue(generated.get("nest.Mappers_PLAYER").contains("Mappers_SETTINGS.forward("));
  }

  @Test
  @DisplayName("where none is held, the updater makes the nested object complete, at every depth")
  void madeWhole() {
    assertEquals(
      "p1 ann [dark/sound since 2026-01-01T00:00:00Z (12 made mono since 2026-01-01T00:00:00Z)]",
      run("madeWhole")
    );
    assertEquals(
      "p1 ann [dark/quiet since 2026-01-01T00:00:00Z null] | settings.sound: a value is needed" +
        " here (Settings.sound is a boolean); nothing was written | p1 ann null",
      run("madeAsSent")
    );
  }

  @Test
  @DisplayName("a held nested object is changed in place and keeps what was not sent, setOnce included")
  void changedInPlace() {
    assertEquals(
      "p1 ann [dark/quiet since 2020-01-01T00:00:00Z (10 old mono since 2020-01-01T00:00:00Z)] same true",
      run("changedInPlace")
    );
  }

  @Test
  @DisplayName("sent null, update writes nothing and replace clears; sent nulls only, update makes none")
  void sentNull() {
    assertEquals(
      "p1 bob [light/quiet since 2020-01-01T00:00:00Z (10 old serif since 2020-01-01T00:00:00Z)]",
      run("updateSendingNull")
    );
    assertEquals("p1 bob null", run("replaceSendingNull"));
    assertEquals("p1 ann null", run("updateSendingNothing"));
    assertEquals("p1 ann [light/quiet since 2020-01-01T00:00:00Z null]", run("nothingAtDepth"));
  }

  @Test
  @DisplayName("replace writes the held nested object by the updater's replace, a null clearing below it")
  void replaceHeld() {
    assertEquals("p1 bob [dark/sound since 2020-01-01T00:00:00Z null]", run("replaceHeld"));
  }

  @Test
  @DisplayName("an orElse gives the nested object where a replace is sent none, and an update writes nothing")
  void orElse() {
    assertEquals(
      "p1 bob [default/quiet since null null] | " +
        "p1 bob [light/quiet since 2020-01-01T00:00:00Z (10 old serif since 2020-01-01T00:00:00Z)]",
      run("orElse")
    );
  }

  @Test
  @DisplayName("a refusal in a nested updater names its place, and nothing is written")
  void refusedInTheMiddle() {
    assertEquals(
      "settings.sound: a value is needed here (Settings.sound is a boolean); nothing was" +
        " written | p1 ann [light/quiet since 2020-01-01T00:00:00Z (10 old serif since 2020-01-01T00:00:00Z)]",
      run("refusedInTheMiddle")
    );
  }

  @Test
  @DisplayName("the services of a nested updater are the owner's, at every depth")
  void services() {
    assertEquals("[class java.time.Clock] [class java.time.Clock] [class java.time.Clock]", run("services"));
  }

  @Test
  @DisplayName("an updater of a class that contains itself changes and makes it at every depth")
  void selfContaining() {
    assertEquals("o a>B>c | p x>y | same true", run("selfContaining"));
  }

  @Test
  @DisplayName(
    "what an updater says of its own pair holds where the pair comes up below it: a setOnce writes each made"
  )
  void ownWordsBelow() {
    assertEquals("A(old)>b(old)>c(made) | A(old)>B(old) | x(null)>y(made)", run("ownWordsBelow"));
  }

  @Test
  @DisplayName("a setOnce filled through an updater leaves a held object as it is and fills one the change makes")
  void setOnceThroughAnUpdater() {
    assertEquals(
      "(10 old serif since 2020-01-01T00:00:00Z) same true | (11 null mono since 2026-01-01T00:00:00Z)",
      run("setOnceThroughAnUpdater")
    );
  }

  @Test
  @DisplayName("each over a map of objects changes the object held under a key sent in place, and makes a new key's")
  void mapUpdated() {
    assertEquals(
      "kim {fifi=fifi/4 since 2020-01-01T00:00:00Z, rex=Rex/4 since 2020-01-01T00:00:00Z," +
        " tom=Tom/3 since 2026-01-01T00:00:00Z} same true",
      run("mapUpdated")
    );
    assertEquals("null {tom=Tom/3 since 2026-01-01T00:00:00Z}", run("mapMade"));
  }

  @Test
  @DisplayName("on replace, the map holds the keys sent alone, each held object replaced by the updater")
  void mapReplaced() {
    assertEquals("kay {rex=Rex/3 since 2020-01-01T00:00:00Z} same true", run("mapReplaced"));
  }

  @Test
  @DisplayName("a refusal under a key of a map names the key, and nothing is written")
  void mapRefused() {
    assertEquals(
      "pets[tom].legs: a value is needed here (Pet.legs is an int); nothing was written |" +
        " kim {fifi=fifi/4 since 2020-01-01T00:00:00Z, rex=rex/4 since 2020-01-01T00:00:00Z}",
      run("mapRefused")
    );
  }

  // ---------------------------------------------------------------- refusals

  private static final String KEEPER = """
    import java.util.Map;
    public class Keeper {
      private Map<String, Pet> pets;
      public Map<String, Pet> getPets() { return pets; }
      public void setPets(Map<String, Pet> v) { pets = v; }
    }
    """;

  private static final String PET = """
    public class Pet {
      private String name;
      private String since;
      public String getName() { return name; }
      public void setName(String v) { name = v; }
      public String getSince() { return since; }
      public void setSince(String v) { since = v; }
    }
    """;

  private static final String KEEPER_CHANGES = """
    import java.util.Map;
    public final class Changes {
      public record KeeperChanges(Map<String, PetChanges> pets) {}
      public record PetChanges(String name) {}
    }
    """;

  @Test
  @DisplayName("an object a change makes by name under a new key of a map, that misses a property, is refused")
  void mapByNameMissesAProperty() {
    assertEquals(
      """
      Mappers.M cannot make a new Pet for pets: nothing sets its since

          PetChanges  has no since
          Pet.since   String

          Write  static final Updater<PetChanges, Pet> PETS = \
      apply(PetChanges.class).to(Pet.class).protect(Pet::getSince)  above M; protect leaves since as new Pet() makes it
          and    .each(Keeper::getPets, \
      PETS)                                                                               in M
          or     \
      .setOnce(Pet::getSince).fromService(…)                                                                     in \
      PETS, in place of protect: a method of a service of yours""",
      refused(
        "Updater<KeeperChanges, Keeper> M = apply(KeeperChanges.class).to(Keeper.class);",
        KEEPER,
        PET,
        KEEPER_CHANGES
      )
    );
  }

  @Test
  @DisplayName("an updater named for the values of a map gives a new one every property, and has no matching")
  void mapUpdaterRules() {
    assertEquals(
      """
      Mappers.PET cannot make a new Pet: nothing sets its since

          PetChanges  has no since
          Pet.since   String

          Write  .setOnce(Pet::getSince).fromService(…)  a method of a service of yours
          or     .setOnce(Pet::getSince).to(…)           a fixed value
          or     .protect(Pet::getSince)                 leaves it as new Pet() makes it""",
      refused(
        """
        Updater<PetChanges, Pet> PET = apply(PetChanges.class).to(Pet.class);
        Updater<KeeperChanges, Keeper> M = apply(KeeperChanges.class).to(Keeper.class).each(Keeper::getPets, PET);
        """,
        KEEPER,
        PET,
        KEEPER_CHANGES
      )
    );
    assertEquals(
      """
      Mappers.M cannot use Mappers.PET for pets: PET has matching(...), which finds one element of a list, and \
      Keeper.pets finds each Pet by its key

          .each(Keeper::getPets, Mappers.PET)

          Write  take .matching(...) out of Mappers.PET""",
      refused(
        """
        Updater<PetChanges, Pet> PET = apply(PetChanges.class).to(Pet.class)
          .matching(Pet::getName).setOnce(Pet::getSince).to("today");
        Updater<KeeperChanges, Keeper> M = apply(KeeperChanges.class).to(Keeper.class).each(Keeper::getPets, PET);
        """,
        KEEPER,
        PET,
        KEEPER_CHANGES
      )
    );
    assertEquals(
      new Outcome("none", List.of(), List.of()),
      outcome(
        """
        Updater<PetChanges, Pet> PET = apply(PetChanges.class).to(Pet.class).setOnce(Pet::getSince).to("today");
        Updater<KeeperChanges, Keeper> M = apply(KeeperChanges.class).to(Keeper.class).each(Keeper::getPets, PET);
        """,
        KEEPER,
        PET,
        KEEPER_CHANGES
      )
    );
  }

  private static final String PLAYER = """
    public class Player {
      private Settings settings;
      private String name;
      public Settings getSettings() { return settings; }
      public void setSettings(Settings v) { settings = v; }
      public String getName() { return name; }
      public void setName(String v) { name = v; }
    }
    """;

  private static final String SETTINGS = """
    public class Settings {
      private String theme;
      private String since;
      public String getTheme() { return theme; }
      public void setTheme(String v) { theme = v; }
      public String getSince() { return since; }
      public void setSince(String v) { since = v; }
    }
    """;

  private static final String CHANGES = """
    public final class Changes {
      public record PlayerChanges(String name, SettingsChanges settings) {}
      public record SettingsChanges(String theme) {}
    }
    """;

  /** What compiling {@code mappers} over {@code models} came to: the refusal and the notes. */
  private record Outcome(String runtime, List<String> errors, List<String> notes) {}

  /**
   * The outcome of an interface {@code Mappers} holding {@code mappers}, over the classes {@code
   * models} declares, on both paths: the runtime path's refusal of field {@code M}, or {@code
   * none}, and the processor's errors and notes, as javac words them.
   */
  private static Outcome outcome(final String mappers, final String... models) {
    return outcomeOf("Mappers", "M", mappers, models);
  }

  /**
   * The outcome of an interface {@code iface} holding {@code mappers}, and of its field {@code
   * field}.
   */
  private static Outcome outcomeOf(
    final String iface,
    final String field,
    final String mappers,
    final String... models
  ) {
    final var sources = new ArrayList<JavaFileObject>();
    for (final var model : models) {
      final var name = model.substring(model.indexOf("class ") + 6, model.indexOf(' ', model.indexOf("class ") + 6));
      sources.add(ProcessorHarness.source("bad." + name, "package bad;\n" + model));
    }
    sources.add(
      ProcessorHarness.source(
        "bad." + iface,
        """
          package bad;

          import static io.github.eschizoid.telescope.Telescope.apply;

          import bad.Changes.*;
          import io.github.eschizoid.telescope.conversion.Updater;
          import java.time.Clock;

          public interface\s""" +
          iface +
          " {\n" +
          mappers +
          "\n}\n"
      )
    );
    sources.add(
      ProcessorHarness.source(
        "bad.Use",
        """
          package bad;

          public final class Use {
            public static String run() {
              try {
          """ +
          "      " +
          iface +
          "." +
          field +
          ".explain();\n" +
          """
                return "none";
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
    final var notes = new ArrayList<String>();
    for (final var each : processed.diagnostics()) {
      // javac indents each line of a message after the first by two spaces.
      final var text = each.getMessage(Locale.ROOT).replace("\n  ", "\n");
      if (each.getKind() == Diagnostic.Kind.ERROR) errors.add(text);
      if (each.getKind() == Diagnostic.Kind.NOTE && text.startsWith(iface + ".")) notes.add(text);
    }
    return new Outcome(ApplyColumns.run(ApplyColumns.loader(plain), "bad.Use", "run"), errors, notes);
  }

  /** The refusal of {@code mappers}, the same on both paths. */
  private static String refused(final String mappers, final String... models) {
    return refusedOf("Mappers", "M", mappers, models);
  }

  /**
   * The refusal of field {@code field} of {@code iface}, holding {@code mappers}, on both paths.
   */
  private static String refusedOf(
    final String iface,
    final String field,
    final String mappers,
    final String... models
  ) {
    final var outcome = outcomeOf(iface, field, mappers, models);
    assertEquals(List.of(outcome.runtime()), outcome.errors(), "the processor refuses in the runtime path's words");
    return outcome.runtime();
  }

  private static final String GUIDE_SETTINGS = """
    import java.time.Instant;
    public class Settings {
      private String theme;
      private Instant since;
      public String getTheme() { return theme; }
      public void setTheme(String v) { theme = v; }
      public Instant getSince() { return since; }
      public void setSince(Instant v) { since = v; }
    }
    """;

  private static final String GUIDE_MAPPERS = """
    Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class)
        .setOnce(Settings::getSince).fromService(Clock::instant);
    Updater<PlayerChanges, Player> PLAYER = apply(PlayerChanges.class).to(Player.class)
        .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
    """;

  @Test
  @DisplayName(
    "the guide's section on a nested object shows the updater that compiles and the refusals both paths give"
  )
  void guide() throws IOException {
    var root = Path.of(System.getProperty("user.dir"));
    if (!Files.isDirectory(root.resolve("docs"))) root = root.getParent();
    // The page shows each message as the mapper writes it.
    final var guide = Files.readString(root.resolve("docs/changing-an-object.md"));
    for (final var line : GUIDE_MAPPERS.lines().toList()) {
      assertTrue(guide.contains(line.strip()), () -> "the guide no longer shows: " + line.strip());
    }
    assertEquals(
      new Outcome("none", List.of(), List.of()),
      outcomeOf("PlayerMappers", "PLAYER", GUIDE_MAPPERS, PLAYER, GUIDE_SETTINGS, CHANGES)
    );
    final var byName = refusedOf(
      "PlayerMappers",
      "PLAYER",
      "Updater<PlayerChanges, Player> PLAYER = apply(PlayerChanges.class).to(Player.class);",
      PLAYER,
      GUIDE_SETTINGS,
      CHANGES
    );
    final var keyed = refusedOf(
      "PlayerMappers",
      "PLAYER",
      GUIDE_MAPPERS.replace(".to(Settings.class)", ".to(Settings.class).matching(Settings::getTheme)"),
      PLAYER,
      GUIDE_SETTINGS,
      CHANGES
    );
    final var step = """
      import java.time.Instant;
      public class Step {
        private String name;
        private Instant madeAt;
        private Step next;
        public String getName() { return name; }
        public void setName(String v) { name = v; }
        public Instant getMadeAt() { return madeAt; }
        public void setMadeAt(Instant v) { madeAt = v; }
        public Step getNext() { return next; }
        public void setNext(Step v) { next = v; }
      }
      """;
    final var trail =
      "public final class Changes {\n  public record StepChanges(String name, StepChanges next) {}\n}\n";
    final var stepWords = """
      Updater<StepChanges, Step> STEP = apply(StepChanges.class).to(Step.class)
          .setOnce(Step::getMadeAt).fromService(Clock::instant);
      """;
    for (final var line : stepWords.lines().toList()) {
      assertTrue(guide.contains(line.strip()), () -> "the guide no longer shows: " + line.strip());
    }
    assertEquals(new Outcome("none", List.of(), List.of()), outcomeOf("TrailMappers", "STEP", stepWords, step, trail));
    final var own = refusedOf(
      "TrailMappers",
      "STEP",
      "Updater<StepChanges, Step> STEP = apply(StepChanges.class).to(Step.class);",
      step,
      trail
    );
    for (final var message : List.of(byName, keyed, own)) {
      assertTrue(guide.contains(message), () -> "the guide no longer shows:\n" + message);
    }
  }

  @Test
  @DisplayName(
    "a nested object a change makes by name and that misses a property is refused, naming the updater to write"
  )
  void byNameMissesAProperty() {
    assertEquals(
      """
      Mappers.M cannot make a new Settings for settings: nothing sets its since

          SettingsChanges  has no since
          Settings.since   String

          Write  static final Updater<SettingsChanges, Settings> SETTINGS = \
      apply(SettingsChanges.class).to(Settings.class).protect(Settings::getSince)  above M; protect leaves since as \
      new Settings() makes it
          and    .set(Player::getSettings).from(PlayerChanges::settings, \
      SETTINGS)                                                                       in M
          or     \
      .setOnce(Settings::getSince).fromService(…)                                                                      \
                             in SETTINGS, in place of protect: a method of a service of yours""",
      refused(
        "Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class);",
        PLAYER,
        SETTINGS,
        CHANGES
      )
    );
  }

  @Test
  @DisplayName("the updater the refusal of a nested object proposes, declared as written, compiles and runs")
  void theDeclaredProposalWorks() {
    assertEquals(
      new Outcome("none", List.of(), List.of()),
      outcome(
        """
        static final Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class).protect(Settings::getSince);
        Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class)
          .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
        """,
        PLAYER,
        SETTINGS,
        CHANGES
      )
    );
    assertEquals(
      new Outcome("none", List.of(), List.of()),
      outcome(
        """
        static final Updater<PetChanges, Pet> PETS = apply(PetChanges.class).to(Pet.class).protect(Pet::getSince);
        Updater<KeeperChanges, Keeper> M = apply(KeeperChanges.class).to(Keeper.class).each(Keeper::getPets, PETS);
        """,
        KEEPER,
        PET,
        KEEPER_CHANGES
      )
    );
  }

  @Test
  @DisplayName("the updater the refusal proposes compiles and runs, with no note")
  void theProposalWorks() {
    for (final var word : List.of(
      ".setOnce(Settings::getSince).to(\"today\")",
      ".setOnce(Settings::getSince).to(null)",
      ".protect(Settings::getSince)"
    )) {
      final var outcome = outcome(
        "Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class)" +
          word +
          ";\n" +
          """
          Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class)
            .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
          """,
        PLAYER,
        SETTINGS,
        CHANGES
      );
      assertEquals(new Outcome("none", List.of(), List.of()), outcome, word);
    }
  }

  @Test
  @DisplayName("an updater named for a nested object gives a new one every property, also without matching")
  void aNamedUpdaterIsComplete() {
    assertEquals(
      """
      Mappers.SETTINGS cannot make a new Settings: nothing sets its since

          SettingsChanges  has no since
          Settings.since   String

          Write  .setOnce(Settings::getSince).fromService(…)  a method of a service of yours
          or     .setOnce(Settings::getSince).to(…)           a fixed value
          or     .protect(Settings::getSince)                 leaves it as new Settings() makes it""",
      refused(
        """
        Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class);
        Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class)
          .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
        """,
        PLAYER,
        SETTINGS,
        CHANGES
      )
    );
  }

  @Test
  @DisplayName("an updater with a matching named for a nested object is refused: a nested object has no key")
  void aMatchingIsRefused() {
    assertEquals(
      """
      Mappers.M cannot use Mappers.SETTINGS for settings: SETTINGS has matching(...), which finds one element of a \
      list, and Player.settings is one Settings

          .set(Player::getSettings).from(PlayerChanges::settings, Mappers.SETTINGS)

          Write  take .matching(...) out of Mappers.SETTINGS""",
      refused(
        """
        Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class)
          .matching(Settings::getTheme).setOnce(Settings::getSince).to("today");
        Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class)
          .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
        """,
        PLAYER,
        SETTINGS,
        CHANGES
      )
    );
  }

  @Test
  @DisplayName("a nested class a change cannot build keeps the refusal of one")
  void notBuildable() {
    assertEquals(
      """
      Mappers.M cannot make a new Settings for Player.settings: it has no constructor taking nothing

          Write  public Settings()  in Settings""",
      refused(
        """
        Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class)
          .setOnce(Settings::getSince).to("today");
        Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class)
          .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
        """,
        PLAYER,
        SETTINGS.replace("private String since;", "private String since;\n  public Settings(String theme) {}"),
        CHANGES
      )
    );
  }

  @Test
  @DisplayName("a setOnce with no matching draws a note unless another updater of the compilation names it")
  void onceUnmatchedIsANote() {
    final var alone = outcome(
      """
      Updater<SettingsChanges, Settings> M = apply(SettingsChanges.class).to(Settings.class)
        .setOnce(Settings::getSince).to("today");
      """,
      SETTINGS,
      CHANGES
    );
    assertEquals(
      new Outcome(
        "none",
        List.of(),
        List.of(
          """
          Mappers.M: setOnce(Settings::getSince) never runs here: setOnce is for a new Settings, and M makes none

              It makes one with matching(...), or where another chain names M.

              Write  .set(Settings::getSince).to("today")  to write the since on every change"""
        )
      ),
      alone
    );
    assertEquals(
      new Outcome("none", List.of(), List.of()),
      outcome(
        """
        Updater<SettingsChanges, Settings> M = apply(SettingsChanges.class).to(Settings.class)
          .set(Settings::getSince).to("today");
        """,
        SETTINGS,
        CHANGES
      )
    );
  }

  @Test
  @DisplayName(
    "an updater naming itself for a nested object of its own kind is refused, the processor saying it names itself"
  )
  void namingItself() {
    assertEquals(
      new Outcome(
        """
        Mappers.M cannot use the updater in set(Node::getChild).from(NodeChanges::child, …): that field is still null

            Write  that updater above M                if Mappers declares it below M
            or     that updater in a class of its own  if its class and Mappers use each other
            or     take child out of NodeChanges       if it is M itself""",
        List.of(
          """
          Mappers.M cannot use itself in set(Node::getChild).from(NodeChanges::child, …): M is still null while it is \
          made

              Write  take child out of NodeChanges  and change that object in your service"""
        ),
        List.of()
      ),
      outcome(
        """
        Updater<NodeChanges, Node> M = apply(NodeChanges.class).to(Node.class)
          .set(Node::getChild).from(NodeChanges::child, Mappers.M);
        """,
        NODE,
        "public final class Changes {\n  public record NodeChanges(String name, NodeChanges child) {}\n}\n"
      )
    );
  }

  private static final String NODE = """
    public class Node {
      private String name;
      private String made;
      private Node child;
      public String getName() { return name; }
      public void setName(String v) { name = v; }
      public String getMade() { return made; }
      public void setMade(String v) { made = v; }
      public Node getChild() { return child; }
      public void setChild(Node v) { child = v; }
    }
    """;

  @Test
  @DisplayName(
    "a class that contains itself takes the updater's own words below it: a property they give nowhere is refused," +
      " and a setOnce there is no note"
  )
  void selfContainingMissesAProperty() {
    final var changes =
      "public final class Changes {\n  public record NodeChanges(String name, NodeChanges child) {}\n}\n";
    assertEquals(
      """
      Mappers.M cannot make a new Node for child: nothing sets its made

          NodeChanges  has no made
          Node.made    String

          Write  .setOnce(Node::getMade).fromService(…)  a method of a service of yours
          or     .setOnce(Node::getMade).to(…)           a fixed value
          or     .protect(Node::getMade)                 leaves it as new Node() makes it""",
      refused("Updater<NodeChanges, Node> M = apply(NodeChanges.class).to(Node.class);", NODE, changes)
    );
    for (final var word : List.of(".setOnce(Node::getMade).to(\"today\")", ".setOnce(Node::getMade).to(null)")) {
      assertEquals(
        new Outcome("none", List.of(), List.of()),
        outcome("Updater<NodeChanges, Node> M = apply(NodeChanges.class).to(Node.class)" + word + ";", NODE, changes)
      );
    }
  }
}

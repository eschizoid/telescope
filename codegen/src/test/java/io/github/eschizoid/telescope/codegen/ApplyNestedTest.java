package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        "nest.Changes",
        """
        package nest;

        public final class Changes {
          private Changes() {}

          public record PlayerChanges(String name, SettingsChanges settings) {}
          public record SettingsChanges(String theme, Boolean sound, DisplayChanges display) {}
          public record DisplayChanges(Integer size, FontChanges font) {}
          public record FontChanges(String family) {}
          public record NodeChanges(String name, NodeChanges child) {}
          public record OwnerChanges(String label, NodeChanges root) {}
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
            .using(Clock::instant);

          Updater<DisplayChanges, Display> DISPLAY = apply(DisplayChanges.class)
            .to(Display.class)
            .setOnce(Display::getMade)
            .to("made")
            .set(Display::getFont)
            .from(DisplayChanges::font, FONT);

          Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class)
            .to(Settings.class)
            .setOnce(Settings::getSince)
            .using(Clock::instant)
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

          Updater<NodeChanges, Node> TREE = apply(NodeChanges.class).to(Node.class);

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

          public static String needs() {
            return Mappers.PLAYER.needs() + " " + Mappers.SETTINGS.needs() + " " + Mappers.DISPLAY.needs();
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
    for (final var field : List.of("FONT", "DISPLAY", "SETTINGS", "PLAYER", "DEFAULTED", "TREE", "OWNER")) {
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
      "p1 ann [dark/quiet since 2026-01-01T00:00:00Z null] | settings.sound: null was sent, and replace needs a value" +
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
      "settings.sound: null was sent, and replace needs a value here (Settings.sound is a boolean); nothing was" +
        " written | p1 ann [light/quiet since 2020-01-01T00:00:00Z (10 old serif since 2020-01-01T00:00:00Z)]",
      run("refusedInTheMiddle")
    );
  }

  @Test
  @DisplayName("the services of a nested updater are the owner's, at every depth")
  void needs() {
    assertEquals("[class java.time.Clock] [class java.time.Clock] [class java.time.Clock]", run("needs"));
  }

  @Test
  @DisplayName("an updater of a class that contains itself changes and makes it at every depth")
  void selfContaining() {
    assertEquals("o a>B>c | p x>y | same true", run("selfContaining"));
  }

  // ---------------------------------------------------------------- refusals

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
    final var sources = new ArrayList<JavaFileObject>();
    for (final var model : models) {
      final var name = model.substring(model.indexOf("class ") + 6, model.indexOf(' ', model.indexOf("class ") + 6));
      sources.add(ProcessorHarness.source("bad." + name, "package bad;\n" + model));
    }
    sources.add(
      ProcessorHarness.source(
        "bad.Mappers",
        """
          package bad;

          import static io.github.eschizoid.telescope.Telescope.apply;

          import bad.Changes.*;
          import io.github.eschizoid.telescope.conversion.Updater;

          public interface Mappers {
          """ +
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
              Mappers.M.explain();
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
    final var processed = ProcessorHarness.compileFully(List.of(new BridgeProcessor()), List.of(), array);
    final var errors = new ArrayList<String>();
    final var notes = new ArrayList<String>();
    for (final var each : processed.diagnostics()) {
      // javac indents each line of a message after the first by two spaces.
      final var text = each.getMessage(Locale.ROOT).replace("\n  ", "\n");
      if (each.getKind() == Diagnostic.Kind.ERROR) errors.add(text);
      if (each.getKind() == Diagnostic.Kind.NOTE && text.startsWith("Mappers.")) notes.add(text);
    }
    return new Outcome(ApplyColumns.run(ApplyColumns.loader(plain), "bad.Use", "run"), errors, notes);
  }

  /** The refusal of {@code mappers}, the same on both paths. */
  private static String refused(final String mappers, final String... models) {
    final var outcome = outcome(mappers, models);
    assertEquals(List.of(outcome.runtime()), outcome.errors(), "the processor refuses in the runtime path's words");
    return outcome.runtime();
  }

  @Test
  @DisplayName("a nested object a change makes by name and that misses a property is refused, naming the updater to write")
  void byNameMissesAProperty() {
    assertEquals(
      """
      Mappers.M: a new Settings gets no since
        Declare an Updater<SettingsChanges, Settings> that says where since comes from, with setOnce, and name it: \
      set(Player::getSettings).from(PlayerChanges::settings, SETTINGS)""",
      refused("Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class);", PLAYER, SETTINGS, CHANGES)
    );
  }

  @Test
  @DisplayName("the updater the refusal proposes compiles and runs, with no note")
  void theProposalWorks() {
    final var outcome = outcome(
      """
      Updater<SettingsChanges, Settings> SETTINGS = apply(SettingsChanges.class).to(Settings.class)
        .setOnce(Settings::getSince).to("today");
      Updater<PlayerChanges, Player> M = apply(PlayerChanges.class).to(Player.class)
        .set(Player::getSettings).from(PlayerChanges::settings, SETTINGS);
      """,
      PLAYER,
      SETTINGS,
      CHANGES
    );
    assertEquals(new Outcome("none", List.of(), List.of()), outcome);
  }

  @Test
  @DisplayName("an updater named for a nested object gives a new one every property, also without matching")
  void aNamedUpdaterIsComplete() {
    assertEquals(
      """
      Mappers.SETTINGS: a new Settings gets no since
        Write setOnce(Settings::getSince).using(...), or .to(null) to leave it empty, or protect(Settings::getSince) \
      to keep what new Settings() gives it""",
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
      Mappers.M: set(Player::getSettings).from(..., Mappers.SETTINGS) names Mappers.SETTINGS, which has a matching, \
      and a nested object has no key
        Take the matching out of Mappers.SETTINGS""",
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
      Mappers.M: a change builds a new Settings for Player.settings where it holds none, and Settings has no \
      constructor taking nothing
        Add a public constructor taking nothing to Settings""",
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
        List.of("Mappers.M: setOnce(Settings::getSince) runs only where another updater names this one, or beside matching")
      ),
      alone
    );
  }

  @Test
  @DisplayName("an updater naming itself for a nested object of its own kind is refused")
  void namingItself() {
    assertEquals(
      """
      Mappers.M: set(Node::getChild).from(..., ...) is handed null, as Mappers.M itself, or a field declared after \
      it, is while Mappers.M is initialised, so an updater cannot change a nested object of its own kind
        Take child out of NodeChanges, and change that object in your service""",
      refused(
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
  @DisplayName("a class that contains itself, made by name below the updater's own pair, is refused where it misses a property")
  void selfContainingMissesAProperty() {
    assertEquals(
      """
      Mappers.M: a new Node gets no made
        Declare an Updater<NodeChanges, Node> that says where made comes from, with setOnce, and name it: \
      set(Node::getChild).from(NodeChanges::child, CHILD)""",
      refused(
        """
        Updater<NodeChanges, Node> M = apply(NodeChanges.class).to(Node.class)
          .setOnce(Node::getMade).to("today");
        """,
        NODE,
        "public final class Changes {\n  public record NodeChanges(String name, NodeChanges child) {}\n}\n"
      )
    );
  }
}

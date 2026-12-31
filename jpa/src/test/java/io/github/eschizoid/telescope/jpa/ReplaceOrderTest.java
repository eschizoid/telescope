package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.apply;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.jpa.fixtures.order.Bin;
import io.github.eschizoid.telescope.jpa.fixtures.order.Edit;
import io.github.eschizoid.telescope.jpa.fixtures.order.Hook;
import io.github.eschizoid.telescope.jpa.fixtures.order.Peg;
import io.github.eschizoid.telescope.jpa.fixtures.order.Rack;
import io.github.eschizoid.telescope.jpa.fixtures.order.RackChanges;
import io.github.eschizoid.telescope.jpa.fixtures.order.RackMappers;
import io.github.eschizoid.telescope.jpa.fixtures.order.Rod;
import io.github.eschizoid.telescope.jpa.fixtures.order.Slab;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A {@code replace} puts a managed list in the order sent, in the list the entity holds, setting
 * only the places holding another element; a list already in that order is not written. Counted
 * under Hibernate for each mapping of a list of entities, on both paths.
 */
class ReplaceOrderTest {

  /** The same mappers, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Updater<Edit, Peg> PEG = apply(Edit.class).to(Peg.class).matching(Peg::getId).protect(Peg::getRack);
    static final Updater<Edit, Hook> HOOK = apply(Edit.class).to(Hook.class).matching(Hook::getId);
    static final Updater<Edit, Slab> SLAB = apply(Edit.class).to(Slab.class).matching(Slab::getId);
    static final Updater<Edit, Rod> ROD = apply(Edit.class).to(Rod.class).matching(Rod::getId);
    static final Updater<Edit, Bin> BIN = apply(Edit.class).to(Bin.class).matching(Bin::getId).protect(Bin::getRack);
    static final Updater<RackChanges, Rack> RACK = apply(RackChanges.class)
      .to(Rack.class)
      .each(Rack::getPegs, PEG)
      .each(Rack::getHooks, HOOK)
      .each(Rack::getSlabs, SLAB)
      .each(Rack::getRods, ROD)
      .each(Rack::getBins, BIN)
      .protect(Rack::getNotes);
  }

  private static SessionFactory sessions;

  @BeforeAll
  static void open() {
    final var registry = new StandardServiceRegistryBuilder()
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:replace-order;DB_CLOSE_DELAY=-1")
      .applySetting("hibernate.hbm2ddl.auto", "create-drop")
      .applySetting("hibernate.generate_statistics", "true")
      .build();
    sessions = new MetadataSources(registry)
      .addAnnotatedClass(Rack.class)
      .addAnnotatedClass(Peg.class)
      .addAnnotatedClass(Hook.class)
      .addAnnotatedClass(Slab.class)
      .addAnnotatedClass(Rod.class)
      .addAnnotatedClass(Bin.class)
      .buildMetadata()
      .buildSessionFactory();
  }

  @AfterAll
  static void close() {
    sessions.close();
  }

  private static Map<String, Updater<RackChanges, Rack>> paths() {
    final var paths = new LinkedHashMap<String, Updater<RackChanges, Rack>>();
    paths.put("generated", RackMappers.RACK);
    paths.put("runtime", Runtime.RACK);
    return paths;
  }

  /** A rack with a, b and c in each list; its id. */
  private static long seed() {
    return sessions.fromTransaction(session -> {
      final var rack = new Rack();
      final var bins = new ArrayList<Bin>();
      for (final var name : List.of("a", "b", "c")) {
        final var peg = new Peg();
        peg.setName(name);
        peg.setRack(rack);
        rack.getPegs().add(peg);
        final var hook = new Hook();
        hook.setName(name);
        rack.getHooks().add(hook);
        final var slab = new Slab();
        slab.setName(name);
        rack.getSlabs().add(slab);
        final var rod = new Rod();
        rod.setName(name);
        rack.getRods().add(rod);
        bins.add(bin(rack, name));
      }
      rack.setBins(bins);
      session.persist(rack);
      session.flush();
      return rack.getId();
    });
  }

  /**
   * Runs {@code work} on rack {@code id}, its lists loaded, in a session of its own, and answers
   * the statements the work and the flush issue.
   */
  private static long statements(final long id, final BiFunction<Session, Rack, Object> work) {
    return sessions.fromTransaction(session -> {
      final var rack = session.find(Rack.class, id);
      rack.getPegs().size();
      rack.getHooks().size();
      rack.getSlabs().size();
      rack.getRods().size();
      rack.getBins().size();
      sessions.getStatistics().clear();
      work.apply(session, rack);
      session.flush();
      return sessions.getStatistics().getPrepareStatementCount();
    });
  }

  /** What rack {@code id} holds in the list {@code read} gives, as stored. */
  private static String stored(final long id, final Function<Rack, List<?>> read) {
    return sessions.fromTransaction(session -> read.apply(session.find(Rack.class, id)).toString());
  }

  /** The list {@code read} gives, rotated to c, a, b, as edits by identifier. */
  private static List<Edit> rotated(final List<?> held) {
    return edits(held, List.of(2, 0, 1));
  }

  /** The elements of {@code held} at {@code places}, as edits by identifier. */
  private static List<Edit> edits(final List<?> held, final List<Integer> places) {
    final var edits = new ArrayList<Edit>();
    for (final var i : places) {
      final var element = held.get(i);
      edits.add(
        switch (element) {
          case Peg peg -> new Edit(peg.getId(), peg.getName());
          case Hook hook -> new Edit(hook.getId(), hook.getName());
          case Slab slab -> new Edit(slab.getId(), slab.getName());
          case Rod rod -> new Edit(rod.getId(), rod.getName());
          case Bin bin -> new Edit(bin.getId(), bin.getName());
          default -> throw new IllegalStateException(String.valueOf(element));
        }
      );
    }
    return edits;
  }

  /** Where the element of identifier {@code id} stands in {@code list}. */
  private static int position(final List<?> list, final Long id) {
    for (var i = 0; i < list.size(); i++) {
      final var at = switch (list.get(i)) {
        case Peg peg -> peg.getId();
        case Hook hook -> hook.getId();
        case Slab slab -> slab.getId();
        case Rod rod -> rod.getId();
        case Bin bin -> bin.getId();
        default -> null;
      };
      if (id.equals(at)) return i;
    }
    return -1;
  }

  /** The bins, read through a view a new instance of which each read gives. */
  private static final Function<Rack, List<?>> BINS = Rack::getBins;

  /** A bin of {@code rack} named {@code name}. */
  private static Bin bin(final Rack rack, final String name) {
    final var bin = new Bin();
    bin.setName(name);
    bin.setRack(rack);
    return bin;
  }

  /**
   * The change sending every list of {@code rack} as it holds it, a replace leaving no element that
   * was not sent, but the one {@code read} gives, sent as {@code edits}.
   */
  private static RackChanges change(final Rack rack, final Function<Rack, List<?>> read, final List<Edit> edits) {
    final List<Integer> all = List.of(0, 1, 2);
    return new RackChanges(
      read.apply(rack) == rack.getPegs() ? edits : edits(rack.getPegs(), all),
      read.apply(rack) == rack.getHooks() ? edits : edits(rack.getHooks(), all),
      read.apply(rack) == rack.getSlabs() ? edits : edits(rack.getSlabs(), all),
      read.apply(rack) == rack.getRods() ? edits : edits(rack.getRods(), all),
      read == BINS ? edits : edits(rack.getBins(), all)
    );
  }

  /**
   * On each path: the rack's list rotated to c, a, b by a replace, as held and as stored, and the
   * statements of that replace and of a second one sending the list in the order it is loaded in.
   */
  private static String reorder(final Function<Rack, List<?>> read) {
    final var out = new StringBuilder();
    for (final var path : paths().entrySet()) {
      final var id = seed();
      final List<List<Edit>> sent = new ArrayList<>();
      final List<String> held = new ArrayList<>();
      final var first = statements(id, (session, rack) -> {
        final var list = read.apply(rack);
        sent.add(rotated(list));
        path.getValue().replace(rack, change(rack, read, sent.getFirst()));
        assertSame(list, read.apply(rack), path.getKey() + ": the managed list keeps its identity");
        held.add(list.toString());
        return null;
      });
      final var again = statements(id, (session, rack) -> {
        final var list = read.apply(rack);
        final var inOrder = new ArrayList<>(sent.getFirst());
        inOrder.sort((a, b) -> Integer.compare(position(list, a.id()), position(list, b.id())));
        return path.getValue().replace(rack, change(rack, read, inOrder));
      });
      out
        .append(path.getKey())
        .append(" held ")
        .append(held.getFirst())
        .append(" stored ")
        .append(stored(id, read))
        .append(' ')
        .append(first)
        .append('/')
        .append(again)
        .append(' ');
    }
    return out.toString().trim();
  }

  @Test
  @DisplayName("a list owned through mappedBy takes the order sent, and is written once only where its order moves")
  void ownedByTheElement() {
    assertEquals(
      "generated held [c, a, b] stored [a, b, c] 0/0 runtime held [c, a, b] stored [a, b, c] 0/0",
      reorder(Rack::getPegs)
    );
  }

  @Test
  @DisplayName("a list held in a join table takes the order sent, and is not written again when it is in order")
  void heldInAJoinTable() {
    assertEquals(
      "generated held [c, a, b] stored [c, a, b] 5/0 runtime held [c, a, b] stored [c, a, b] 5/0",
      reorder(Rack::getHooks)
    );
  }

  @Test
  @DisplayName("a list of an entity handed out as a view keeps the order it has, never replaced only to reorder it")
  void handedOutAsAView() {
    final var out = new StringBuilder();
    for (final var path : paths().entrySet()) {
      final var id = seed();
      final var first = statements(id, (session, rack) -> {
        path.getValue().replace(rack, change(rack, BINS, rotated(rack.getBins())));
        return null;
      });
      out.append(path.getKey()).append(" stored ").append(stored(id, BINS)).append(' ').append(first).append(' ');
    }
    assertEquals("generated stored [a, b, c] 0 runtime stored [a, b, c] 0", out.toString().trim());
  }

  @Test
  @DisplayName(
    "taking an element out of a list of an entity handed out as a view, with no remover, is refused before anything is written"
  )
  void takenOutOfAViewWithNoRemover() {
    final var out = new StringBuilder();
    for (final var path : paths().entrySet()) {
      final var id = seed();
      String refusal;
      try {
        statements(id, (session, rack) -> {
          path.getValue().replace(rack, change(rack, BINS, edits(rack.getBins(), List.of(0, 1))));
          return null;
        });
        refusal = "written";
      } catch (final IllegalStateException refused) {
        // Without the class file a chain is named by its two classes, not by its field.
        final var said = refused.getMessage();
        refusal = said.substring(said.indexOf(" cannot ") + 1);
      }
      out.append(path.getKey()).append(": ").append(refusal).append(" | stored ").append(stored(id, BINS)).append('\n');
    }
    final var refusal =
      "cannot take out a Bin in Rack.bins: the persistence provider tracks it, and it has no removeBin; nothing was" +
      " written\n\n  WRITE  public void removeBin(Bin bin)\n         in its owner | stored [a, b, c]";
    assertEquals("generated: " + refusal + "\nruntime: " + refusal + "\n", out.toString());
  }

  @Test
  @DisplayName(
    "a list in a join table with an order column keeps the order it has, which Hibernate cannot change where it is"
  )
  void inAJoinTableWithAnOrderColumn() {
    assertEquals(
      "generated held [a, b, c] stored [a, b, c] 0/0 runtime held [a, b, c] stored [a, b, c] 0/0",
      reorder(Rack::getRods)
    );
  }

  @Test
  @DisplayName("a list with an order column takes the order sent, and is not written again when it is in order")
  void withAnOrderColumn() {
    assertEquals(
      "generated held [c, a, b] stored [c, a, b] 7/0 runtime held [c, a, b] stored [c, a, b] 7/0",
      reorder(Rack::getSlabs)
    );
  }
}

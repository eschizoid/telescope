package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.Edit.over;
import static io.github.eschizoid.telescope.Telescope.traverse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.Telescope.Accessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code Telescope.traverse(A::items, ...)} builds the path {@code of(A.class).each(A::items)}
 * followed by a step per accessor builds: an {@code each} for an accessor holding an {@link
 * Iterable}, a {@code field} for any other, with the same reads and writes, the same {@code
 * explain()} nodes and the same hops {@code Telescope.all} fuses by.
 */
class TraverseTest {

  public record User(String email, Optional<String> nickname, Map<String, Integer> scores) {}

  public record Line(String text) {}

  public record Address(String city, List<Line> lines) {}

  public record Team(String name, List<User> users, Address address) {}

  public record Dept(String name, List<Team> teams) {}

  public record Company(List<Dept> depts) {}

  private static final User ANN = new User(" ANN@X.IO ", Optional.of("annie"), Map.of("a", 1));
  private static final User BOB = new User("BOB@X.IO", Optional.empty(), Map.of());
  private static final Team CORE = new Team(
    " core ",
    List.of(ANN, BOB),
    new Address("Paris", List.of(new Line("1 rue")))
  );
  private static final Team OPS = new Team(
    "ops",
    List.of(BOB),
    new Address("Oslo", List.of(new Line("2 gate"), new Line("box 9")))
  );
  private static final Dept ENG = new Dept("eng", List.of(CORE, OPS));
  private static final Company COMPANY = new Company(List.of(ENG, new Dept("sales", List.of(OPS))));

  /** The fusion identity of each hop, in order. */
  private static List<Object> hopKeys(final Telescope<?, ?> path) {
    final var keys = new ArrayList<Object>();
    for (final var hop : path.hops) keys.add(hop.key());
    return keys;
  }

  /**
   * The single pass Telescope.all runs for {@code edits}, or null when it folds them in sequence.
   */
  @SafeVarargs
  @SuppressWarnings("varargs")
  private static <S> Function<S, S> fused(final Edit<S>... edits) {
    return Fusion.fuse(edits);
  }

  /** Holds {@code shorthand} to be the path {@code chain} is, member by member. */
  private static void assertSamePath(final Telescope<?, ?> chain, final Telescope<?, ?> shorthand) {
    assertEquals(chain.explain(), shorthand.explain());
    assertEquals(hopKeys(chain), hopKeys(shorthand));
    assertEquals(chain.firstHopName, shorthand.firstHopName);
    assertSame(chain.rootClass, shorthand.rootClass);
    assertSame(chain.fieldOptics, shorthand.fieldOptics);
    assertEquals(chain.pathName(), shorthand.pathName());
  }

  @Nested
  @DisplayName("traverse(...) is the each-then-step chain it stands for")
  class SameChain {

    @Test
    @DisplayName("two accessors step into the first and through the second, reading and writing as the chain does")
    void twoAccessors() {
      final var chain = Telescope.of(Team.class).each(Team::users).field(User::email);
      final Telescope<Team, String> shorthand = traverse(Team::users, User::email);
      assertSamePath(chain, shorthand);
      assertEquals(chain.toList(CORE), shorthand.toList(CORE));
      assertEquals(chain.update(CORE, String::strip), shorthand.update(CORE, String::strip));
      assertEquals("ANN@X.IO", shorthand.update(CORE, String::strip).users().getFirst().email());
    }

    @Test
    @DisplayName("an accessor after the first that holds an Iterable is stepped into")
    void laterIterablesAreSteppedInto() {
      final var chain = Telescope.of(Company.class).each(Company::depts).each(Dept::teams).each(Team::users);
      final var shorthand = traverse(Company::depts, Dept::teams, Team::users);
      assertSamePath(chain, shorthand);
      final Telescope<Company, User> typed = shorthand;
      assertEquals(4, typed.count(COMPANY));
    }

    @Test
    @DisplayName("field and each steps mix in any order, up to five accessors")
    void mixedSteps() {
      final var three = Telescope.of(Dept.class).each(Dept::teams).field(Team::address).each(Address::lines);
      final Telescope<Dept, Line> shortThree = traverse(Dept::teams, Team::address, Address::lines);
      assertSamePath(three, shortThree);
      assertEquals(3, shortThree.count(ENG));
      final var five = Telescope.of(Company.class)
        .each(Company::depts)
        .each(Dept::teams)
        .field(Team::address)
        .each(Address::lines)
        .field(Line::text);
      final Telescope<Company, String> shortFive = traverse(
        Company::depts,
        Dept::teams,
        Team::address,
        Address::lines,
        Line::text
      );
      assertSamePath(five, shortFive);
      assertEquals(five.update(COMPANY, String::toUpperCase), shortFive.update(COMPANY, String::toUpperCase));
      final var fourDeep = Telescope.of(Company.class)
        .each(Company::depts)
        .each(Dept::teams)
        .each(Team::users)
        .field(User::email);
      final Telescope<Company, String> shortFourDeep = traverse(Company::depts, Dept::teams, Team::users, User::email);
      assertSamePath(fourDeep, shortFourDeep);
      assertEquals(fourDeep.update(COMPANY, String::toLowerCase), shortFourDeep.update(COMPANY, String::toLowerCase));
    }

    @Test
    @DisplayName("an Optional or a Map after the first is stepped through, its value the focus")
    void optionalAndMapAreStepsThrough() {
      final Telescope<Team, Optional<String>> nicknames = traverse(Team::users, User::nickname);
      assertSamePath(Telescope.of(Team.class).each(Team::users).field(User::nickname), nicknames);
      assertEquals(List.of(Optional.of("annie"), Optional.empty()), nicknames.toList(CORE));
      final Telescope<Team, Map<String, Integer>> scores = traverse(Team::users, User::scores);
      assertSamePath(Telescope.of(Team.class).each(Team::users).field(User::scores), scores);
    }

    @Test
    @DisplayName("navigation continues after a traverse as it does after the chain")
    void navigationContinues() {
      final var chain = Telescope.of(Company.class).each(Company::depts).each(Dept::teams).field(Team::name);
      final var shorthand = traverse(Company::depts, Dept::teams).field(Team::name);
      assertSamePath(chain, shorthand);
    }

    @Test
    @DisplayName("a bean root starts at ofBean, as the chain a bean path is written with does")
    void aBeanRootStartsAtOfBean() {
      final var chain = Telescope.ofBean(TraverseRoster.class).each(TraverseRoster::getTeams).field(Team::name);
      final Telescope<TraverseRoster, String> shorthand = traverse(TraverseRoster::getTeams, Team::name);
      assertSamePath(chain, shorthand);
      final var roster = new TraverseRoster();
      roster.setTeams(List.of(CORE, OPS));
      assertEquals(
        List.of("core", "ops"),
        shorthand.update(roster, String::strip).getTeams().stream().map(Team::name).toList()
      );
    }
  }

  @Nested
  @DisplayName("Telescope.all fuses edits through traverse(...) as it fuses the long form")
  class Fuses {

    @Test
    @DisplayName("short forms fuse with each other and with long forms, recording the same hops")
    void withEachOtherAndTheLongForm() {
      final Edit<Company> emails = over(traverse(Company::depts, Dept::teams, Team::users, User::email), String::strip);
      final Edit<Company> teamNames = over(traverse(Company::depts, Dept::teams, Team::name), String::strip);
      final Edit<Company> longTeamNames = over(
        Telescope.of(Company.class).each(Company::depts).each(Dept::teams).field(Team::name),
        String::strip
      );
      final Edit<Company> deptNames = over(traverse(Company::depts, Dept::name), String::toUpperCase);
      assertEquals(hopKeys(((EditImpl<?, ?>) longTeamNames).path()), hopKeys(((EditImpl<?, ?>) teamNames).path()));
      assertNotNull(fused(emails, teamNames, deptNames));
      assertNotNull(fused(emails, longTeamNames, deptNames));
      final var sequential = deptNames.apply(teamNames.apply(emails.apply(COMPANY)));
      assertEquals(sequential, Telescope.all(emails, teamNames, deptNames).apply(COMPANY));
      assertEquals(sequential, Telescope.all(emails, longTeamNames, deptNames).apply(COMPANY));
      assertEquals(
        "core",
        Telescope.all(emails, teamNames).apply(COMPANY).depts().getFirst().teams().getFirst().name()
      );
    }
  }

  /** An accessor that is a class of its own, not a method reference. */
  private static final class UsersOf implements Accessor<Team, List<User>> {

    private static final long serialVersionUID = 1L;

    @Override
    public List<User> apply(final Team team) {
      return team.users();
    }
  }

  @Nested
  @DisplayName("a traverse whose start cannot be read is refused by name")
  class Refusals {

    @Test
    @DisplayName("a lambda as the first accessor")
    void aLambda() {
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        traverse((final Team t) -> t.users(), User::email)
      );
      assertTrue(
        refused.getMessage().startsWith("Telescope.traverse(...) starts at the class its first accessor is applied to"),
        refused::getMessage
      );
      assertTrue(refused.getMessage().contains("not a lambda"), refused::getMessage);
    }

    @Test
    @DisplayName("a class implementing Accessor as the first accessor")
    void anAccessorClass() {
      final var refused = assertThrows(IllegalArgumentException.class, () -> traverse(new UsersOf(), User::email));
      assertTrue(refused.getMessage().contains("must be a method reference"), refused::getMessage);
    }

    @Test
    @DisplayName("a first accessor applied to an array, which names no class to start at")
    void anArrayReceiver() {
      final Accessor<String[], List<String>> asList = Arrays::asList;
      final var refused = assertThrows(IllegalArgumentException.class, () -> traverse(asList, String::strip));
      assertEquals(
        "Telescope.traverse(...) starts at the class its first accessor is applied to, and java.util.Arrays::asList" +
          " is applied to a primitive or an array; start the path at a class with properties",
        refused.getMessage()
      );
    }

    @Test
    @DisplayName("a null accessor, named by its position")
    void aNullAccessor() {
      final var first = assertThrows(NullPointerException.class, () ->
        traverse((Accessor<Team, List<User>>) null, User::email)
      );
      assertEquals("Telescope.traverse(...): accessor 1 is null", first.getMessage());
      final var third = assertThrows(NullPointerException.class, () ->
        traverse(Dept::teams, Team::address, (Accessor<Address, String>) null)
      );
      assertEquals("Telescope.traverse(...): accessor 3 is null", third.getMessage());
    }

    @Test
    @DisplayName("a lambda after the first accessor is refused as field(...) refuses it")
    void aLaterLambda() {
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        traverse(Team::users, (final User u) -> u.email())
      );
      final var chain = assertThrows(IllegalArgumentException.class, () ->
        Telescope.of(Team.class)
          .each(Team::users)
          .field((final User u) -> u.email())
      );
      // The synthetic method each lambda compiles to is named after its own position in the class.
      assertEquals(chain.getMessage().replaceAll("Got: .*", ""), refused.getMessage().replaceAll("Got: .*", ""));
    }
  }
}

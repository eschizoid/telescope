package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.Edit.over;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.internal.optics.Iso;
import io.github.eschizoid.telescope.internal.optics.Lens;
import io.github.eschizoid.telescope.introspection.OpticNode;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("Steps whose functions the caller writes: as(there, back) and field(getter, setter)")
class FieldAndAsStepsTest {

  record Email(String value) {}

  record User(String name, Email email, Optional<Email> backup) {}

  record Account(String name) {
    Account renamed(final String name) {
      return new Account(name);
    }
  }

  record Company(List<User> users, Account account) {}

  static final class Box {

    private String name;

    Box(final String name) {
      this.name = name;
    }

    String getName() {
      return name;
    }

    void setName(final String name) {
      this.name = name;
    }
  }

  record Shelf(List<Box> boxes) {}

  static final User ALICE = new User("a", new Email("A@X.COM"), Optional.of(new Email("B@X.COM")));
  static final User BOB = new User("b", new Email("C@X.COM"), Optional.empty());
  static final Company COMPANY = new Company(List.of(ALICE, BOB), new Account("  acme  "));

  static final Telescope<Email, String> TEXT = Telescope.of(Email.class).as(Email::value, Email::new);
  static final Telescope<Account, String> NAME = Telescope.of(Account.class).field(Account::name, Account::renamed);

  @Nested
  @DisplayName("as(there, back)")
  class As {

    @Test
    @DisplayName("on a root it reads through there and writes back through back")
    void onARoot() {
      final var email = new Email("A@X.COM");
      assertEquals("A@X.COM", TEXT.read(email));
      assertEquals(Optional.of("A@X.COM"), TEXT.find(email));
      assertEquals(List.of("A@X.COM"), TEXT.toList(email));
      assertEquals(1, TEXT.count(email));
      assertTrue(TEXT.exists(email));
      assertEquals(new Email("z"), TEXT.set(email, "z"));
      assertEquals(new Email("a@x.com"), TEXT.update(email, String::toLowerCase));
    }

    @Test
    @DisplayName("on a root the path is the conversion itself, with nothing composed around it")
    void onARootNothingIsComposed() {
      assertInstanceOf(Iso.class, TEXT.optic);
    }

    @Test
    @DisplayName("after each and field it converts every element it reaches")
    void afterEachAndField() {
      final var emails = Telescope.of(Company.class)
        .each(Company::users)
        .field(User::email)
        .as(Email::value, Email::new);
      assertEquals(List.of("A@X.COM", "C@X.COM"), emails.toList(COMPANY));
      assertEquals(2, emails.count(COMPANY));
      final var lowered = emails.update(COMPANY, String::toLowerCase);
      assertEquals(new Email("a@x.com"), lowered.users().get(0).email());
      assertEquals(new Email("c@x.com"), lowered.users().get(1).email());
    }

    @Test
    @DisplayName("after whenPresent it converts only a present value")
    void afterWhenPresent() {
      final var backups = Telescope.of(Company.class)
        .each(Company::users)
        .whenPresent(User::backup)
        .as(Email::value, Email::new);
      assertEquals(List.of("B@X.COM"), backups.toList(COMPANY));
      final var lowered = backups.update(COMPANY, String::toLowerCase);
      assertEquals(Optional.of(new Email("b@x.com")), lowered.users().get(0).backup());
      assertEquals(Optional.empty(), lowered.users().get(1).backup());
    }

    @Test
    @DisplayName("a path holding it composes after another through then")
    void throughThen() {
      final var text = Telescope.of(User.class).field(User::email).then(TEXT);
      assertEquals("A@X.COM", text.read(ALICE));
      assertEquals(new Email("a@x.com"), text.update(ALICE, String::toLowerCase).email());
    }

    @Test
    @DisplayName("explain and trace show the steps before it and leave the conversion out")
    void introspection() {
      final var text = Telescope.of(User.class).field(User::email).as(Email::value, Email::new);
      assertEquals(List.of(new OpticNode.Focus("email")), text.explain().nodes());
      assertEquals("email → Email[value=A@X.COM]", text.trace(ALICE).roots().getFirst().label());
      assertTrue(TEXT.explain().isEmpty());
      assertEquals("\"A@X.COM\"", TEXT.trace(new Email("A@X.COM")).roots().getFirst().label());
    }

    @Test
    @DisplayName("a null source has no value to read, and its conversion is handed null on a write")
    void nullSource() {
      assertThrows(NoSuchElementException.class, () -> TEXT.read(null));
      assertEquals(Optional.empty(), TEXT.find(null));
      assertThrows(NullPointerException.class, () -> TEXT.update((Email) null, String::trim));
    }

    @Test
    @DisplayName("Telescope.all applies an edit through it in sequence, with the same result")
    void inAll() {
      final var emails = Telescope.of(Company.class)
        .each(Company::users)
        .field(User::email)
        .as(Email::value, Email::new);
      assertEquals(Fusion.Hop.Kind.OPAQUE, emails.hops.getLast().kind());
      final var name = Telescope.of(Company.class).field(Company::account).field(Account::name);
      final var both = Telescope.all(over(emails, String::toLowerCase), over(name, String::trim));
      assertEquals(name.update(emails.update(COMPANY, String::toLowerCase), String::trim), both.apply(COMPANY));
    }

    @Test
    @DisplayName("it keeps the path's root class and starts no first step of its own")
    void rootAndFirstStep() {
      assertSame(Email.class, TEXT.rootClass);
      assertNull(TEXT.firstHopName);
      assertEquals(
        "email",
        Telescope.of(User.class)
          .as(u -> u, u -> u)
          .field(User::email)
          .firstHopName
      );
    }
  }

  @Nested
  @DisplayName("field(getter, setter)")
  class Field {

    @Test
    @DisplayName("on a root it reads through the getter and writes through the setter")
    void onARoot() {
      final var account = COMPANY.account();
      assertEquals("  acme  ", NAME.read(account));
      assertEquals(Optional.of("  acme  "), NAME.find(account));
      assertEquals(List.of("  acme  "), NAME.toList(account));
      assertEquals(1, NAME.count(account));
      assertEquals(new Account("z"), NAME.set(account, "z"));
      assertEquals(new Account("acme"), NAME.update(account, String::trim));
    }

    @Test
    @DisplayName("on a root the path is the getter and setter pair itself, with nothing composed around it")
    void onARootNothingIsComposed() {
      assertInstanceOf(Lens.class, NAME.optic);
    }

    @Test
    @DisplayName("after field it writes the value back through each owner")
    void afterField() {
      final var name = Telescope.of(Company.class).field(Company::account).field(Account::name, Account::renamed);
      assertEquals("  acme  ", name.read(COMPANY));
      assertEquals(new Account("acme"), name.update(COMPANY, String::trim).account());
      assertEquals(List.of(new OpticNode.Focus("account")), name.explain().nodes());
      assertEquals("account", name.firstHopName);
    }

    @Test
    @DisplayName("after each it writes every element")
    void afterEach() {
      final var names = Telescope.of(Company.class)
        .each(Company::users)
        .field(User::name, (u, n) -> new User(n, u.email(), u.backup()));
      assertEquals(List.of("a", "b"), names.toList(COMPANY));
      assertEquals(List.of("A", "B"), names.toList(names.update(COMPANY, String::toUpperCase)));
    }

    @Test
    @DisplayName("as a first step it names the getter's method, as field(getter) does")
    void firstStepName() {
      assertEquals("name", NAME.firstHopName);
      assertSame(Account.class, NAME.rootClass);
      assertThrows(NoSuchElementException.class, () -> NAME.read(null));
    }

    @Test
    @DisplayName("a lambda getter is refused, and one held in a Function is taken with no name")
    void lambdaGetter() {
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        Telescope.of(Account.class).field(a -> a.name(), Account::renamed)
      );
      assertTrue(refused.getMessage().contains("not a lambda"), refused.getMessage());
      final Function<Account, String> getter = a -> a.name();
      final BiFunction<Account, String, Account> setter = Account::renamed;
      final var taken = Telescope.of(Account.class).field(getter, setter);
      assertNull(taken.firstHopName);
      assertEquals(new Account("acme"), taken.update(COMPANY.account(), String::trim));
    }

    @Test
    @DisplayName("Telescope.all applies an edit through it in sequence, with the same result")
    void inAll() {
      final var name = Telescope.of(Company.class).field(Company::account).field(Account::name, Account::renamed);
      assertEquals(Fusion.Hop.Kind.OPAQUE, name.hops.getLast().kind());
      final var users = Telescope.of(Company.class).each(Company::users).field(User::name);
      final var both = Telescope.all(over(name, String::trim), over(users, String::toUpperCase));
      assertEquals(users.update(name.update(COMPANY, String::trim), String::toUpperCase), both.apply(COMPANY));
    }

    @Test
    @DisplayName("a setter that writes in place and returns its argument changes the object passed in")
    void inPlaceSetter() {
      final var original = new Box("  x  ");
      final var shelf = new Shelf(List.of(original));
      final var path = Telescope.of(Shelf.class)
        .each(Shelf::boxes)
        .field(Box::getName, (final Box b, final String n) -> {
          b.setName(n);
          return b;
        });
      final var updated = path.update(shelf, String::trim);
      assertNotSame(shelf, updated);
      assertSame(original, updated.boxes().getFirst());
      assertEquals("x", original.getName());
      assertFalse(shelf.boxes().getFirst().getName().isBlank());
    }
  }
}

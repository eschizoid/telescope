package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.Edit.over;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.eschizoid.telescope.PathShorthandTest.Address;
import io.github.eschizoid.telescope.PathShorthandTest.Customer;
import io.github.eschizoid.telescope.PathShorthandTest.Overloaded;
import io.github.eschizoid.telescope.Telescope.Accessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@code Edit.over(Owner::property, fn)} is the edit {@code
 * over(Telescope.of(Owner.class).field(Owner::property), fn)} builds: the same path, rooted where
 * {@code Telescope.path(...)} roots one, and the same hop {@code Telescope.all} fuses by.
 */
class OverAccessorTest {

  private static final Customer CUSTOMER = new Customer(new Address("Paris", 75), "  ANN@X.IO ");

  /** The path an edit runs. */
  private static Telescope<?, ?> pathOf(final Edit<?> edit) {
    return assertInstanceOf(EditImpl.class, edit).path();
  }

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

  /** Holds the path {@code shorthand} runs to be {@code chain}, member by member. */
  private static void assertSamePath(final Telescope<?, ?> chain, final Telescope<?, ?> shorthand) {
    assertEquals(chain.explain(), shorthand.explain());
    assertEquals(hopKeys(chain), hopKeys(shorthand));
    assertEquals(chain.firstHopName, shorthand.firstHopName);
    assertSame(chain.rootClass, shorthand.rootClass);
    assertSame(chain.fieldOptics, shorthand.fieldOptics);
  }

  @Nested
  @DisplayName("over(accessor, fn) is the edit over the field path it stands for")
  class SamePath {

    @Test
    @DisplayName("on a record it runs the path of(Owner.class).field(Owner::property) and gives its result")
    void onARecord() {
      final var chain = Telescope.of(Customer.class).field(Customer::email);
      final Edit<Customer> shorthand = over(Customer::email, String::strip);
      assertSamePath(chain, pathOf(shorthand));
      assertEquals(over(chain, String::strip).apply(CUSTOMER), shorthand.apply(CUSTOMER));
      assertEquals("ANN@X.IO", shorthand.apply(CUSTOMER).email());
    }

    @Test
    @DisplayName("on a bean it starts at ofBean, at the class the accessor is applied to where it is written")
    void onABean() {
      final var chain = Telescope.ofBean(PathSub.class).field(PathSub::getCustomer);
      final Edit<PathSub> shorthand = over(PathSub::getCustomer, c -> new Customer(c.address(), "b@y"));
      assertSamePath(chain, pathOf(shorthand));
      assertSame(PathSub.class, pathOf(shorthand).rootClass);
      final var sub = new PathSub();
      sub.setNote("kept");
      sub.setCustomer(CUSTOMER);
      final var edited = assertInstanceOf(PathSub.class, shorthand.apply(sub));
      assertEquals("b@y", edited.getCustomer().email());
      assertEquals("kept", edited.getNote());
    }

    @Test
    @DisplayName("an overloaded getter starts at the class a typed variable names")
    void anOverloadedGetter() {
      final Edit<Overloaded> edit = over(Overloaded::getCustomer, Function.identity());
      assertSame(Overloaded.class, pathOf(edit).rootClass);
    }
  }

  @Nested
  @DisplayName("Telescope.all fuses over(accessor, fn) as it fuses the long form")
  class Fuses {

    @Test
    @DisplayName("two short forms, and a short form beside a long one, fold into one pass with the same result")
    void withEachOtherAndTheLongForm() {
      final Edit<Customer> email = over(Customer::email, String::strip);
      final Edit<Customer> address = over(Customer::address, a -> new Address(a.city().toUpperCase(), a.zip()));
      final Edit<Customer> longAddress = over(Telescope.of(Customer.class).field(Customer::address), a ->
        new Address(a.city().toUpperCase(), a.zip())
      );
      assertEquals(hopKeys(pathOf(longAddress)), hopKeys(pathOf(address)));
      assertNotNull(fused(email, address));
      assertNotNull(fused(email, longAddress));
      final var expected = new Customer(new Address("PARIS", 75), "ANN@X.IO");
      assertEquals(expected, Telescope.all(email, address).apply(CUSTOMER));
      assertEquals(expected, Telescope.all(email, longAddress).apply(CUSTOMER));
    }

    @Test
    @DisplayName("an edit of the same property through both forms composes in edit order")
    void onTheSameProperty() {
      final Edit<Customer> strip = over(Customer::email, String::strip);
      final Edit<Customer> lower = over(Telescope.of(Customer.class).field(Customer::email), String::toLowerCase);
      assertNotNull(fused(strip, lower));
      assertEquals("ann@x.io", Telescope.all(strip, lower).apply(CUSTOMER).email());
    }
  }

  /** An accessor that is a class of its own, not a method reference. */
  private static final class EmailOf implements Accessor<Customer, String> {

    private static final long serialVersionUID = 1L;

    @Override
    public String apply(final Customer customer) {
      return customer.email();
    }
  }

  @Nested
  @DisplayName("an accessor over(...) cannot read is refused")
  class Refusals {

    @Test
    @DisplayName("a lambda, in the words field(...) refuses it with")
    void aLambda() {
      final var refused = assertThrows(IllegalArgumentException.class, () ->
        over((final Customer c) -> c.email(), String::strip)
      );
      final var field = assertThrows(IllegalArgumentException.class, () ->
        Telescope.of(Customer.class).field((final Customer c) -> c.email())
      );
      // The synthetic method each lambda compiles to is named after its own position in the class.
      assertEquals(field.getMessage().replaceAll("Got: .*", ""), refused.getMessage().replaceAll("Got: .*", ""));
    }

    @Test
    @DisplayName("a class implementing Accessor, in the words field(...) refuses it with")
    void anAccessorClass() {
      final var refused = assertThrows(IllegalArgumentException.class, () -> over(new EmailOf(), String::strip));
      final var field = assertThrows(IllegalArgumentException.class, () ->
        Telescope.of(Customer.class).field(new EmailOf())
      );
      assertEquals(field.getMessage(), refused.getMessage());
    }

    @Test
    @DisplayName("a method reference applied to an array, which names no class to start at")
    void anArrayReceiver() {
      final Accessor<String[], String> joined = Arrays::toString;
      final var refused = assertThrows(IllegalArgumentException.class, () -> over(joined, String::strip));
      assertEquals(
        "Edit.over(...) edits a property of the class its accessor is applied to, and java.util.Arrays::toString" +
          " is applied to a primitive or an array; name a property of a class",
        refused.getMessage()
      );
    }

    @Test
    @DisplayName("a null accessor, by name")
    void aNullAccessor() {
      final var refused = assertThrows(NullPointerException.class, () ->
        over((Accessor<Customer, String>) null, String::strip)
      );
      assertEquals("Edit.over(...): accessor is null", refused.getMessage());
    }
  }
}

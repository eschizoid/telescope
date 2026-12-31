package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.internal.Beans;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a persistence mapping fills, decided once for {@code map(...).to(...)} and {@code
 * apply(...).to(...)}: a generated property and a back-reference need no word, and a reference to
 * another entity is written from its identifier or a value carrying it.
 */
class EntityFactsTest {

  private static final ReflectionProps PROPS = new ReflectionProps();

  /** The persistence mapping of the beans below, as telescope-jpa would answer it. */
  private static final EntityFacts<Type> FACTS = new EntityFacts<>() {
    @Override
    public boolean generated(final Type owner, final String property) {
      return (
        (owner == Shop.class && Set.of("id", "version").contains(property)) ||
        (owner == Item.class && property.equals("id"))
      );
    }

    @Override
    public Reference<Type> reference(final Type owner, final String property) {
      return owner == Shop.class && property.equals("customer")
        ? new Reference<>(Customer.class, "id", Long.class)
        : null;
    }

    @Override
    public String mappedBy(final Type owner, final String collection) {
      return owner == Shop.class && collection.equals("items") ? "shop" : null;
    }
  };

  private static final ChainRules<Type> RULES = new ChainRules<>(PROPS).withEntities(FACTS);

  /** A customer, whom a shop refers to by identifier. */
  public static final class Customer {

    private Long id;

    public Long getId() {
      return id;
    }

    public void setId(final Long id) {
      this.id = id;
    }
  }

  /** A shop with a generated identifier, a version, a customer and items pointing back at it. */
  public static final class Shop {

    private Long id;
    private Long version;
    private Customer customer;
    private List<Item> items = new ArrayList<>();

    public Long getId() {
      return id;
    }

    public void setId(final Long id) {
      this.id = id;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(final Long version) {
      this.version = version;
    }

    public Customer getCustomer() {
      return customer;
    }

    public void setCustomer(final Customer customer) {
      this.customer = customer;
    }

    public List<Item> getItems() {
      return items;
    }

    public void setItems(final List<Item> items) {
      this.items = items;
    }
  }

  /** An item of a shop, with a generated identifier, pointing back at its shop. */
  public static final class Item {

    private Long id;
    private String sku;
    private Shop shop;

    public Long getId() {
      return id;
    }

    public void setId(final Long id) {
      this.id = id;
    }

    public String getSku() {
      return sku;
    }

    public void setSku(final String sku) {
      this.sku = sku;
    }

    public Shop getShop() {
      return shop;
    }

    public void setShop(final Shop shop) {
      this.shop = shop;
    }
  }

  record NewItem(String sku) {}

  record NewShop(Long customer, List<NewItem> items) {}

  record CustomerRef(Long id, String name) {}

  record ShopByRef(CustomerRef customer, List<NewItem> items) {}

  record ShopByName(String customer, List<NewItem> items) {}

  private static ChainRules.Checked<Type> check(final ChainRules<Type> rules, final Class<?> source) {
    return check(rules, source, Shop.class);
  }

  private static ChainRules.Checked<Type> check(
    final ChainRules<Type> rules,
    final Class<?> source,
    final Class<?> target
  ) {
    return rules.check("Mappers.SHOP", source, target, List.of(), (owner, property) ->
      Beans.noWriteMember((Class<?>) owner, property)
    );
  }

  @Test
  @DisplayName("a generated identifier, a version and a back-reference need no word, at every depth")
  void filledByThePersistenceMapping() {
    assertNull(check(RULES, NewShop.class).refusal());
    assertNull(check(RULES, NewItem.class, Item.class).refusal());
    assertEquals(
      "Mappers.SHOP cannot fill id: NewItem has no id\n" +
        "\n" +
        "  FIELD  TYPE  COMES FROM\n" +
        "  id     Long  nothing: NewItem has no id\n" +
        "\n" +
        "  WRITE  .set(Item::getId).from(…)\n" +
        "         the property of NewItem that holds it\n" +
        "  OR     .set(Item::getId).to(null)\n" +
        "         left empty on purpose",
      check(new ChainRules<>(PROPS), NewItem.class, Item.class).refusal()
    );
    assertEquals(
      "Mappers.SHOP cannot fill shop: NewItem has no shop\n" +
        "\n" +
        "  FIELD  TYPE  COMES FROM\n" +
        "  shop   Shop  nothing: NewItem has no shop\n" +
        "\n" +
        "  WRITE  .set(Item::getShop).from(…)\n" +
        "         the property of NewItem that holds it\n" +
        "  OR     .set(Item::getShop).to(null)\n" +
        "         left empty on purpose",
      check(new ChainRules<>(PROPS).withEntities(new OnlyGenerated()), NewItem.class, Item.class).refusal()
    );
  }

  /** The same mapping with no collection naming a back-reference. */
  private static final class OnlyGenerated implements EntityFacts<Type> {

    @Override
    public boolean generated(final Type owner, final String property) {
      return FACTS.generated(owner, property);
    }

    @Override
    public Reference<Type> reference(final Type owner, final String property) {
      return FACTS.reference(owner, property);
    }

    @Override
    public String mappedBy(final Type owner, final String collection) {
      return null;
    }
  }

  @Test
  @DisplayName("a back-reference is the property a collection's mappedBy names on its elements")
  void backReference() {
    assertTrue(EntityFacts.pointsBack(PROPS, FACTS, Item.class, "shop"));
    assertFalse(EntityFacts.pointsBack(PROPS, FACTS, Item.class, "sku"));
    assertFalse(EntityFacts.pointsBack(PROPS, FACTS, Shop.class, "customer"));
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, Shop.class));
    assertFalse(EntityFacts.refersBelow(PROPS, FACTS, Customer.class));
  }

  public record Page<T>(List<T> content) {}

  public record CustomerPage(Page<Customer> page) {}

  public record ByAisle(Map<String, List<Shop>> byAisle) {}

  public record Counts(String name, List<Map<String, Integer>> counts, Customer[] customers) {}

  public interface Anything {}

  public record Holder(Anything thing) {}

  public sealed interface Pick permits CustomerPick, ShopPick {}

  public record CustomerPick(Customer customer) implements Pick {}

  public record ShopPick(Shop shop) implements Pick {}

  public record Picks(List<Pick> picks) {}

  public sealed interface Plain permits PlainPick {}

  public record PlainPick(Customer customer) implements Plain {}

  public record PlainPicks(List<Plain> picks) {}

  @Test
  @DisplayName(
    "a target may refer to an entity unless its whole tree is known to refer to none: a map's values, a sealed" +
      " type's cases and an array's component are walked, and a generic class or an open interface is unsure"
  )
  void refersBelowUnlessTheWholeTreeIsKnown() {
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, ByAisle.class));
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, Picks.class));
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, CustomerPage.class));
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, Holder.class));
    assertFalse(EntityFacts.refersBelow(PROPS, FACTS, PlainPicks.class));
    assertFalse(EntityFacts.refersBelow(PROPS, FACTS, Counts.class));
  }

  public record Stall(Shop shop) {}

  public record ShopDraft(Long customer) {}

  public record StallDraft(ShopDraft shop) {}

  public record Unnamed(String label) {}

  public record Stalls(List<Shop> shops) {}

  @Test
  @DisplayName(
    "asked of a pair, only what it converts is asked: a class handed across holds nothing made, a converted one may"
  )
  void refersBelowOfAPairAsksWhatItConverts() {
    assertFalse(EntityFacts.refersBelow(PROPS, FACTS, Stall.class, Stall.class));
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, StallDraft.class, Stall.class));
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, Unnamed.class, Stall.class));
    assertTrue(EntityFacts.refersBelow(PROPS, FACTS, Unnamed.class, Stalls.class));
  }

  @Test
  @DisplayName(
    "a property that is not the owning side of a relation is never a back-reference, and its class is not read"
  )
  void aBackReferenceIsAskedOnlyOfTheOwningSide() {
    final var noJoins = new EntityFacts<Type>() {
      @Override
      public boolean generated(final Type owner, final String property) {
        return FACTS.generated(owner, property);
      }

      @Override
      public Reference<Type> reference(final Type owner, final String property) {
        return FACTS.reference(owner, property);
      }

      @Override
      public String mappedBy(final Type owner, final String collection) {
        return FACTS.mappedBy(owner, collection);
      }

      @Override
      public boolean joins(final Type owner, final String property) {
        return false;
      }
    };
    assertFalse(EntityFacts.pointsBack(PROPS, noJoins, Item.class, "shop"));
  }

  @Test
  @DisplayName("a reference is written from its identifier, or from a value carrying it under its name")
  void referenceShapes() {
    final var reference = FACTS.reference(Shop.class, "customer");
    assertEquals(EntityFacts.Shape.SENT, EntityFacts.shape(PROPS, Long.class, reference));
    assertEquals(EntityFacts.Shape.CARRIED, EntityFacts.shape(PROPS, CustomerRef.class, reference));
    assertEquals(EntityFacts.Shape.REFUSED, EntityFacts.shape(PROPS, long.class, reference));
    assertEquals(EntityFacts.Shape.REFUSED, EntityFacts.shape(PROPS, String.class, reference));
    assertNull(check(RULES, ShopByRef.class).refusal());
  }

  @Test
  @DisplayName("a reference sent as neither its identifier nor a value carrying it is refused, offering set")
  void referenceRefused() {
    assertEquals(
      "Mappers.SHOP cannot find the Customer for Shop.customer: ShopByName.customer is a String, and Customer.id is a Long\n" +
        "\n" +
        "  WRITE  Long customer\n" +
        "         in ShopByName\n" +
        "  OR     .set(Shop::getCustomer).from(ShopByName::customer, …)\n" +
        "         a method of yours that gives the Customer",
      check(RULES, ShopByName.class).refusal()
    );
  }
}

package io.github.eschizoid.telescope.jpa;

import static io.github.eschizoid.telescope.Telescope.map;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.jpa.fixtures.apply.AddItem;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Aisles;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Basket;
import io.github.eschizoid.telescope.jpa.fixtures.apply.BasketForm;
import io.github.eschizoid.telescope.jpa.fixtures.apply.BasketItem;
import io.github.eschizoid.telescope.jpa.fixtures.apply.BasketMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Cart;
import io.github.eschizoid.telescope.jpa.fixtures.apply.CartItem;
import io.github.eschizoid.telescope.jpa.fixtures.apply.CartOrder;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Hamper;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ItemByRef;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ItemsByName;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewAisles;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewBasket;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewCart;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewHamper;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewHamperLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewItem;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewOnePick;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewParcel;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewParcelLine;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewPick;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewPicks;
import io.github.eschizoid.telescope.jpa.fixtures.apply.NewShelf;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Parcel;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ParcelMappers;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Picks;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ProductRef;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Shelf;
import io.github.eschizoid.telescope.jpa.fixtures.apply.ShelfItem;
import io.github.eschizoid.telescope.jpa.fixtures.apply.Store;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * The references a mapper of {@code map(...).to(...)} makes, on both paths: in the elements of a
 * collection alone, checked together in one query whatever their number; by a value carrying the
 * identifier; through a one-to-one association; through a {@code from}; and a back-reference sent
 * by identifier to a mapper of the element alone, where it is an ordinary reference.
 */
class MapReferencesTest {

  /** The same mappers, held by a nested class, so they run on the runtime path. */
  static final class Runtime {

    static final Mapper<NewItem, BasketItem> ITEM = map(NewItem.class).to(BasketItem.class);

    static final Mapper<NewBasket, Basket> BASKET = map(NewBasket.class).to(Basket.class).each(Basket::getItems, ITEM);

    static final Mapper<NewItem, CartItem> CART_ITEM = map(NewItem.class).to(CartItem.class);

    static final Mapper<NewCart, Cart> CART = map(NewCart.class).to(Cart.class).each(Cart::getItems, CART_ITEM);

    static final Mapper<CartOrder, Cart> CART_ORDER = map(CartOrder.class)
      .to(Cart.class)
      .set(Cart::getItems)
      .from(CartOrder::entries, CART_ITEM);

    static final Mapper<ItemByRef, BasketItem> ITEM_BY_REF = map(ItemByRef.class).to(BasketItem.class);

    static final Mapper<AddItem, BasketItem> ADD_ITEM = map(AddItem.class).to(BasketItem.class);

    static final Mapper<NewShelf, Shelf> SHELF = map(NewShelf.class).to(Shelf.class);

    static final Mapper<ItemsByName, Basket> ITEMS_BY_NAME = map(ItemsByName.class).to(Basket.class);

    static final Mapper<NewParcel, Parcel> PARCEL = map(NewParcel.class).to(Parcel.class);

    static final Mapper<NewHamper, Hamper> HAMPER = map(NewHamper.class).to(Hamper.class);

    static final Mapper<NewAisles, Aisles> AISLES = map(NewAisles.class).to(Aisles.class);

    static final Mapper<NewPicks, Picks> PICKS = map(NewPicks.class).to(Picks.class);

    static final Mapper<BasketForm, Basket> BASKET_FORM = map(BasketForm.class)
      .to(Basket.class)
      .set(Basket::getLabel)
      .from(BasketForm::labelId)
      .each(Basket::getItems, ITEM);
  }

  private static Store store;

  @BeforeAll
  static void open() {
    store = Store.open("map-references");
  }

  @AfterAll
  static void close() {
    store.close();
  }

  private static <S, T> Map<String, Mapper<S, T>> paths(final Mapper<S, T> generated, final Mapper<S, T> runtime) {
    final var paths = new LinkedHashMap<String, Mapper<S, T>>();
    paths.put("generated", generated);
    paths.put("runtime", runtime);
    return paths;
  }

  /**
   * The queries building a cart of {@code count} items through {@code mapper} issues, each naming
   * one of the products {@code ids} holds after its label's.
   */
  private static long queries(final Mapper<NewCart, Cart> mapper, final long[] ids, final int count) {
    final var items = new ArrayList<NewItem>(count);
    for (var i = 0; i < count; i++) items.add(new NewItem(ids[1 + (i % (ids.length - 1))], 1));
    return store.inSession(session -> {
      store.statistics().clear();
      final var cart = mapper.with(session).map(new NewCart(items));
      assertEquals(count, cart.getItems().size());
      for (final var item : cart.getItems()) assertSame(cart, item.getCart());
      assertEquals(0L, store.statistics().getEntityLoadCount(), "no product is loaded");
      return store.statistics().getQueryExecutionCount();
    });
  }

  @Test
  @DisplayName("references in the items alone are checked in one query, for 3 items as for 30")
  void referencesInTheItemsAreCheckedOnce() {
    final var ids = store.seedProducts(3);
    for (final var path : paths(BasketMappers.CART, Runtime.CART).entrySet()) {
      assertEquals(1L, queries(path.getValue(), ids, 3), path.getKey() + ": 3 items");
      assertEquals(1L, queries(path.getValue(), ids, 30), path.getKey() + ": 30 items");
    }
  }

  @Test
  @DisplayName(
    "references in a list filled under another name, through a mapper of its elements, are checked in one query too"
  )
  void referencesInARenamedListAreCheckedOnce() {
    final var ids = store.seedProducts(3);
    for (final var path : paths(BasketMappers.CART_ORDER, Runtime.CART_ORDER).entrySet()) {
      for (final var count : new int[] { 3, 30 }) {
        final var entries = new ArrayList<NewItem>(count);
        for (var i = 0; i < count; i++) entries.add(new NewItem(ids[1 + (i % (ids.length - 1))], 1));
        final long queries = store.inSession(session -> {
          store.statistics().clear();
          final var cart = path.getValue().with(session).map(new CartOrder(entries));
          assertEquals(count, cart.getItems().size());
          assertEquals(0L, store.statistics().getEntityLoadCount(), "no product is loaded");
          return store.statistics().getQueryExecutionCount();
        });
        assertEquals(1L, queries, path.getKey() + ": " + count + " items");
      }
    }
  }

  @Test
  @DisplayName("a product sent as a value carrying its identifier is a reference")
  void carriedIdentifier() {
    final var ids = store.seedProducts(1);
    for (final var path : paths(BasketMappers.ITEM_BY_REF, Runtime.ITEM_BY_REF).entrySet()) {
      final var item = store.inSession(session -> {
        store.statistics().clear();
        final var made = path.getValue().with(session).map(new ItemByRef(new ProductRef(ids[1], "ignored"), 2));
        assertEquals(0L, store.statistics().getEntityLoadCount(), path.getKey() + ": not loaded");
        return made;
      });
      assertEquals(ids[1], item.getProduct().getId(), path.getKey());
    }
  }

  @Test
  @DisplayName("a label a basket owns one-to-one, sent by identifier, is a reference, and a null one names none")
  void oneToOne() {
    final var ids = store.seedProducts(1);
    for (final var path : paths(BasketMappers.BASKET, Runtime.BASKET).entrySet()) {
      final var labelled = store.inSession(session ->
        path.getValue().with(session).map(new NewBasket(ids[0], List.of()))
      );
      assertEquals(ids[0], labelled.getLabel().getId(), path.getKey());
      final var unlabelled = store.inSession(session ->
        path.getValue().with(session).map(new NewBasket(null, List.of()))
      );
      assertNull(unlabelled.getLabel(), path.getKey());
    }
  }

  @Test
  @DisplayName("a from whose value is the identifier makes the reference, as a property of the same name would")
  void referenceThroughFrom() {
    final var ids = store.seedProducts(1);
    for (final var path : paths(BasketMappers.BASKET_FORM, Runtime.BASKET_FORM).entrySet()) {
      final var basket = store.inSession(session ->
        path.getValue().with(session).map(new BasketForm(ids[0], List.of(new NewItem(ids[1], 1))))
      );
      assertEquals(ids[0], basket.getLabel().getId(), path.getKey());
      assertEquals(ids[1], basket.getItems().getFirst().getProduct().getId(), path.getKey());
    }
  }

  @Test
  @DisplayName("an identifier read through a from that names no entity is refused naming the property it was read from")
  void missingThroughFromLocated() {
    for (final var path : paths(BasketMappers.BASKET_FORM, Runtime.BASKET_FORM).entrySet()) {
      final var refused = store.inSession(session ->
        assertThrows(RefusedValueException.class, () ->
          path.getValue().with(session).map(new BasketForm(999_999L, List.of()))
        )
      );
      assertEquals("labelId is not an id that exists", refused.getDetail(), path.getKey());
      assertEquals("labelId", refused.getField(), path.getKey());
    }
  }

  @Test
  @DisplayName("an item held on its own, not in its basket's items, keeps the basket it names: a reference")
  void backReferenceOutsideTheCollectionIsAReference() {
    final var ids = store.seedProducts(1);
    final var basket = store.seedBasket();
    for (final var path : paths(BasketMappers.SHELF, Runtime.SHELF).entrySet()) {
      final var shelf = store.inSession(session ->
        path.getValue().with(session).map(new NewShelf(new ShelfItem(basket, ids[1], 1)))
      );
      assertEquals(basket, shelf.getFeatured().getBasket().getId(), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "items paired by name through their basket's collection point at the basket built, not the one they name"
  )
  void backReferenceThroughTheCollectionIsTheOwners() {
    final var ids = store.seedProducts(1);
    final var other = store.seedBasket();
    for (final var path : paths(BasketMappers.ITEMS_BY_NAME, Runtime.ITEMS_BY_NAME).entrySet()) {
      final var built = store.inSession(session ->
        path.getValue().with(session).map(new ItemsByName(null, List.of(new ShelfItem(other, ids[1], 1))))
      );
      assertSame(built, built.getItems().getFirst().getBasket(), path.getKey());
    }
  }

  @Test
  @DisplayName(
    "a line pair reached through the owner's collection and as a single property is two conversions: the lines" +
      " point at the owner built, the gift line at the one it names, whichever property comes first"
  )
  void backReferenceReachedBothWays() {
    final var ids = store.seedParcels();
    for (final var path : paths(ParcelMappers.PARCEL, Runtime.PARCEL).entrySet()) {
      final var built = assertDoesNotThrow(
        () ->
          store.inSession(session ->
            path
              .getValue()
              .with(session)
              .map(new NewParcel(List.of(new NewParcelLine("a", ids[0])), new NewParcelLine("gift", ids[0])))
          ),
        path.getKey()
      );
      assertSame(built, built.getLines().getFirst().getParcel(), "lines before: " + path.getKey());
      assertEquals(ids[0], built.getGiftLine().getParcel().getId(), "lines before: " + path.getKey());
    }
    for (final var path : paths(ParcelMappers.HAMPER, Runtime.HAMPER).entrySet()) {
      final var built = assertDoesNotThrow(
        () ->
          store.inSession(session ->
            path
              .getValue()
              .with(session)
              .map(new NewHamper(new NewHamperLine("gift", ids[1]), List.of(new NewHamperLine("a", ids[1]))))
          ),
        path.getKey()
      );
      assertSame(built, built.getLines().getFirst().getHamper(), "gift line before: " + path.getKey());
      assertEquals(ids[1], built.getGiftLine().getHamper().getId(), "gift line before: " + path.getKey());
    }
  }

  /**
   * The queries mapping {@code count} new items, each naming one of the products {@code ids} holds.
   */
  private static <S> long queriesOf(
    final Mapper<S, ?> mapper,
    final Function<List<NewItem>, S> sent,
    final long[] ids,
    final int count
  ) {
    final var items = new ArrayList<NewItem>(count);
    for (var i = 0; i < count; i++) items.add(new NewItem(ids[1 + (i % (ids.length - 1))], 1));
    return store.inSession(session -> {
      store.statistics().clear();
      mapper.with(session).map(sent.apply(items));
      assertEquals(0L, store.statistics().getEntityLoadCount(), "no product is loaded");
      return store.statistics().getQueryExecutionCount();
    });
  }

  @Test
  @DisplayName(
    "references held in a map of lists or the case of a sealed type are checked in one query," + " for 3 lines or 30"
  )
  void referencesAnywhereInTheTreeAreCheckedOnce() {
    final var ids = store.seedProducts(3);
    final Map<String, Function<Integer, Long>> counts = new LinkedHashMap<>();
    for (final var path : paths(ParcelMappers.AISLES, Runtime.AISLES).entrySet())
      counts.put("a map of lists, " + path.getKey(), n ->
        queriesOf(path.getValue(), items -> new NewAisles(Map.of("A", items)), ids, n)
      );
    for (final var path : paths(ParcelMappers.PICKS, Runtime.PICKS).entrySet())
      counts.put("a sealed case, " + path.getKey(), n ->
        queriesOf(path.getValue(), items -> new NewPicks(items.stream().<NewPick>map(NewOnePick::new).toList()), ids, n)
      );
    assertAll(
      counts
        .entrySet()
        .stream()
        .map(count ->
          (Executable) () -> {
            assertEquals(
              1L,
              assertDoesNotThrow(() -> count.getValue().apply(3), count.getKey()),
              count.getKey() + ", 3"
            );
            assertEquals(1L, count.getValue().apply(30), count.getKey() + ", 30");
          }
        )
    );
  }

  @Test
  @DisplayName("an item added to a basket that exists names it by identifier, a reference at the mapper's own pair")
  void backReferenceAtTheMappersOwnPair() {
    final var ids = store.seedProducts(1);
    final var basket = store.seedBasket();
    for (final var path : paths(BasketMappers.ADD_ITEM, Runtime.ADD_ITEM).entrySet()) {
      final var item = store.inSession(session -> {
        final var made = path.getValue().with(session).map(new AddItem(basket, ids[1], 4));
        session.persist(made);
        session.flush();
        return made;
      });
      assertEquals(basket, item.getBasket().getId(), path.getKey());
      assertEquals(ids[1], item.getProduct().getId(), path.getKey());
    }
  }

  @Test
  @DisplayName("a mapper making a reference refuses a call before the EntityManager is bound, naming the reference")
  void unboundRefused() {
    for (final var path : paths(BasketMappers.ITEM, Runtime.ITEM).entrySet()) {
      final var refused = assertThrows(IllegalStateException.class, () -> path.getValue().map(new NewItem(1L, 1)));
      assertTrue(
        refused.getMessage().contains("BasketItem.product, a reference to Product by id"),
        path.getKey() + ": " + refused.getMessage()
      );
    }
  }
}

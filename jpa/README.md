# telescope-jpa

> This page shows the older form of a mapper, `Telescope.mapper(...)` and `@Bridge` fields. New mappers are written as
> `map(...).to(...)`, which [mappers](../docs/mapping.md) explains.

`telescope-jpa` is the entity end of [telescope](../README.md). It makes a mapper safe to run over JPA entities: mapping
an entity never loads a lazy collection the mapping only copies, and never throws `LazyInitializationException` for one,
inside a session or after it has closed. It also lets core read a lazy Hibernate proxy as the entity class it stands
for.

The module is written against the Jakarta Persistence API, so it serves any provider that implements it; the version
increment of a `mappedBy` collection alone is made through Hibernate. It has nothing to call, and exports one package,
holding the exception a service refuses a stale change with: putting it on the class path is the whole setup. Both of
its providers are inactive where what they consult is absent, so it costs nothing in an application without JPA.

## Install

The Spring Boot starter and the Quarkus extension already bring it, so an application that uses either needs nothing
more. Anywhere else, add it beside `telescope-core`, at the same version.

```kotlin
// Gradle
dependencies {
    implementation("io.github.eschizoid:telescope-jpa:$telescopeVersion")
}
```

```xml
<!-- Maven -->
<dependency>
  <groupId>io.github.eschizoid</groupId>
  <artifactId>telescope-jpa</artifactId>
  <version>${telescope.version}</version>
</dependency>
```

It needs `jakarta.persistence-api` 3.x on the class path at run time, which any JPA application has. It does not bring
it.

## What `map` and `apply` leave to the database

A mapper of `map(...).to(...)` builds a new entity, and one of `apply(...).to(...)` changes one it is given. With the
module, both take one decision about what the persistence mapping fills:

```java
Mapper<NewLine, OrderLine> NEW_LINE = map(NewLine.class).to(OrderLine.class)
  .set(OrderLine::getUnitPrice).using(Catalog::price);

Mapper<NewOrder, Order> NEW_ORDER = map(NewOrder.class).to(Order.class) // NewOrder(String number, Long customer, List<NewLine> lines)
  .each(Order::getLines, NEW_LINE);

orders.persist(NEW_ORDER.with(catalog, entityManager).map(sent));
```

- An identifier with a generator and a `@Version` are the provider's: no word names them, and neither `map` nor `apply`
  writes them. Where a `map` source sends a property of the name, the processor notes that it is not written, with the
  `set(Order::getId).from(...)` that writes it.
- A back-reference, the property `@OneToMany(mappedBy)` names on the elements, needs no word either: the owner's `each`
  points each new element at the owner, so `OrderLine.order` is neither set in `NEW_LINE` nor protected in an updater.
  At a mapper's own pair it is an ordinary reference: `map(AddLine.class).to(OrderLine.class)` with `Long order` adds a
  line to an order that exists. Without `order` in the source, the processor notes that `OrderLine.order` stays null
  unless an `Order`'s `each` adds the line, since one mapper may serve both.
- A `@ManyToOne`, or a `@OneToOne` that owns its association, sent by identifier, `Long customer`, or as a value
  carrying it, `{"customer": {"id": 7}}`, is written as `EntityManager.getReference`, and checked to name an entity
  before the mapper answers. A value at the end of a `from` follows the same rule:
  `set(Order::getCustomer).from(NewOrder::customerId)`. The `EntityManager` is a service the mapper needs, bound as any
  other: both starters bind the container's.
- An element an owner's `each` names is the owner's to point back: a mapper or an updater named there that would write
  the back-reference from what is sent, `OrderLine.order` from `LineRequest.order`, is refused when the owner is put
  together. Take `order` out of `LineRequest`, or, in an updater, name it in `except(LineRequest::order)`. Reached any
  other way, as a single `OrderLine` held on its own, the back-reference is an ordinary reference.

Placing an order of two lines through `NEW_ORDER` issues, on both paths, the inserts of the order and its lines, and the
one query checking that the customer exists; the customer is not loaded. The references of one call are checked
together, at every depth and through every mapper an `each` names, so a cart of 30 items each naming a product costs the
one query a cart of 3 does. Each call checks its own: mapping a list or a stream one element at a time costs a query per
element, so map the object holding the list instead. `MapEntitiesTest` and `MapReferencesTest` count them. A mapper
opens no check only where every class its target can hold is known and none refers to an entity: the classes of its
properties at any depth, the elements of its collections, the keys and values of its maps and the cases of its sealed
types. A generic class, or an interface that is not sealed, opens the check, which costs a few bytes and never a query.
So an `Order` mapped to a `Receipt` allocates the same with the module as without it (`ChainPolicyBenchmark`).

The processor reads the persistence mapping from the class path of the module it compiles. A library compiled with
telescope-jpa absent from its class path generates code that knows no reference: from a `CustomerRef` it builds a new
`Customer` by name. Put telescope-jpa on the class path of every module whose mappers build entities.

A refusal a line's conversion throws is named by its position, as `lines[1].sku: no product with SKU pen`, so a starter
answers `422` naming the field. Every mapper names it so, with or without the module, and the name is put together as
the refusal travels out, so a mapping that refuses nothing pays nothing for it.

An `OrderLine` reached both through the order's `lines` and as a single `giftLine` converts in two ways: in `lines` its
`order` is the owner's to fill, and in `giftLine` it is an ordinary reference, whichever property comes first.

## A lazy collection is shared until something reads it

A container whose declared type is the same on both sides of a conversion, such as an author's `List<Book>` mapped to a
row that also holds a `List<Book>`, is copied rather than handed across. Copying iterates the source, and iterating a
lazy `@OneToMany` or `@ElementCollection` loads it: one query per entity inside a session, and
`LazyInitializationException` outside one. On a list endpoint that maps a page of entities, that is one query for the
page and one more for every row.

With this module, a container the provider reports as not loaded, through `PersistenceUtil.isLoaded`, is handed across
as it is. A loaded one is copied as before.

```java
public record AuthorRow(Long id, String name, List<Book> books) {}

final List<AuthorRow> rows = authors.stream().map(AUTHOR_ROW::map).toList();
// Without telescope-jpa: 1 query for the page + 1 per author, to load each author's books.
// With telescope-jpa:    1 query. Each row holds the author's own lazy collection, unloaded.
```

The rule lives in `ContainerCopy`, the class both `Telescope.mapper(...)` and every bridge `@Bridge` generates call to
copy such a container, so the runtime and generated paths cannot disagree about it. The module's tests count the
statements through Hibernate's statistics on both paths, with the module and without it.

What a row then holds is the entity's own collection, so changing the row's list changes the entity's, and the provider
writes that change to the database at the next flush where the entity owns the association. Reading it inside the
session loads it, as reading the entity's property would; reading it after the session has closed throws, as reading the
entity's property would. The module changes when a collection loads, not whether reading it can fail.

What it does not change:

- **A collection whose elements convert is still read.** `List<OrderLine>` mapped to `List<OrderLineDto>` builds a new
  list of converted elements, which needs the elements. A mapper reads only the properties its target declares, so a
  collection the target has no property for is never read in the first place, with or without this module.
- **`into` reads the collection the entity holds.** Writing a container into an entity that already holds one writes
  into that instance, so a managed `orphanRemoval` collection keeps its identity, and the elements it held are read
  first so that a write that fails can put them back. A held collection that cannot be read, such as a lazy one outside
  its session, is replaced through the setter instead, and refused by the property's name where there is no setter.

## A managed collection is merged by identifier

A two-way mapper's `into` writing a collection of entities into an entity that holds one merges it by identifier: a sent
element whose identifier matches a held element is written into that element in place, a new one is added, and a held
element nothing matches is removed. A row that did not change is not written.

```java
public record OrderForm(Long id, List<LineForm> lines) {}
public record LineForm(Long id, String sku, int quantity) {}

static final TwoWayMapper<OrderForm, Order> EDIT = Telescope.mapper(OrderForm.class, Order.class);

final Order order = orders.findById(id).orElseThrow();
EDIT.into(order, form);
// A line sent as it is held:    no statement.
// A line with a new quantity:    one UPDATE of that line, its other columns as they were.
// A line the form leaves out:    one DELETE, through orphan removal.
// A line sent with no id:        one INSERT, added through Order.addLine.
```

Without the module, the same `into` clears the order's lines and adds a new instance per sent line: every line the order
held is deleted and every sent one inserted, and a sent line carrying the id of a held one fails at flush, since it is a
new instance with the identifier of a managed one.

An updater of `apply(...).to(...)` matches the elements it is sent by the property its `matching` names instead, which
[changing an object](../docs/changing-an-object.md) describes; what follows is the merge of `into`.

- **The identifier is the one the client sent.** The entity's `@Id` or `@EmbeddedId`, on a field or a getter. A
  generated identifier, which no conversion writes, is read from the element the client sent, its property of the
  identifier's name; an assigned one is read through its getter from the element the conversion built, so whatever the
  element conversion writes into it, by name or through a row, is what is matched. A sent element with no identifier is
  new, and so is one whose primitive identifier, a `long id`, holds 0; a boxed `Long` holding 0 is an identifier. An
  identifier the collection does not hold is new where the entity assigns its identifiers, and refused by name where it
  is generated, by `@GeneratedValue` or by a Hibernate generator annotation such as `@UuidGenerator`.
- **Refused before anything is written.** One identifier sent twice is refused, and so are two elements sent with
  different identifiers that convert into equal values of a set, which would keep one and delete the other's row. To
  find those, each sent element is converted a second time when a converted set comes out smaller than what was sent, so
  a `compute` row or a converter with an effect of its own runs twice for it. Two new elements, sent with no identifier,
  that convert equal are not refused: the set keeps one and drops the other, as `forward` does without the module. The
  check runs before the first write, through every level of collections, so a refusal in an element's own collection
  leaves every element above it as it was. A collection nothing has loaded yet is loaded by that check, so its refusals
  come first too.
- **Order and sets.** A list ends in the order the elements were sent. A collection that already holds the merged
  elements in that order is not touched, so an unchanged collection leaves its owner clean. A set whose element changed
  its `hashCode` is refilled with the same instances, so it finds each one again. A collection that is refilled is dirty
  to the provider, so on a `@Version` owner a reordered list or a rehashed set costs one UPDATE of the owner's version;
  on a set mapped through a join column, Hibernate also writes the moved element's join column again.
- **It needs a conversion that can write in place.** That is a nested pair the mapper converts property by property, or
  the mapper of a `via(..., TwoWayMapper)` row, on both paths. Elements converted by a `via` converter class or method
  pair, whose written properties are the hand-written code's own, are cleared and refilled as without the module, and so
  are elements handed across unchanged, a `Map`, and elements that are not entities. On a managed owner, a converter
  that sets the identifier of a held element still fails at flush there, as it does today; map the elements with a
  mapper to merge them.
- **A collection that cannot be read is not merged.** A lazy collection outside its session is written through the
  setter, as without the module. Any other failure to load it, such as a database error, reaches the caller.

The generated bridge merges the same way, through the same policy: each generated bridge carries the conversion of one
element, its check and its write in place, and a bridge converting a collection of those elements hands it to
`ContainerCopy`. `MergeByIdTest` counts the statements Hibernate issues on both paths.

## A version the client sends is compared by the service

Optimistic locking needs the client to send back the version it read, and the write to refuse it when the row has
changed since. An updater leaves the version to the service: name it in `except`, so the updater reads it nowhere, and
compare it before the update, throwing `StaleEditException`. The version itself is never written; the provider
increments it.

```java
public record LineChanges(Long version, Integer quantity) {} // {"version": 3, "quantity": 5}

static final Updater<LineChanges, OrderLine> LINE_CHANGES = apply(LineChanges.class)
  .to(OrderLine.class)
  .except(LineChanges::version);

if (!line.getVersion().equals(changes.version())) {
  throw new StaleEditException(line, line.getVersion(), changes.version());
}
LINE_CHANGES.update(line, changes); // one UPDATE, and Hibernate takes the version to the next one
```

`StaleEditException` is in the module's one exported package, `io.github.eschizoid.telescope.jpa.edits`. It extends the
persistence API's `OptimisticLockException`, so a handler for that catches it too; `getEntity()` is the entity, and
`getHeldVersion()` and `getSentVersion()` the two versions. [Changing an entity](../docs/changing-an-entity.md) shows
the whole PATCH.

A change to a `mappedBy` collection alone would leave the owner's version where it was, since the provider increments an
entity's version only for a collection the entity maps, and a `@OneToMany(mappedBy)` collection is mapped by its
elements. An update or a replace that changes such a collection of a versioned entity therefore increments the entity's
version once, at the end of the next flush, through `LockModeType.PESSIMISTIC_FORCE_INCREMENT` on the Hibernate session
holding the collection: a change is an element added, removed or moved, or a held element written in place whose state
differs from what was loaded. Nothing is incremented for a collection no Hibernate session holds, nor with another
provider, and a collection Hibernate's `@OptimisticLock(excluded = false)` already includes is incremented by Hibernate
alone. `ApplyOwnerVersionTest` pins it.

On either starter, a `StaleEditException` that reaches the REST layer answers `409 Conflict`, with an
`application/problem+json` body whose `detail` names the kind of entity and both versions. On Spring, telescope answers
it from an exception resolver ordered after the one that runs the application's `@ExceptionHandler` methods, so any
handler the application declares that takes it, for the exception or any class it extends up to `Exception`, answers
instead, whatever order its advice declares. Quarkus REST takes the mapper of the closest exception type whatever its
priority, so the extension registers its mapper only where the application declares no concrete `ExceptionMapper`, and
no `@ServerExceptionMapper` outside a resource class, for the exception or any class it extends. Nothing else is mapped:
an `OptimisticLockException` the application or the provider raises, a concurrent update caught at the flush included,
is answered as each framework answers an exception no handler takes, 500, unless the application maps it.

## A reference sent by identifier is written as a reference

A REST body names another aggregate by its identifier: `{"product": 77}`, or `{"product": {"id": 77}}`. A mapper of
`map(...).to(...)` and an updater of `apply(...).to(...)` write a `@ManyToOne`, or a `@OneToOne` that owns its
association, sent that way as the entity the persistence context hands out for the identifier, through
`EntityManager.getReference`, with no word, and check it names an entity before they write anything.

```java
@Entity
public class OrderLine {
  @Id @GeneratedValue private Long id;
  private int quantity;
  @ManyToOne(fetch = FetchType.LAZY) private Product product; // Product: @Entity, @Id @GeneratedValue Long id
  // getters and setters
}

public record LineChanges(Long product, Integer quantity) {} // {"product": 77}

static final Updater<LineChanges, OrderLine> LINE_CHANGES = apply(LineChanges.class).to(OrderLine.class);

lines.update(line, new LineChanges(77L, null)); // the injected bean
// line.getProduct() is entityManager.getReference(Product.class, 77L), not loaded.
// One query checks the product exists; the flush issues one UPDATE of the line's product_id.
```

The reference is made through an `EntityManager`, which the mapper needs as it needs a bean its words call: `needs()`
lists it, and on either starter the field's bean is injected bound to the container's `EntityManager`. With no
container, bind it yourself: `LINE_CHANGES.with(entityManager).update(line, changes)`. A call with none bound is refused
before anything is read or written, naming the reference. `explain()` reports
`OrderLine.product: reference to Product by id, EntityManager bound`, or `no EntityManager bound`.

- **Which sources are references.** A value of the entity's identifier type, boxed, is the identifier. A value of
  another class with a readable property named as the entity's `@Id`, of its type, carries it; its other properties are
  not read, and nothing is written into the reference. A value of the entity's own class is handed across as it is.
  Anything else is refused by name: a value that neither is nor carries the identifier, an identifier of another type,
  an entity whose identifier has several properties, and a primitive identifier such as a `long`, which is always sent
  and so cannot say that no product is meant; send a `Long`.
- **Which associations.** A `@ManyToOne`, or a `@OneToOne` naming no `mappedBy`, read on the field or its getter. One
  that cascades `PERSIST` or `ALL`, or that Hibernate's own `@Cascade` cascades with `PERSIST`, `ALL` or `SAVE_UPDATE`,
  creates what it is handed, so it converts as any nested object does. The identifier's type is the one the entity gives
  it, so an `@Id` a generic `@MappedSuperclass` declares, as Spring Data's `AbstractPersistable<PK>` does, is read as
  the entity's type argument.
- **Null.** A value carrying a null identifier is refused by name, since a reference names an entity that exists.
- **The persistence context.** Inside a transaction, or an open session in view, the reference is the persistence
  context's own proxy, or the entity it already holds. Outside a transaction Spring's shared `EntityManager` makes it in
  a temporary context; it still writes the foreign key.
- **One persistence unit.** Binding checks that the `EntityManager`'s unit manages every entity the mapper refers to, so
  a mapper bound to another unit's fails when its bean is built at startup, or when `with` runs:
  `Mappers.LINE references Product, which the bound EntityManager's persistence unit does not manage.` No qualifier
  picks a unit yet: Spring binds the one `EntityManager` bean, or the primary one, and Quarkus the default unit's.
- **Only `map` and `apply`.** `Telescope.mapper` and `mapperForward` convert such a property as before.

The generated code makes the reference the same way, through `ContainerCopy`, with the `EntityManager` it takes as a
service. `ApplyReferencesTest` and `MapReferencesTest` count the statements on both paths.

### A reference to an entity that does not exist is refused before anything is written

`getReference` makes a reference without reading the entity, so an identifier that names nothing would surface only at
the flush, as the foreign key the database refuses, after the change has been written into the entity it holds. A mapper
checks the references an edit makes once it has converted what the edit sends and before it writes anything, as it
checks a version: one query for each class of entity, selecting the identifiers sent for it, whatever their number, and
none for an entity the persistence context holds loaded. An identifier that names no entity is refused with core's
`RefusedValueException`, naming where the edit sent it:

```java
lines.update(line, new LineChanges(9999L, null));
// RefusedValueException: product: no Product has this id
// getField() is "product"; a product sent by the third line of an order's lines is "lines[2].product".
```

Both starters answer it with `422 Unprocessable Content`. The identifiers of one class are looked up 500 to a query, so
an edit sending more of them costs a query for each 500. An entity whose identifier has several properties is not
checked.

## A new element points back at its owner

A collection a mapper writes goes through the owner's adder where it has one, a method whose name starts with `add`
taking the element class, and that adder sets the element's back-reference. Where the owner has none, the module names
the back-reference: the property `@OneToMany(mappedBy = "...")` names on the owner's collection, read from the field or
its getter, so every element the owner holds after the write points back at it before the flush, through the element's
setter for it; where the element has none and the owner no adder, the mapper is refused by name. A `@OneToMany` with no
`mappedBy` is unidirectional, so no element is pointed back, even through a property of the owner's type, unless a
`backReference(Line::getOrder)` row names it. The full rule is in [docs/pojos.md](../docs/pojos.md).

The same holds for a new owner a mapper builds as for one `into` writes into, so an entity needs no adder for its
children: an `Order` whose `lines` are `mappedBy = "order"` with `CascadeType.ALL`, built by a mapper and saved, inserts
each line with the order's foreign key. An updater of `apply(...).to(...)` points the lines its `each` adds back at the
order too, as [changing an object](../docs/changing-an-object.md) describes.

An element a write takes out of the collection goes through the owner's remover, a method whose name starts with
`remove` taking the element class, where it has one, and otherwise has its back-reference cleared where it still points
at the owner. What the flush then issues depends on the association:

| Association                           | A new element            | An element taken out                                      |
| ------------------------------------- | ------------------------ | --------------------------------------------------------- |
| `orphanRemoval = true`, adder or none | one INSERT, with its key | one DELETE, and no UPDATE before it                       |
| no orphan removal                     | one INSERT, with its key | one UPDATE setting its foreign key to null; the row stays |

The generated bridge takes `mappedBy` only where the runtime takes it, by asking the registered policy when the bridge
class loads, so the two paths set the same property with the module and without it. `ApplyEntitiesTest` counts the
statements a replace issues for a line it takes out.

## A lazy proxy is read as its entity

A lazy `@ManyToOne` is a runtime subclass of the entity until something reads it. Reflection over that subclass sees the
proxy: a `Telescope.merge` source would be filed under the proxy's class rather than the entity's, so a row reading the
entity would not find it, and `into` would bind its setters to the proxy class. With this module, core resolves a
Hibernate proxy to its entity class through `HibernateProxy.getHibernateLazyInitializer().getPersistentClass()`, which
does not initialize it, so resolving a proxy never loads its row.

Hibernate is not a compile-time dependency of the module. Its two types are looked up by name once, and the resolver is
inactive where they are absent.

Without the module, core has no provider-specific code, and a proxy is read as its own proxy class. Reading a property
through a getter still works, since the proxy overrides each getter, but a merge source of a proxy is filed under the
proxy's class.

## Mapping an entity to a response

A handler maps the entity its service answers to a response type in its own code, `dto.map(order)`, and where it maps
decides what the response can read.

- **Inside the transaction.** A response type that reads a lazy `@ManyToOne` or a lazy collection reads it through the
  persistence context, which closes when the transaction ends unless Open Session In View keeps it open for the request.
  Map inside the transaction, with `@Transactional` on the handler or its class, so the lazy values load. Mapped after
  it, with the session closed, the read fails with a `LazyInitializationException`, after a POST or a PATCH has already
  committed, so the client gets 500 for a write that succeeded.
- **After a flush, when the response shows the version.** The provider increments the version when it writes the change,
  and unless something flushes first it writes the change when the transaction ends, after the handler has built its
  answer: a response mapped before then carries the version from before the change. Call `saveAndFlush` on a Spring Data
  repository, or `flush()` on the `EntityManager`, before mapping. The flush also makes the increment a change to a
  `mappedBy` collection alone takes, described above.
- **An asynchronous result where it arrives.** A result loaded on another thread is mapped in the stage that loads it,
  inside its transaction. A later stage on a thread that holds no transaction fails on the first lazy value.

```java
@Transactional
@PatchMapping("/orders/{number}")
OrderDto change(@PathVariable String number, @RequestBody OrderChanges changes) {
  final var order = CHANGES.update(orders.findByNumber(number).orElseThrow(), changes);
  entities.flush(); // the answer carries the version this writes
  return dto.map(order); // reads the lazy customer and lines inside the transaction
}
```

`MappingAnEntityTest`, in the Spring starter's `testWithHibernate` suite, runs these on a real server with Open Session
In View off: a GET mapped inside the transaction and one mapped after it, a PATCH flushed before it is mapped, and a
`CompletableFuture` mapped in the stage that loads the order and in a later one. The starter's
`WithoutOpenSessionInViewTest` shows a PATCH mapped after the service's transaction: the change is committed and the
client gets 500. The starter's `OrderResourceTest` serves the root README's resource, whose service calls
`saveAndFlush`. On Quarkus, `MappingAnEntityTest` in `:telescope-quarkus-tests` runs the same cases, the asynchronous
one as a `Uni` mapped in the stage its value arrives in, where Mutiny carries the transaction, and a plain
`CompletionStage` mapped on the thread that completes it, which holds none; `HeroResourceTest` serves the README's
resource on Quarkus, whose service calls `flush()`.

## How it plugs in

The module registers two providers through `ServiceLoader`, with a `provides` clause in its `module-info` and a
`META-INF/services` entry for the class path:

| Provider           | Core SPI                          | What it does                                                                                                                                               |
| ------------------ | --------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `LoadedContainers` | `ContainerCopy.Policy`            | shares an unloaded container, merges a collection of entities by `@Id`, answers `mappedBy` as the back-reference, and makes a reference sent by identifier |
| `HibernateProxies` | `ProxyResolver` (in `conversion`) | resolves a Hibernate proxy to its entity class without initializing it                                                                                     |

At most one active `ContainerCopy.Policy` may be registered, so an application that registers a policy of its own
alongside this module is refused when the first container is copied, naming both. Several `ProxyResolver`s may be
registered; core asks them in turn.

## Cost

`LoadCheckBenchmark` measures what the policy adds to a copy. A container whose class is the JDK's own, such as an
`ArrayList`, is never a provider's lazy collection, so the policy copies it without asking: on the measured run that
cost about 1 ns and no allocation. A container of another class pays for `isLoaded`, which with Hibernate as the
provider took about 22 ns and allocated 64 bytes per call, whatever the collection's size. Where the collection has not
been loaded, that call replaces the query loading it would issue.

## Native image

The proxy resolver binds its two calls as `LambdaMetafactory` functions on a JVM and as `MethodHandle` closures inside a
native image, the rule every runtime accessor in telescope follows. `:jpa:imageTest` runs the module's tests on the
closure substrate. The module's `native-image.properties` initializes its providers at build time, beside core's, and
the Jakarta Persistence utility at run time.

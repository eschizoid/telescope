package io.github.eschizoid.telescope.quarkus.tests;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.conversion.BridgeProvider;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.quarkus.tests.references.Item;
import io.github.eschizoid.telescope.quarkus.tests.references.ItemChanges;
import io.github.eschizoid.telescope.quarkus.tests.references.ItemMappers;
import io.github.eschizoid.telescope.quarkus.tests.references.Shelf;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.hibernate.Hibernate;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/**
 * The extension registers the bean of an updater field that makes a reference bound to the
 * application's {@code EntityManager}, the Hibernate ORM extension's, as it binds any service: the
 * injected updater writes the shelf a client names by identifier as a reference, checked by one
 * query, in the persistence context of the transaction the call runs in.
 */
class ReferenceFieldBeanTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest()
    .withApplicationRoot(jar ->
      jar
        .addPackage(ItemMappers.class.getPackage())
        .addAsServiceProvider(BridgeProvider.class.getName(), ItemMappers.PROVIDERS)
    )
    .overrideConfigKey("quarkus.datasource.db-kind", "h2")
    .overrideConfigKey("quarkus.datasource.jdbc.url", "jdbc:h2:mem:references;DB_CLOSE_DELAY=-1")
    .overrideConfigKey("quarkus.hibernate-orm.schema-management.strategy", "drop-and-create")
    .overrideConfigKey("quarkus.hibernate-orm.statistics", "true");

  @Inject
  Updater<ItemChanges, Item> items;

  @Inject
  EntityManager entityManager;

  @Test
  @DisplayName("the injected updater is bound to the EntityManager and moves an item with one UPDATE")
  void theInjectedMapperMakesTheReference() {
    assertThat(items.services()).containsExactly(EntityManager.class);
    assertThat(items.explain().toString()).isEqualTo(
      """
      ItemMappers.ITEMS changes an Item with an ItemChanges

        FIELD        CHANGED BY
        count        ItemChanges.count, if sent
        shelf        ItemChanges.shelf, as a Shelf by its id, made by EntityManager with no query

        NOT CHANGED  Item.id
        RUNS AS      generated code"""
    );
    final var ids = QuarkusTransaction.requiringNew().call(() -> {
      final var top = new Shelf("top");
      final var bottom = new Shelf("bottom");
      entityManager.persist(top);
      entityManager.persist(bottom);
      final var item = new Item();
      item.setCount(1);
      item.setShelf(top);
      entityManager.persist(item);
      return new long[] { bottom.getId(), item.getId() };
    });
    final var statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
    QuarkusTransaction.requiringNew().run(() -> {
      final var item = entityManager.find(Item.class, ids[1]);
      statistics.clear();
      items.update(item, new ItemChanges(ids[0], null));
      assertThat(Hibernate.isInitialized(item.getShelf())).as("the shelf is a reference").isFalse();
      entityManager.flush();
      assertThat(statistics.getEntityLoadCount()).as("nothing is loaded").isZero();
      assertThat(statistics.getPrepareStatementCount())
        .as("one query checks the referenced entity exists, and the other is the UPDATE")
        .isEqualTo(2);
    });
    final var shelf = QuarkusTransaction.requiringNew().call(() ->
      entityManager.find(Item.class, ids[1]).getShelf().getId()
    );
    assertThat(shelf).isEqualTo(ids[0]);
  }
}

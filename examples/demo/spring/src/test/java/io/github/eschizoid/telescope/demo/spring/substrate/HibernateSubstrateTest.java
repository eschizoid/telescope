package io.github.eschizoid.telescope.demo.spring.substrate;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.MetadataHolderProbe;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.hibernate.Hibernate;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.proxy.HibernateProxy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Telescope's runtime path over Hibernate's own classes: proxies, {@code PersistentBag}, {@code
 * PersistentSet}, {@code PersistentMap} and a value cycle Hibernate links. The order service's
 * entity mappers are generated bridges, which never reach this code, so these checks run over small
 * entities of their own, in a Hibernate session with no Spring around it. This module is the only
 * one in the build with Hibernate on its classpath.
 */
class HibernateSubstrateTest {

  private static SessionFactory sessions;

  @BeforeAll
  static void open() {
    final var registry = new StandardServiceRegistryBuilder()
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:substrate;DB_CLOSE_DELAY=-1")
      .applySetting("hibernate.hbm2ddl.auto", "create-drop")
      .build();
    sessions = new MetadataSources(registry)
      .addAnnotatedClass(Employee.class)
      .addAnnotatedClass(Shopper.class)
      .buildMetadata()
      .buildSessionFactory();
  }

  @AfterAll
  static void close() {
    sessions.close();
  }

  private static <T> T inSession(final Function<Session, T> work) {
    return sessions.fromTransaction(work::apply);
  }

  private static Long saveShopper() {
    return inSession(session -> {
      final var shopper = new Shopper();
      shopper.setName("Ada");
      shopper.getTags().addAll(List.of("vip", "newsletter"));
      shopper.getPreferences().putAll(Map.of("size", "M", "colour", "teal"));
      session.persist(shopper);
      return shopper.getId();
    });
  }

  @Test
  @DisplayName("a proxy unwraps to its persistent class, so the probe finds the holder generated for that class")
  void aProxyUnwrapsToItsPersistentClass() {
    final var id = saveShopper();
    inSession(session -> {
      final var proxy = session.getReference(Shopper.class, id);
      assertThat(proxy).isInstanceOf(HibernateProxy.class);
      assertThat(Hibernate.isInitialized(proxy)).isFalse();
      assertThat(Beans.persistentClassOf(proxy)).isEqualTo(Shopper.class);
      assertThat(Hibernate.isInitialized(proxy)).as("unwrapping does not load the row").isFalse();
      assertThat(MetadataHolderProbe.probeFor(Beans.persistentClassOf(proxy))).isPresent();
      assertThat(MetadataHolderProbe.probeFor(proxy.getClass())).as("no holder for the proxy subclass").isEmpty();
      return null;
    });
  }

  @Test
  @DisplayName("a path hops from records to beans through a sealed bridge, narrows to a case and reads a bean field")
  void aPathNarrowsAfterASealedBridgeHop() {
    final var purchase = new Purchase("P-1", new CardTender("4111111111111111", "Ada"));
    final Telescope<Purchase, String> cardNumber = Telescope.of(Purchase.class)
      .field(Purchase::tender)
      .then(TenderBridge.BRIDGE)
      .as(CardTenderEntity.class)
      .field(CardTenderEntity::getNumber);

    assertThat(cardNumber.find(purchase)).contains("4111111111111111");
    final var masked = cardNumber.update(purchase, number -> "**** " + number.substring(number.length() - 4));
    assertThat(masked.tender()).isEqualTo(new CardTender("**** 1111", "Ada"));

    final var cashCurrency = Telescope.of(Purchase.class)
      .field(Purchase::tender)
      .then(TenderBridge.BRIDGE)
      .as(CashTenderEntity.class)
      .field(CashTenderEntity::getCurrency);
    assertThat(cashCurrency.find(purchase)).isEmpty();
    assertThat(cashCurrency.update(purchase, currency -> "EUR")).isEqualTo(purchase);
    assertThat(TenderBridge.BRIDGE.read(new CashTender("GBP"))).isInstanceOf(CashTenderEntity.class);
  }
}

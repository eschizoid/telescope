package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.math.BigDecimal;
import java.util.function.Function;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.stat.Statistics;

/**
 * A Hibernate session factory over an in-memory database of orders, with statistics on, so a test
 * can count the statements a change issues.
 */
public final class Store implements AutoCloseable {

  private final SessionFactory sessions;

  private Store(final SessionFactory sessions) {
    this.sessions = sessions;
  }

  /** A store over a database of its own, named {@code name}. */
  public static Store open(final String name) {
    final var registry = new StandardServiceRegistryBuilder()
      .applySetting("hibernate.connection.url", "jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1")
      .applySetting("hibernate.hbm2ddl.auto", "create-drop")
      .applySetting("hibernate.generate_statistics", "true")
      .build();
    return new Store(
      new MetadataSources(registry)
        .addAnnotatedClass(Order.class)
        .addAnnotatedClass(OrderLine.class)
        .addAnnotatedClass(Customer.class)
        .addAnnotatedClass(Crate.class)
        .addAnnotatedClass(Slot.class)
        .addAnnotatedClass(Product.class)
        .addAnnotatedClass(Label.class)
        .addAnnotatedClass(Basket.class)
        .addAnnotatedClass(BasketItem.class)
        .addAnnotatedClass(Cart.class)
        .addAnnotatedClass(CartItem.class)
        .addAnnotatedClass(Shelf.class)
        .addAnnotatedClass(Parcel.class)
        .addAnnotatedClass(ParcelLine.class)
        .addAnnotatedClass(Hamper.class)
        .addAnnotatedClass(HamperLine.class)
        .addAnnotatedClass(Account.class)
        .addAnnotatedClass(Profile.class)
        .addAnnotatedClass(Ticket.class)
        .addAnnotatedClass(Delivery.class)
        .addAnnotatedClass(DeliveryItem.class)
        .addAnnotatedClass(Drum.class)
        .addAnnotatedClass(Hoop.class)
        .addAnnotatedClass(Rack.class)
        .addAnnotatedClass(Peg.class)
        .addAnnotatedClass(Depot.class)
        .addAnnotatedClass(Bin.class)
        .buildMetadata()
        .buildSessionFactory()
    );
  }

  /** Writes a crate with slots of quantity 1, 2 and 3; answers the crate's id and the slots'. */
  public long[] seedCrate() {
    return inSession(session -> {
      final var crate = new Crate();
      final var ids = new long[4];
      for (var i = 1; i <= 3; i++) {
        final var slot = new Slot();
        slot.setQuantity(i);
        slot.setCrate(crate);
        crate.getSlots().add(slot);
      }
      crate.getLabels().put("beta", "on");
      crate.getLabels().put("dark", "off");
      session.persist(crate);
      session.flush();
      ids[0] = crate.getId();
      for (final var slot : crate.getSlots()) ids[slot.getQuantity()] = slot.getId();
      return ids;
    });
  }

  /**
   * Runs {@code work} on the crate {@code id}, its slots loaded, in a session of its own, flushed
   * after it, the statistics counting only what the work and the flush issue.
   */
  public <T> T withCrate(final long id, final Function<Session, Function<Crate, T>> work) {
    return inSession(session -> {
      final var crate = session.find(Crate.class, id);
      crate.getSlots().size();
      crate.getLabels().size();
      statistics().clear();
      final var answer = work.apply(session).apply(crate);
      session.flush();
      return answer;
    });
  }

  /** The crate {@code id} as the database holds it, its slots loaded. */
  public Crate storedCrate(final long id) {
    return inSession(session -> {
      final var crate = session.find(Crate.class, id);
      crate.getSlots().size();
      crate.getLabels().size();
      return crate;
    });
  }

  /** Writes {@code count} products and a label; answers the label's id, then the products'. */
  public long[] seedProducts(final int count) {
    return inSession(session -> {
      final var label = new Label();
      label.setText("fragile");
      session.persist(label);
      final var products = new Product[count];
      for (var i = 0; i < count; i++) {
        products[i] = new Product();
        products[i].setName("p" + i);
        session.persist(products[i]);
      }
      session.flush();
      final var ids = new long[count + 1];
      ids[0] = label.getId();
      for (var i = 0; i < count; i++) ids[i + 1] = products[i].getId();
      return ids;
    });
  }

  /** Writes an empty basket; answers its id. */
  public long seedBasket() {
    return inSession(session -> {
      final var basket = new Basket();
      session.persist(basket);
      session.flush();
      return basket.getId();
    });
  }

  /** Writes an empty parcel and an empty hamper; answers their ids. */
  public long[] seedParcels() {
    return inSession(session -> {
      final var parcel = new Parcel();
      final var hamper = new Hamper();
      session.persist(parcel);
      session.persist(hamper);
      session.flush();
      return new long[] { parcel.getId(), hamper.getId() };
    });
  }

  /** Writes two customers and an order of ada's with lines 1, 2 and 3; answers the ids. */
  public long[] seed() {
    return inSession(session -> {
      final var ada = new Customer();
      ada.setName("ada");
      final var bo = new Customer();
      bo.setName("bo");
      session.persist(ada);
      session.persist(bo);
      final var order = new Order();
      order.setNumber("A-1");
      order.setAddress("1 Main St");
      order.setCustomer(ada);
      for (var i = 1; i <= 3; i++) {
        final var line = new OrderLine();
        line.setSku(i == 1 ? "mug" : "tea");
        line.setQuantity(i);
        line.setUnitPrice(new BigDecimal(i == 1 ? "4.50" : "3.00"));
        line.setOrder(order);
        order.getLines().add(line);
      }
      session.persist(order);
      session.flush();
      return new long[] {
        order.getId(),
        order.getLines().get(0).getId(),
        order.getLines().get(1).getId(),
        order.getLines().get(2).getId(),
        ada.getId(),
        bo.getId(),
      };
    });
  }

  /**
   * Runs {@code work} on the order {@code id}, its lines loaded, in a session of its own, flushed
   * after it, the statistics counting only what the work and the flush issue.
   */
  public <T> T withOrder(final long id, final Function<Session, Function<Order, T>> work) {
    return inSession(session -> {
      final var order = session.find(Order.class, id);
      order.getLines().size();
      statistics().clear();
      final var answer = work.apply(session).apply(order);
      session.flush();
      return answer;
    });
  }

  /** The order {@code id} as the database holds it, its lines loaded. */
  public Order stored(final long id) {
    return inSession(session -> {
      final var order = session.find(Order.class, id);
      order.getLines().size();
      order.getCustomer().getName();
      return order;
    });
  }

  /** The work's answer, from a session and transaction of its own. */
  public <T> T inSession(final Function<Session, T> work) {
    return sessions.fromTransaction(work::apply);
  }

  /** The factory's statistics. */
  public Statistics statistics() {
    return sessions.getStatistics();
  }

  @Override
  public void close() {
    sessions.close();
  }
}

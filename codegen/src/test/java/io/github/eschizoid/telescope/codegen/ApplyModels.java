package io.github.eschizoid.telescope.codegen;

import javax.tools.JavaFileObject;

/**
 * Two models a mapper of {@code apply(...).to(...)} is tested on, as sources: a player's profile
 * kept in a {@code HashMap}, with no order and no database, and a shop of plain beans whose order
 * holds lines. Each holds its mappers and a class of scenarios, static methods returning what they
 * saw as text, so both columns run the same code.
 */
final class ApplyModels {

  private ApplyModels() {}

  static JavaFileObject[] game() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "game.Profile",
        """
        package game;

        import java.util.ArrayList;
        import java.util.List;

        public class Profile {
          private String id;
          private String name;
          private String bio;
          private int level;
          private Settings settings;
          private List<String> badges = new ArrayList<>();

          public String getId() { return id; }
          public void setId(String id) { this.id = id; }
          public String getName() { return name; }
          public void setName(String name) { this.name = name; }
          public String getBio() { return bio; }
          public void setBio(String bio) { this.bio = bio; }
          public int getLevel() { return level; }
          public void setLevel(int level) { this.level = level; }
          public Settings getSettings() { return settings; }
          public void setSettings(Settings settings) { this.settings = settings; }
          public List<String> getBadges() { return badges; }
          public void setBadges(List<String> badges) { this.badges = badges; }

          @Override
          public String toString() {
            return id + " " + name + " bio=" + bio + " level=" + level + " settings=" + settings + " badges=" + badges;
          }
        }
        """
      ),
      ProcessorHarness.source(
        "game.Settings",
        """
        package game;

        public class Settings {
          private String theme;
          private boolean sound;

          public String getTheme() { return theme; }
          public void setTheme(String theme) { this.theme = theme; }
          public boolean isSound() { return sound; }
          public void setSound(boolean sound) { this.sound = sound; }

          @Override
          public String toString() { return theme + "/" + (sound ? "sound" : "quiet"); }
        }
        """
      ),
      ProcessorHarness.source(
        "game.ProfileChanges",
        """
        package game;

        import java.util.List;

        public record ProfileChanges(String name, String bio, SettingsChanges settings, List<String> badges) {}
        """
      ),
      ProcessorHarness.source(
        "game.SettingsChanges",
        """
        package game;

        public record SettingsChanges(String theme, Boolean sound) {}
        """
      ),
      ProcessorHarness.source(
        "game.ProfileMappers",
        """
        package game;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import io.github.eschizoid.telescope.conversion.Updater;

        public interface ProfileMappers {
          Updater<ProfileChanges, Profile> PROFILE_CHANGES = apply(ProfileChanges.class)
            .to(Profile.class)
            .protect(Profile::getId, Profile::getLevel);
        }
        """
      ),
      ProcessorHarness.source(
        "game.Scenarios",
        """
        package game;

        import java.util.HashMap;
        import java.util.List;
        import java.util.Map;

        public final class Scenarios {

          private Scenarios() {}

          /** The profiles, kept in a map by id. */
          private static Map<String, Profile> profiles() {
            final var profiles = new HashMap<String, Profile>();
            final var ada = new Profile();
            ada.setId("p1");
            ada.setName("Ada");
            ada.setBio("plays chess");
            ada.setLevel(7);
            final var settings = new Settings();
            settings.setTheme("dark");
            settings.setSound(true);
            ada.setSettings(settings);
            ada.getBadges().add("first win");
            profiles.put("p1", ada);
            return profiles;
          }

          private static String updated(final ProfileChanges changes) {
            final var profiles = profiles();
            final var held = profiles.get("p1");
            final var back = ProfileMappers.PROFILE_CHANGES.update(held, changes);
            return (back == held ? "same " : "copy ") + profiles.get("p1");
          }

          private static String replaced(final ProfileChanges changes) {
            final var profiles = profiles();
            final var held = profiles.get("p1");
            try {
              final var back = ProfileMappers.PROFILE_CHANGES.replace(held, changes);
              return (back == held ? "same " : "copy ") + profiles.get("p1");
            } catch (final RuntimeException e) {
              return e.getMessage() + " | " + profiles.get("p1");
            }
          }

          public static String updateName() {
            return updated(new ProfileChanges("Ada L.", null, null, null));
          }

          public static String updateTheme() {
            return updated(new ProfileChanges(null, null, new SettingsChanges("light", null), null));
          }

          public static String updateEmptyBadges() {
            return updated(new ProfileChanges(null, null, null, List.of()));
          }

          public static String updateBadges() {
            return updated(new ProfileChanges(null, null, null, List.of("ten wins")));
          }

          public static String updateSettingsWhereNone() {
            final var profiles = profiles();
            final var held = profiles.get("p1");
            held.setSettings(null);
            ProfileMappers.PROFILE_CHANGES.update(held, new ProfileChanges(null, null, new SettingsChanges("light", null), null));
            return held.toString();
          }

          public static String replaceWithTheHeldBadges() {
            final var held = profiles().get("p1");
            ProfileMappers.PROFILE_CHANGES.replace(held, new ProfileChanges("Ada L.", null, null, held.getBadges()));
            ProfileMappers.PROFILE_CHANGES.update(held, new ProfileChanges(null, null, null, held.getBadges()));
            return held.toString();
          }

          public static String updateBadgesHeldUnmodifiable() {
            final var held = profiles().get("p1");
            held.setBadges(List.of());
            ProfileMappers.PROFILE_CHANGES.update(held, new ProfileChanges(null, null, null, List.of("ten wins")));
            return held.toString();
          }

          public static String replaceAll() {
            return replaced(new ProfileChanges("Ada L.", null, new SettingsChanges("light", false), List.of()));
          }

          public static String replaceRefusesNullSound() {
            return replaced(new ProfileChanges("Ada L.", "new bio", new SettingsChanges("light", null), null));
          }
        }
        """
      ),
    };
  }

  static JavaFileObject[] guild() {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "guild.Guild",
        """
        package guild;

        import java.util.ArrayList;
        import java.util.List;

        public class Guild {
          private String name;
          private List<Quest> quests = new ArrayList<>();
          public String getName() { return name; }
          public void setName(String name) { this.name = name; }
          public List<Quest> getQuests() { return quests; }
          public void setQuests(List<Quest> quests) { this.quests = quests; }
        }
        """
      ),
      ProcessorHarness.source(
        "guild.Quest",
        """
        package guild;

        public class Quest {
          private Long id;
          private Reward reward;
          public Long getId() { return id; }
          public void setId(Long id) { this.id = id; }
          public Reward getReward() { return reward; }
          public void setReward(Reward reward) { this.reward = reward; }
        }
        """
      ),
      ProcessorHarness.source(
        "guild.Reward",
        """
        package guild;

        public class Reward {
          private int points;
          public int getPoints() { return points; }
          public void setPoints(int points) { this.points = points; }
        }
        """
      ),
      ProcessorHarness.source(
        "guild.Changes",
        """
        package guild;

        import java.util.List;

        public final class Changes {
          private Changes() {}
          public record GuildChanges(String name, List<QuestChanges> quests) {}
          public record QuestChanges(Long id, RewardChanges reward) {}
          public record RewardChanges(Integer points) {}
        }
        """
      ),
      ProcessorHarness.source(
        "guild.GuildMappers",
        """
        package guild;

        import static io.github.eschizoid.telescope.Telescope.apply;

        import guild.Changes.GuildChanges;
        import guild.Changes.QuestChanges;
        import io.github.eschizoid.telescope.conversion.Updater;

        public interface GuildMappers {
          Updater<QuestChanges, Quest> QUEST = apply(QuestChanges.class).to(Quest.class).matching(Quest::getId);

          Updater<GuildChanges, Guild> GUILD_CHANGES = apply(GuildChanges.class).to(Guild.class).each(Guild::getQuests, QUEST);
        }
        """
      ),
      ProcessorHarness.source(
        "guild.Scenarios",
        """
        package guild;

        import guild.Changes.GuildChanges;
        import guild.Changes.QuestChanges;
        import guild.Changes.RewardChanges;
        import java.util.List;

        public final class Scenarios {
          private Scenarios() {}

          public static String replaceNullPoints() {
            final var guild = new Guild();
            guild.setName("owls");
            final var quest = new Quest();
            quest.setId(1L);
            final var reward = new Reward();
            reward.setPoints(5);
            quest.setReward(reward);
            guild.getQuests().add(quest);
            try {
              GuildMappers.GUILD_CHANGES.replace(guild, new GuildChanges("hawks", List.of(new QuestChanges(1L, new RewardChanges(null)))));
              return "nothing was refused";
            } catch (final RuntimeException e) {
              return e.getMessage() + " | " + guild.getName() + " " + reward.getPoints();
            }
          }
        }
        """
      ),
    };
  }

  static JavaFileObject[] shop(final String lineWords) {
    return new JavaFileObject[] {
      ProcessorHarness.source(
        "shop.Order",
        """
        package shop;

        import java.util.ArrayList;
        import java.util.List;

        public class Order {
          private String number;
          private String customer;
          private Long version = 3L;
          private String address;
          private String deliveryNote;
          private List<OrderLine> lines = new ArrayList<>();

          public String getNumber() { return number; }
          public void setNumber(String number) { this.number = number; }
          public String getCustomer() { return customer; }
          public void setCustomer(String customer) { this.customer = customer; }
          public Long getVersion() { return version; }
          public String getAddress() { return address; }
          public void setAddress(String address) { this.address = address; }
          public String getDeliveryNote() { return deliveryNote; }
          public void setDeliveryNote(String deliveryNote) { this.deliveryNote = deliveryNote; }
          public List<OrderLine> getLines() { return lines; }
          public void setLines(List<OrderLine> lines) { this.lines = lines; }

          @Override
          public String toString() {
            return number + " " + customer + " v" + version + " " + address + " note=" + deliveryNote + " " + lines;
          }
        }
        """
      ),
      ProcessorHarness.source(
        "shop.OrderLine",
        """
        package shop;

        import java.math.BigDecimal;

        public class OrderLine {
          private Long id;
          private String sku;
          private int quantity;
          private BigDecimal unitPrice;

          public static long idReads;
          public Long getId() { idReads++; return id; }
          public void setId(Long id) { this.id = id; }
          public String getSku() { return sku; }
          public void setSku(String sku) { this.sku = sku; }
          public int getQuantity() { return quantity; }
          public void setQuantity(int quantity) { this.quantity = quantity; }
          public BigDecimal getUnitPrice() { return unitPrice; }
          public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }

          @Override
          public String toString() { return id + ":" + sku + "x" + quantity + "@" + unitPrice; }
        }
        """
      ),
      ProcessorHarness.source(
        "shop.LineEdit",
        "package shop;\npublic record LineEdit(Long id, String sku, Integer quantity) {}\n"
      ),
      ProcessorHarness.source(
        "shop.OrderChanges",
        "package shop;\nimport java.util.List;\npublic record OrderChanges(String address, String deliveryNote, List<LineEdit> lines) {}\n"
      ),
      ProcessorHarness.source(
        "shop.PlaceOrder",
        "package shop;\nimport java.util.List;\npublic record PlaceOrder(String customer, String address, String deliveryNote, List<LineEdit> lines) {}\n"
      ),
      ProcessorHarness.source(
        "shop.Catalog",
        """
        package shop;

        import java.math.BigDecimal;
        import java.util.Map;

        public class Catalog {
          private final Map<String, BigDecimal> prices = Map.of("mug", new BigDecimal("4.50"), "tea", new BigDecimal("3.00"));
          public BigDecimal price(LineEdit line) {
            if ("none".equals(line.sku())) throw new IllegalArgumentException("the catalog has no none");
            return line.sku() == null ? null : prices.get(line.sku());
          }
        }
        """
      ),
      ProcessorHarness.source(
        "shop.Numbers",
        "package shop;\npublic class Numbers {\n  private int next = 100;\n  public String next() { return \"A-\" + next++; }\n}\n"
      ),
      ProcessorHarness.source(
        "shop.OrderMappers",
        """
          package shop;

          import static io.github.eschizoid.telescope.Telescope.apply;
          import static io.github.eschizoid.telescope.Telescope.map;

          import io.github.eschizoid.telescope.conversion.Updater;
          import io.github.eschizoid.telescope.conversion.ForwardMapper;

          public interface OrderMappers {
            Updater<LineEdit, OrderLine> ORDER_LINE = apply(LineEdit.class)
              .to(OrderLine.class)
          """ +
          lineWords +
          """
              ;

            ForwardMapper<PlaceOrder, Order> NEW_ORDER = map(PlaceOrder.class)
              .to(Order.class)
              .set(Order::getNumber)
              .using(Numbers::next)
              .each(Order::getLines, ORDER_LINE);

            Updater<OrderChanges, Order> ORDER_CHANGES = apply(OrderChanges.class)
              .to(Order.class)
              .each(Order::getLines, ORDER_LINE)
              .protect(Order::getNumber, Order::getCustomer, Order::getVersion);
          }
          """
      ),
      ProcessorHarness.source(
        "shop.Scenarios",
        """
        package shop;

        import java.math.BigDecimal;
        import java.util.List;

        public final class Scenarios {

          private Scenarios() {}

          private static final Catalog CATALOG = new Catalog();

          /** An order with lines 1, 2 and 3. */
          private static Order order() {
            final var order = new Order();
            order.setNumber("A-1");
            order.setCustomer("ada");
            order.setAddress("1 Main St");
            for (var i = 1; i <= 3; i++) {
              final var line = new OrderLine();
              line.setId((long) i);
              line.setSku(i == 1 ? "mug" : "tea");
              line.setQuantity(i);
              line.setUnitPrice(new BigDecimal(i + ".00"));
              order.getLines().add(line);
            }
            return order;
          }

          private static String updated(final OrderChanges changes) {
            final var order = order();
            final var lines = order.getLines();
            try {
              final var back = BOUND.update(order, changes);
              return (back == order ? "same " : "copy ") + (order.getLines() == lines ? "" : "new list ") + order;
            } catch (final RuntimeException e) {
              return e.getMessage() + " | " + order;
            }
          }

          private static String replaced(final OrderChanges changes) {
            final var order = order();
            try {
              BOUND.replace(order, changes);
              return order.toString();
            } catch (final RuntimeException e) {
              return e.getMessage() + " | " + order;
            }
          }

          public static String pinned() {
            return updated(new OrderChanges(null, null, List.of(new LineEdit(2L, null, 9))));
          }

          public static String beanRefusesNewLine() {
            return replaced(new OrderChanges("2 Side St", "ring", List.of(new LineEdit(2L, "tea", 5), new LineEdit(null, "none", 1))));
          }

          public static String updateIntoUnmodifiableLines() {
            final var order = order();
            order.setLines(List.copyOf(order.getLines()));
            BOUND.update(order, new OrderChanges("2 Side St", null, List.of(new LineEdit(2L, null, 9), new LineEdit(null, "mug", 1))));
            return order.toString();
          }

          public static String updateNullLine() {
            return updated(new OrderChanges("2 Side St", null, java.util.Arrays.asList(new LineEdit(2L, null, 9), null)));
          }

          /** How many times OrderLine.getId is read updating {@code lines} matched lines. */
          public static long keyReads(final int lines) {
            final var order = new Order();
            final var sent = new java.util.ArrayList<LineEdit>();
            for (var i = 0; i < lines; i++) {
              final var line = new OrderLine();
              line.setId((long) i);
              order.getLines().add(line);
              sent.add(new LineEdit((long) i, null, 2));
            }
            OrderLine.idReads = 0;
            BOUND.update(order, new OrderChanges(null, null, sent));
            return OrderLine.idReads;
          }

          public static String keyReadsGrowLinearly() {
            final var thousand = keyReads(1_000);
            final var twoThousand = keyReads(2_000);
            return twoThousand == 2 * thousand ? "linear" : thousand + " then " + twoThousand;
          }

          private static final io.github.eschizoid.telescope.conversion.Updater<OrderChanges, Order> BOUND =
            OrderMappers.ORDER_CHANGES.services().isEmpty() ? OrderMappers.ORDER_CHANGES : OrderMappers.ORDER_CHANGES.with(CATALOG);

          public static String keepsNoReference() throws InterruptedException {
            var order = order();
            var changes = new OrderChanges("2 Side St", null, List.of(new LineEdit(2L, null, 9), new LineEdit(null, "mug", 1)));
            final var held = new java.lang.ref.WeakReference<>(order);
            final var sent = new java.lang.ref.WeakReference<>(changes);
            BOUND.update(order, changes);
            order = null;
            changes = null;
            for (var i = 0; i < 100 && (held.get() != null || sent.get() != null); i++) {
              System.gc();
              Thread.sleep(10);
            }
            return held.get() == null && sent.get() == null ? "released" : "kept";
          }

          /** Lines 1 Bag, 2 Pen and 3 Cup, held, as the guide pictures them. */
          private static Order pictured() {
            final var order = new Order();
            final var skus = List.of("Bag", "Pen", "Cup");
            for (var i = 1; i <= 3; i++) {
              final var line = new OrderLine();
              line.setId((long) i);
              line.setSku(skus.get(i - 1));
              line.setQuantity(i);
              order.getLines().add(line);
            }
            return order;
          }

          private static String row(final Order order) {
            final var cells = new java.util.ArrayList<String>();
            for (final var line : order.getLines()) {
              cells.add(line.getId() + (line.getSku() == null ? "" : " " + line.getSku()) + " \u00d7" + line.getQuantity());
            }
            return String.join("     ", cells);
          }

          /** The guide's picture: lines: [{id: 2, quantity: 9}] sent to update, then to replace. */
          public static String picture() {
            final var changes = new OrderChanges(null, null, List.of(new LineEdit(2L, null, 9)));
            final var updated = pictured();
            BOUND.update(updated, changes);
            final var replaced = pictured();
            BOUND.replace(replaced, changes);
            return row(updated) + " | " + row(replaced);
          }

          public static String replaceNullQuantity() {
            return replaced(new OrderChanges(null, null, List.of(new LineEdit(2L, "pen", null))));
          }

          public static String updateLeavesUsingAlone() {
            return updated(new OrderChanges(null, null, List.of(new LineEdit(2L, "mug", null))));
          }

          public static String updateAddsLine() {
            return updated(new OrderChanges("2 Side St", null, List.of(new LineEdit(null, "mug", 2))));
          }

          public static String updateEmptyLines() {
            return updated(new OrderChanges(null, null, List.of()));
          }

          public static String updateUnknownKey() {
            return updated(new OrderChanges("2 Side St", null, List.of(new LineEdit(7L, null, 1))));
          }

          public static String updateKeyTwice() {
            return updated(new OrderChanges("2 Side St", null, List.of(new LineEdit(2L, null, 1), new LineEdit(2L, null, 5))));
          }

          public static String updateHeldKeyTwice() {
            final var order = order();
            order.getLines().get(2).setId(2L);
            try {
              BOUND.update(order, new OrderChanges("2 Side St", null, List.of(new LineEdit(1L, null, 4))));
              return order.toString();
            } catch (final RuntimeException e) {
              return e.getMessage() + " | " + order;
            }
          }

          public static String replaceLines() {
            return replaced(new OrderChanges("2 Side St", null, List.of(new LineEdit(2L, "mug", 9), new LineEdit(null, "tea", 1))));
          }

          public static String newOrder() {
            return String.valueOf(
              OrderMappers.NEW_ORDER.with(new Numbers(), CATALOG).forward(new PlaceOrder("bo", "3 Oak St", "ring twice", List.of(new LineEdit(null, "mug", 2))))
            );
          }

          public static String unbound() {
            try {
              OrderMappers.ORDER_CHANGES.update(order(), new OrderChanges(null, null, null));
              return "nothing was refused";
            } catch (final RuntimeException e) {
              return e.getMessage();
            }
          }

          public static String services() {
            return OrderMappers.ORDER_CHANGES.services().toString();
          }

          public static String runs() {
            return OrderMappers.ORDER_CHANGES.explain().declared().orElseThrow().runs().toString();
          }
        }
        """
      ),
    };
  }
}

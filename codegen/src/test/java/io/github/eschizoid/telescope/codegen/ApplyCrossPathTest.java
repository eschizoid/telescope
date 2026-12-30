package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Each rule of {@code apply(...).to(...)} on both paths: the profile and the shop compiled with no
 * processor and with the telescope processor, every scenario run in both and held to one answer.
 */
class ApplyCrossPathTest {

  private static ApplyColumns game;
  private static ApplyColumns shop;
  private static ApplyColumns priceEachTime;

  @BeforeAll
  static void compile() {
    game = new ApplyColumns(ApplyModels.game());
    shop = new ApplyColumns(
      ApplyModels.shop(
        "    .matching(OrderLine::getId)\n    .setOnce(OrderLine::getUnitPrice)\n    .fromService(Catalog::price)\n"
      )
    );
    priceEachTime = new ApplyColumns(
      ApplyModels.shop(
        "    .matching(OrderLine::getId)\n    .set(OrderLine::getUnitPrice)\n    .fromService(Catalog::price)\n"
      )
    );
  }

  /** What {@code scenario} of {@code type} gives, the same in both columns. */
  private static String both(final ApplyColumns columns, final String type, final String scenario) {
    final var runtime = ApplyColumns.run(columns.runtime, type, scenario);
    final var generated = ApplyColumns.run(columns.generated, type, scenario);
    assertEquals(runtime, generated, scenario + ": the runtime path and the generated code agree");
    return runtime;
  }

  @Test
  @DisplayName("the processor generates the profile's code, and each column runs its own path")
  void eachColumnRunsItsPath() {
    assertTrue(
      game.processed.generated().containsKey("game.ProfileMappers_PROFILE_CHANGES"),
      game.processed.generated().keySet()::toString
    );
    assertEquals("RUNTIME", ApplyColumns.run(shop.runtime, "shop.Scenarios", "runs"));
    assertEquals("GENERATED", ApplyColumns.run(shop.generated, "shop.Scenarios", "runs"));
  }

  @Test
  @DisplayName(
    "an order with lines 1, 2 and 3, updated with lines: [{id: 2, quantity: 9}], changes only line 2's quantity"
  )
  void pinnedRequest() {
    assertEquals(
      "same A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax9@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "pinned")
    );
  }

  @Test
  @DisplayName("an update writes only what was sent, at every depth, and returns the same profile")
  void updateWritesWhatWasSent() {
    assertEquals(
      "same p1 Ada L. bio=plays chess level=7 settings=dark/sound badges=[first win]",
      both(game, "game.Scenarios", "updateName")
    );
    assertEquals(
      "same p1 Ada bio=plays chess level=7 settings=light/sound badges=[first win]",
      both(game, "game.Scenarios", "updateTheme")
    );
    // An empty list of values was sent, and empties the held one; a null was not sent.
    assertEquals(
      "same p1 Ada bio=plays chess level=7 settings=dark/sound badges=[]",
      both(game, "game.Scenarios", "updateEmptyBadges")
    );
    assertEquals(
      "same p1 Ada bio=plays chess level=7 settings=dark/sound badges=[ten wins]",
      both(game, "game.Scenarios", "updateBadges")
    );
    assertEquals(
      "p1 Ada bio=plays chess level=7 settings=light/quiet badges=[first win]",
      both(game, "game.Scenarios", "updateSettingsWhereNone")
    );
  }

  @Test
  @DisplayName("a replace writes everything, a null included, and a protected property stays")
  void replaceWritesEverything() {
    assertEquals(
      "same p1 Ada L. bio=null level=7 settings=light/quiet badges=[]",
      both(game, "game.Scenarios", "replaceAll")
    );
  }

  @Test
  @DisplayName("a replace sending null for a primitive is refused before anything is written")
  void replaceRefusesNullPrimitive() {
    assertEquals(
      "ProfileMappers.PROFILE_CHANGES could not change the Profile: settings.sound is missing" +
        " | p1 Ada bio=plays chess level=7 settings=dark/sound badges=[first win]",
      both(game, "game.Scenarios", "replaceRefusesNullSound")
    );
  }

  @Test
  @DisplayName("an update leaves a property setOnce writes as it is, even where what the bean reads was sent")
  void updateLeavesSetOnceAlone() {
    assertEquals(
      "same A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:mugx2@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "updateLeavesUsingAlone")
    );
  }

  @Test
  @DisplayName("set(...).fromService(...) writes on every change: an update asks the bean again for a held line")
  void setFromServiceRunsOnUpdate() {
    assertEquals(
      "same A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:mugx2@4.50, 3:teax3@3.00]",
      both(priceEachTime, "shop.Scenarios", "updateLeavesUsingAlone")
    );
  }

  @Test
  @DisplayName("a line with no key is added, built whole; the held lines not sent stay")
  void updateAddsLine() {
    assertEquals(
      "same A-1 ada v3 2 Side St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00, null:mugx2@4.50]",
      both(shop, "shop.Scenarios", "updateAddsLine")
    );
  }

  @Test
  @DisplayName("an empty list changes nothing")
  void emptyListChangesNothing() {
    assertEquals(
      "same A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "updateEmptyLines")
    );
  }

  @Test
  @DisplayName(
    "a replace makes the list sent the list, removing held lines not sent, in the collection held; a held line keeps" +
      " the price setOnce gave it"
  )
  void replaceMakesTheList() {
    assertEquals(
      "A-1 ada v3 2 Side St note=null [2:mugx9@2.00, null:teax1@3.00]",
      both(shop, "shop.Scenarios", "replaceLines")
    );
  }

  @Test
  @DisplayName("a sent key the order holds no line of is refused as a refused value, and nothing is written")
  void unknownKeyRefused() {
    assertEquals(
      "OrderMappers.ORDER_CHANGES could not change the Order: lines[0].id is unknown" +
        " | A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "updateUnknownKey")
    );
  }

  @Test
  @DisplayName("a key sent twice, and two held lines of one key, are refused before anything is written")
  void duplicateKeysRefused() {
    assertEquals(
      "OrderMappers.ORDER_CHANGES could not change the Order: lines[1].id is sent twice, also as lines[0].id" +
        " | A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "updateKeyTwice")
    );
    assertEquals(
      "OrderMappers.ORDER_CHANGES cannot match in Order.lines: it holds two OrderLine whose id is 2; nothing was written | A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 2:teax3@3.00]",
      both(shop, "shop.Scenarios", "updateHeldKeyTwice")
    );
  }

  @Test
  @DisplayName("the line mapper of a change makes the new lines of a new order")
  void newOrderUsesTheLineMapper() {
    assertEquals("A-100 bo v3 3 Oak St note=ring twice [null:mugx2@4.50]", both(shop, "shop.Scenarios", "newOrder"));
  }

  @Test
  @DisplayName("the mapper needs the services of the line mapper it names, and refuses to run unbound")
  void servicesOfTheLines() {
    assertEquals("[class shop.Catalog]", both(shop, "shop.Scenarios", "services"));
    assertTrue(both(shop, "shop.Scenarios", "unbound").contains("Catalog"));
  }

  @Test
  @DisplayName("an update through a line mapper with no matching is refused, naming the line to add")
  void updateWithoutMatchingRefused() {
    final var unkeyed = new ApplyColumns(ApplyModels.shop("    .protect(OrderLine::getUnitPrice)\n"));
    assertEquals(
      "OrderMappers.ORDER_CHANGES cannot update Order.lines: OrderMappers.ORDER_LINE has no matching(...), so nothing says which held OrderLine a sent LineEdit means\n" +
        "\n" +
        "  WRITE  .matching(OrderLine::getId)\n" +
        "         in OrderMappers.ORDER_LINE\n" +
        "  OR     replace in place of update\n" +
        "         it writes every element anew | A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00]",
      both(unkeyed, "shop.Scenarios", "pinned")
    );
  }

  @Test
  @DisplayName("a change sending the very collection the object holds reads it before anything is cleared")
  void theHeldCollectionSentIsKept() {
    assertEquals(
      "p1 Ada L. bio=null level=7 settings=null badges=[first win]",
      both(game, "game.Scenarios", "replaceWithTheHeldBadges")
    );
  }

  @Test
  @DisplayName("a held collection nothing can change is given up for a new one through the setter, as into does")
  void anUnmodifiableHeldCollectionIsReplaced() {
    assertEquals(
      "p1 Ada bio=plays chess level=7 settings=dark/sound badges=[ten wins]",
      both(game, "game.Scenarios", "updateBadgesHeldUnmodifiable")
    );
    assertEquals(
      "A-1 ada v3 2 Side St note=null [1:mugx1@1.00, 2:teax9@2.00, 3:teax3@3.00, null:mugx1@4.50]",
      both(shop, "shop.Scenarios", "updateIntoUnmodifiableLines")
    );
  }

  @Test
  @DisplayName(
    "a bean that throws for a new line leaves the order as it was: every bean is asked before the first write"
  )
  void aBeanThrowingWritesNothing() {
    assertEquals(
      "the catalog has no none | A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "beanRefusesNewLine")
    );
  }

  @Test
  @DisplayName("a null sent among the lines is refused as a refused value, naming where it was sent")
  void aNullLineIsRefused() {
    assertEquals(
      "OrderMappers.ORDER_CHANGES could not change the Order: lines[1] is missing" +
        " | A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "updateNullLine")
    );
  }

  @Test
  @DisplayName("matching reads each key a fixed number of times, so twice the lines read the keys twice as often")
  void matchingStaysLinear() {
    assertEquals("linear", both(shop, "shop.Scenarios", "keyReadsGrowLinearly"));
  }

  @Test
  @DisplayName("an updater keeps no reference to the held or the sent object once update returns")
  void keepsNoReference() {
    assertEquals("released", both(shop, "shop.Scenarios", "keepsNoReference"));
  }

  @Test
  @DisplayName("a value an element refuses is named where the client sent it, two levels deep")
  void anElementsRefusalNamesWhereItWasSent() {
    assertEquals(
      "OrderMappers.ORDER_CHANGES could not change the Order: lines[0].quantity is missing" +
        " | A-1 ada v3 1 Main St note=null [1:mugx1@1.00, 2:teax2@2.00, 3:teax3@3.00]",
      both(shop, "shop.Scenarios", "replaceNullQuantity")
    );
    final var guild = new ApplyColumns(ApplyModels.guild());
    assertEquals(
      "GuildMappers.GUILD_CHANGES could not change the Guild: quests[0].reward.points is missing | owls 5",
      both(guild, "guild.Scenarios", "replaceNullPoints")
    );
  }

  @Test
  @DisplayName(
    "the guide's picture: update keeps the lines not sent and what line 2 did not send; replace keeps line 2 alone"
  )
  void theGuidesPicture() {
    assertEquals(
      "1 Bag \u00d71     2 Pen \u00d79     3 Cup \u00d73 | 2 \u00d79",
      both(shop, "shop.Scenarios", "picture")
    );
  }
}

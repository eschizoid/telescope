package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.shop.ReadmeTest.ROOT;
import static io.github.eschizoid.telescope.shop.ReadmeTest.SHOP;
import static io.github.eschizoid.telescope.shop.ReadmeTest.squashed;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * docs/mapstruct-migration.md held to the shop: every Java block, MapStruct's and telescope's, is
 * code the shop compiles in one build, and MigrationTest runs both on the same input.
 */
class MigrationGuideTest {

  @Test
  @DisplayName("every Java block of the migration guide is code the shop or its tests compile, in order")
  void everyJavaBlockIsCompiled() throws IOException {
    final var guide = Files.readString(ROOT.resolve("docs/mapstruct-migration.md"));
    MappingGuideTest.assertBlocksCompiled(guide, "docs/mapstruct-migration.md");
    assertThat(MappingGuideTest.fences(guide, "text")).isEmpty();
  }

  @Test
  @DisplayName("each telescope word in the table of the README's shop is one the shop's mappers write")
  void theShopsTableUsesTheShopsWords() throws IOException {
    final var guide = Files.readString(ROOT.resolve("docs/mapstruct-migration.md"));
    final var section = guide.substring(guide.indexOf("## The README's shop, word for word"));
    final var table = section.substring(0, section.indexOf("\n\n", section.indexOf("\n|")));
    final var mappers =
      squashed(Files.readString(SHOP.resolve("OrderMappers.java"))) +
      squashed(Files.readString(SHOP.resolve("ShippingMappers.java")));
    var words = 0;
    for (final var row : table.lines().toList()) {
      final var cells = row.split("\\|");
      if (cells.length < 3) continue;
      final var telescope = cells[2].strip();
      if (!telescope.startsWith("`.")) continue;
      words++;
      assertThat(mappers).as("the shop's mappers have no %s", telescope).contains(squashed(telescope.replace("`", "")));
    }
    assertThat(words).isEqualTo(7);
  }

  @Test
  @DisplayName("the MapStruct lines the guide adds to a build are the ones the shop's build adds")
  void theBuildLinesAreTheShops() throws IOException {
    final var guide = Files.readString(ROOT.resolve("docs/mapstruct-migration.md"));
    final var build = Files.readString(ROOT.resolve("spring-boot-starter/build.gradle.kts"));
    for (final var coordinate : new String[] {
      "org.mapstruct:mapstruct:1.6.3",
      "org.mapstruct:mapstruct-processor:1.6.3",
    }) {
      assertThat(guide).contains("\"" + coordinate + "\"");
      assertThat(build).contains("\"" + coordinate + "\"");
    }
  }
}

package io.github.eschizoid.telescope.shop.profiles;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.shop.GuidePage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The guide's profile: nested objects by their properties, a map by its keys, a list of values
 * whole.
 */
class ProfilesGuideTest {

  private static final String STEP = "## Nested objects, maps and lists of values";

  private static Profile aProfile() {
    final var settings = new Settings();
    settings.setTheme("dark");
    settings.setSound(true);
    final var profile = new Profile();
    profile.setId("p1");
    profile.setLevel(7);
    profile.setSettings(settings);
    profile.setFlags(new LinkedHashMap<>());
    profile.getFlags().put("beta", "on");
    profile.getFlags().put("dark", "off");
    profile.setBadges(new ArrayList<>(List.of("early", "gold")));
    return profile;
  }

  @Test
  @DisplayName(
    "the theme changes and the sound stays, a map merges by key, and a list of values is the one sent, an empty one" +
      " included"
  )
  void eachKindFollowsTheRuleTheGuideGives() throws IOException {
    final var themed = ProfileMappers.PROFILE_CHANGES.update(
      aProfile(),
      new ProfileChanges(null, new SettingsChanges("light", null), null, null)
    );
    assertThat(themed.getSettings().getTheme()).isEqualTo("light");
    assertThat(themed.getSettings().isSound()).isTrue();
    final var flagged = ProfileMappers.PROFILE_CHANGES.update(
      aProfile(),
      new ProfileChanges(null, null, Map.of("dark", "on"), List.of("silver"))
    );
    GuidePage.assertSays("`{beta=on, dark=off}` sent `{\"dark\": \"on\"}` hold `" + flagged.getFlags() + "`");
    GuidePage.assertSays("`[early, gold]` sent `[\"silver\"]` hold `" + flagged.getBadges() + "`");
    final var emptied = ProfileMappers.PROFILE_CHANGES.update(
      aProfile(),
      new ProfileChanges(null, null, Map.of(), List.of())
    );
    assertThat(emptied.getFlags()).isEqualTo(aProfile().getFlags());
    assertThat(emptied.getBadges()).isEmpty();
    final var leftOut = ProfileMappers.PROFILE_CHANGES.update(aProfile(), new ProfileChanges(null, null, null, null));
    assertThat(leftOut.getBadges()).isEqualTo(aProfile().getBadges());
  }

  @Test
  @DisplayName("the block's records and updater are the ones these tests run")
  void theBlockIsTheCodeThatRuns() throws IOException {
    GuidePage.assertShows(STEP, "profiles", "ProfileChanges", "SettingsChanges", "ProfileMappers");
  }
}

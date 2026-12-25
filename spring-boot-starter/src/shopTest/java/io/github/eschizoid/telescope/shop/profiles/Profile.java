package io.github.eschizoid.telescope.shop.profiles;

import java.util.List;
import java.util.Map;

/** A player's profile. */
class Profile {

  String id;
  String name;
  int level;
  Settings settings;
  Map<String, String> flags;
  List<String> badges;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public int getLevel() {
    return level;
  }

  public void setLevel(final int level) {
    this.level = level;
  }

  public Settings getSettings() {
    return settings;
  }

  public void setSettings(final Settings settings) {
    this.settings = settings;
  }

  public Map<String, String> getFlags() {
    return flags;
  }

  public void setFlags(final Map<String, String> flags) {
    this.flags = flags;
  }

  public List<String> getBadges() {
    return badges;
  }

  public void setBadges(final List<String> badges) {
    this.badges = badges;
  }
}

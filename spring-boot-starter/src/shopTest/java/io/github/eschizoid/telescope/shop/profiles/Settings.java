package io.github.eschizoid.telescope.shop.profiles;

/** A player's settings. */
class Settings {

  String theme;
  boolean sound;

  public String getTheme() {
    return theme;
  }

  public void setTheme(final String theme) {
    this.theme = theme;
  }

  public boolean isSound() {
    return sound;
  }

  public void setSound(final boolean sound) {
    this.sound = sound;
  }
}

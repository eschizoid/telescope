package io.github.eschizoid.telescope.shop.profiles;

import java.util.List;
import java.util.Map;

/** What a request changes in a profile. */
record ProfileChanges(String name, SettingsChanges settings, Map<String, String> flags, List<String> badges) {}

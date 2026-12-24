package io.github.eschizoid.telescope.shop.profiles;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/** The guide's updater of a profile. */
interface ProfileMappers {
  Updater<ProfileChanges, Profile> PROFILE_CHANGES = apply(ProfileChanges.class)
    .to(Profile.class)
    .protect(Profile::getId, Profile::getLevel);
}

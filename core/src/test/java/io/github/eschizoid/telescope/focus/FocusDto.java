package io.github.eschizoid.telescope.focus;

import io.github.eschizoid.telescope.annotations.Focus;

/** The bridge target for {@link FocusEntity}, with a navigator of its own. */
@Focus
record FocusDto(String id, String email) {}

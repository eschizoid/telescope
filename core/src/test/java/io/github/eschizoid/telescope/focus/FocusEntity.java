package io.github.eschizoid.telescope.focus;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.annotations.Focus;

/**
 * Test fixture with a navigator and a bridge. {@code @Focus} generates {@code
 * FocusEntityTelescope}; {@code @Bridge(FocusDto.class)} generates {@code FocusEntityBridge}, whose
 * {@code BRIDGE} a path composes through.
 */
@Focus
@Bridge(FocusDto.class)
record FocusEntity(String id, String email) {}

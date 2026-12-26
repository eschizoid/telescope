package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.annotations.Bridge;
import io.github.eschizoid.telescope.annotations.Focus;

/** A navigator fixture whose bridge, {@code FusionEntityBridge.BRIDGE}, a path composes through. */
@Focus
@Bridge(FusionDto.class)
record FusionEntity(String id, String email) {}

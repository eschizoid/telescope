package io.github.eschizoid.telescope.ownbridge;

import io.github.eschizoid.telescope.conversion.BridgeFn;

/**
 * Converts a pin's status as its carrier bridge says: A to the target's extra constant C, B by
 * name.
 */
public final class ObPinStatusFn implements BridgeFn<ObStatus, ObStatusDto> {

  @Override
  public ObStatusDto forward(final ObStatus source) {
    if (source == null) return null;
    return source == ObStatus.A ? ObStatusDto.C : ObStatusDto.valueOf(source.name());
  }

  @Override
  public ObStatus backward(final ObStatusDto target) {
    if (target == null) return null;
    return target == ObStatusDto.C ? ObStatus.A : ObStatus.valueOf(target.name());
  }
}

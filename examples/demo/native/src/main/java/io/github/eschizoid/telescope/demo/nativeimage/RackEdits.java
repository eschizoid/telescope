package io.github.eschizoid.telescope.demo.nativeimage;

import static io.github.eschizoid.telescope.Telescope.apply;

import io.github.eschizoid.telescope.conversion.Updater;

/**
 * Updaters of a rack and its slots, a sent slot matched to the held one by its id, in classes only
 * the processor's metadata names: every change runs their generated code.
 */
public interface RackEdits {
  Updater<SlotChange, Slot> SLOT = apply(SlotChange.class).to(Slot.class).matching(Slot::getId);

  Updater<RackChanges, Rack> RACK = apply(RackChanges.class).to(Rack.class).each(Rack::getSlots, SLOT);
}

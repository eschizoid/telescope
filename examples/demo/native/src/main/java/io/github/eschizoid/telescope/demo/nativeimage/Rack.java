package io.github.eschizoid.telescope.demo.nativeimage;

import java.util.ArrayList;
import java.util.List;

/** A rack of the warehouse and the slots it holds. */
public class Rack {

  private List<Slot> slots = new ArrayList<>();

  public List<Slot> getSlots() {
    return slots;
  }

  public void setSlots(final List<Slot> slots) {
    this.slots = slots;
  }
}

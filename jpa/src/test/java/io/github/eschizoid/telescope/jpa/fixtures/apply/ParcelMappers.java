package io.github.eschizoid.telescope.jpa.fixtures.apply;

import static io.github.eschizoid.telescope.Telescope.map;

import io.github.eschizoid.telescope.conversion.Mapper;

/**
 * Owners with a collection pointing back and a single line of the same pair, paired by name, and
 * targets holding references where only a whole walk of their tree finds them.
 */
public interface ParcelMappers {
  Mapper<NewParcel, Parcel> PARCEL = map(NewParcel.class).to(Parcel.class);

  Mapper<NewHamper, Hamper> HAMPER = map(NewHamper.class).to(Hamper.class);

  Mapper<NewAisles, Aisles> AISLES = map(NewAisles.class).to(Aisles.class);

  Mapper<NewPicks, Picks> PICKS = map(NewPicks.class).to(Picks.class);
}

package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A new parcel, sending its lines before its gift line. */
public record NewParcel(List<NewParcelLine> lines, NewParcelLine giftLine) {}

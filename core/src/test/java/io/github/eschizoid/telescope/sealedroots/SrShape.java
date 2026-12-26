package io.github.eschizoid.telescope.sealedroots;


/** A sealed source root whose cases each carry a bridge to a case of {@link SrShapeDto}. */
public sealed interface SrShape permits SrCircle, SrSquare {}

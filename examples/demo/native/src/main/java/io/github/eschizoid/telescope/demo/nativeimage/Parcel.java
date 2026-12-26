package io.github.eschizoid.telescope.demo.nativeimage;

/** A packed parcel and its weight, which the tracking page shows as a {@link ParcelView}. */
public record Parcel(String orderNumber, int grams) {}

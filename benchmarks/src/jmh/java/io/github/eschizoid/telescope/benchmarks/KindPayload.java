package io.github.eschizoid.telescope.benchmarks;

/** The payload of a {@link KindMessage}, one case for each kind of event. */
public sealed interface KindPayload permits KindPlacedPayload, KindShippedPayload, KindFailedPayload {}

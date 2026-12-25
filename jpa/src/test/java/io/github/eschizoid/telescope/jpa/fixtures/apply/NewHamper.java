package io.github.eschizoid.telescope.jpa.fixtures.apply;

import java.util.List;

/** A new hamper, sending its gift line before its lines. */
public record NewHamper(NewHamperLine giftLine, List<NewHamperLine> lines) {}

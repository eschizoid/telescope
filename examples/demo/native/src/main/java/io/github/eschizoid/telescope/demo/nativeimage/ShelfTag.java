package io.github.eschizoid.telescope.demo.nativeimage;

/** The tag a shelf carries: what it holds, how many, and the label printed on it. */
public record ShelfTag(String sku, int count, String label) {}

/**
 * JMH micro-benchmarks for telescope. Lives in its own sub-package so it can declare a dedicated
 * {@code module-info.java} without colliding with the {@code io.github.eschizoid.telescope} package
 * already exported by the core module (JPMS forbids split packages).
 *
 * <p>A benchmark of a mapper or an updater has one row for the class telescope-codegen writes for a
 * field holding it, and one for the same chain on the runtime path, declared in a nested class
 * named {@code Runtime}, for which no code is written. {@link
 * io.github.eschizoid.telescope.benchmarks.CodePaths} stops a setup whose row would run the other
 * path. A chain whose source or target is a nested class gets no generated code either, so the
 * classes a generated row maps are top-level.
 */
package io.github.eschizoid.telescope.benchmarks;

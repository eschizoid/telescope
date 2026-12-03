package io.github.eschizoid.telescope.quarkus.deployment;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * A class whose serializable lambdas and method references telescope decodes at run time, which a
 * native image must register for lambda serialization so each one answers {@code writeReplace}.
 */
public final class LambdaCapturingClassBuildItem extends MultiBuildItem {

  private final String className;

  public LambdaCapturingClassBuildItem(final String className) {
    this.className = className;
  }

  public String className() {
    return className;
  }
}

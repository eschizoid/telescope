package io.github.eschizoid.telescope.benchmarks;

/**
 * An employee who refers to their manager, a type that reaches itself, so a mapper converting it
 * tracks the objects it is converting. Companion of {@link CycleEmployeeDto}.
 */
public class CycleEmployee {

  private String name;
  private CycleEmployee manager;

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public CycleEmployee getManager() {
    return manager;
  }

  public void setManager(final CycleEmployee manager) {
    this.manager = manager;
  }
}

package io.github.eschizoid.telescope.benchmarks;

/**
 * Flat-tier bean for {@link MapStructComparisonBenchmark}: five scalar properties, a no-argument
 * constructor, getters and setters. Mirror of {@link McFlatRec}.
 */
public class McFlatBean {

  private Long id;
  private String email;
  private String name;
  private int age;
  private boolean active;

  public McFlatBean() {}

  public McFlatBean(final Long id, final String email, final String name, final int age, final boolean active) {
    this.id = id;
    this.email = email;
    this.name = name;
    this.age = age;
    this.active = active;
  }

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(final String email) {
    this.email = email;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public int getAge() {
    return age;
  }

  public void setAge(final int age) {
    this.age = age;
  }

  public boolean isActive() {
    return active;
  }

  public void setActive(final boolean active) {
    this.active = active;
  }
}

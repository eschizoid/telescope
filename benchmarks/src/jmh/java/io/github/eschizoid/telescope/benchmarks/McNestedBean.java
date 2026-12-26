package io.github.eschizoid.telescope.benchmarks;

/**
 * Nested-tier outer bean: an {@code id} and an {@code email} and a nested {@link McAddressBean}.
 * Mirror of {@link McNestedRec}.
 */
public class McNestedBean {

  private Long id;
  private String email;
  private McAddressBean address;

  public McNestedBean() {}

  public McNestedBean(final Long id, final String email, final McAddressBean address) {
    this.id = id;
    this.email = email;
    this.address = address;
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

  public McAddressBean getAddress() {
    return address;
  }

  public void setAddress(final McAddressBean address) {
    this.address = address;
  }
}

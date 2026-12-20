package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import java.util.ArrayList;
import java.util.List;

/**
 * A dispatch from a warehouse, each of its parcels naming the product it holds: an edit sends the
 * warehouse and every product by identifier. Its code is unique.
 */
@Entity
public class Dispatch {

  @Id
  @GeneratedValue
  private Long id;

  @Column(unique = true)
  private String code;

  @ManyToOne(fetch = FetchType.LAZY)
  private Warehouse warehouse;

  @OneToMany(mappedBy = "dispatch", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("id")
  private List<Parcel> parcels = new ArrayList<>();

  public Dispatch() {}

  public Long getId() {
    return id;
  }

  public String getCode() {
    return code;
  }

  public void setCode(final String code) {
    this.code = code;
  }

  public Warehouse getWarehouse() {
    return warehouse;
  }

  public void setWarehouse(final Warehouse warehouse) {
    this.warehouse = warehouse;
  }

  public List<Parcel> getParcels() {
    return parcels;
  }

  public void setParcels(final List<Parcel> parcels) {
    this.parcels = parcels;
  }
}

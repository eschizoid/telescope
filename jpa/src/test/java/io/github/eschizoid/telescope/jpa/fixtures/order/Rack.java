package io.github.eschizoid.telescope.jpa.fixtures.order;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A rack holding five lists: one of each mapping a list of entities takes, owned by the element
 * through {@code mappedBy}, held in a join table, kept in order by an order column, and held in a
 * join table kept in order by an order column; and one owned through {@code mappedBy} that its
 * getter hands out as a view, beside a setter.
 */
@Entity
public class Rack {

  @Id
  @GeneratedValue
  private Long id;

  @Version
  private Long version;

  @OneToMany(mappedBy = "rack", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<Peg> pegs = new ArrayList<>();

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinTable(name = "rack_hooks")
  private List<Hook> hooks = new ArrayList<>();

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "rack_id")
  @OrderColumn(name = "place")
  private List<Slab> slabs = new ArrayList<>();

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinTable(name = "rack_rods")
  @OrderColumn(name = "place")
  private List<Rod> rods = new ArrayList<>();

  @OneToMany(mappedBy = "rack", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<Bin> bins = new ArrayList<>();

  public Long getId() {
    return id;
  }

  public void setId(final Long id) {
    this.id = id;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }

  public List<Peg> getPegs() {
    return pegs;
  }

  public void setPegs(final List<Peg> pegs) {
    this.pegs = pegs;
  }

  public List<Hook> getHooks() {
    return hooks;
  }

  public void setHooks(final List<Hook> hooks) {
    this.hooks = hooks;
  }

  public List<Slab> getSlabs() {
    return slabs;
  }

  public void setSlabs(final List<Slab> slabs) {
    this.slabs = slabs;
  }

  /** Notes the rack keeps for the page, which the provider does not store. */
  @Transient
  private List<String> notes = new ArrayList<>();

  public List<String> getNotes() {
    return Collections.unmodifiableList(notes);
  }

  public void setNotes(final List<String> notes) {
    this.notes = new ArrayList<>(notes);
  }

  /** A view of the bins, which a change cannot write where it is. */
  public List<Bin> getBins() {
    return Collections.unmodifiableList(bins);
  }

  public void setBins(final List<Bin> bins) {
    this.bins = new ArrayList<>(bins);
  }

  public List<Rod> getRods() {
    return rods;
  }

  public void setRods(final List<Rod> rods) {
    this.rods = rods;
  }
}

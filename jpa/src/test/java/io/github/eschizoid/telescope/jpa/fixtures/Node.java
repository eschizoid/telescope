package io.github.eschizoid.telescope.jpa.fixtures;

import jakarta.persistence.CascadeType;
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
 * A node of a tree, each naming the product it holds by identifier, whose children point back at it
 * through {@code mappedBy}: a pair an edit converts on a cycle.
 */
@Entity
public class Node {

  @Id
  @GeneratedValue
  private Long id;

  @ManyToOne(fetch = FetchType.LAZY)
  private Product holds;

  @ManyToOne
  private Node parent;

  @OneToMany(mappedBy = "parent", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("id")
  private List<Node> children = new ArrayList<>();

  public Node() {}

  public Long getId() {
    return id;
  }

  public Product getHolds() {
    return holds;
  }

  public void setHolds(final Product holds) {
    this.holds = holds;
  }

  public Node getParent() {
    return parent;
  }

  public void setParent(final Node parent) {
    this.parent = parent;
  }

  public List<Node> getChildren() {
    return children;
  }

  public void setChildren(final List<Node> children) {
    this.children = children;
  }
}

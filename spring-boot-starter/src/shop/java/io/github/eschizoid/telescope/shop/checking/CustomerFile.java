package io.github.eschizoid.telescope.shop.checking;

import static io.github.eschizoid.telescope.shop.checking.CustomerMappers.CUSTOMER;

import io.github.eschizoid.telescope.conversion.Checked.*;
import java.util.ArrayList;
import java.util.List;

/** Reads a file of customers: every row a customer, or the clerk told what to fix in it. */
public final class CustomerFile {

  private final List<Customer> accepted = new ArrayList<>();
  private final Report report = new Report();

  /** Reads {@code rows}. */
  public void read(final List<CustomerRow> rows) {
    for (int i = 0; i < rows.size(); i++) {
      switch (CUSTOMER.check(rows.get(i))) {
        case Accepted(var customer) -> accepted.add(customer);
        case Refused(var problems) -> report.add(i + 1, problems); // prints problem.field() and problem.reason()
      }
    }
  }

  /** The customers accepted. */
  public List<Customer> accepted() {
    return List.copyOf(accepted);
  }

  /** What the clerk reads. */
  public Report report() {
    return report;
  }
}

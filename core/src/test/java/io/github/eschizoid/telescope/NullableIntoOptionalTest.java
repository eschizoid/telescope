package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A nullable property mapped into an {@code Optional} of another class: the value is converted by
 * the pair of the two classes and wrapped, and null maps to an empty {@code Optional}, including
 * where the value leads back into the graph being mapped.
 */
class NullableIntoOptionalTest {

  /** An employee bean whose manager is nullable. */
  public static class Employee {

    private String name;
    private Employee manager;
    private List<Employee> reports = new ArrayList<>();

    public Employee() {}

    public Employee(final String name) {
      this.name = name;
    }

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public Employee getManager() {
      return manager;
    }

    public void setManager(final Employee manager) {
      this.manager = manager;
    }

    public List<Employee> getReports() {
      return reports;
    }

    public void setReports(final List<Employee> reports) {
      this.reports = reports;
    }
  }

  /** The same employee as a record, its manager an {@code Optional}. */
  public record EmployeeView(String name, Optional<EmployeeView> manager, List<EmployeeView> reports) {}

  /** A record holding a nullable value of another record. */
  public record Note(String text, Author author) {}

  public record Author(String name) {}

  public record NoteView(String text, Optional<AuthorView> author) {}

  public record AuthorView(String name) {}

  @Test
  @DisplayName("a nullable record maps into an Optional of another record, and null into an empty one")
  void aNullableRecordMapsIntoAnOptional() {
    final var mapper = Telescope.mapperForward(Note.class, NoteView.class);
    assertEquals(new NoteView("hi", Optional.of(new AuthorView("ann"))), mapper.map(new Note("hi", new Author("ann"))));
    assertEquals(new NoteView("hi", Optional.empty()), mapper.map(new Note("hi", null)));
  }

  @Test
  @DisplayName("a nullable bean maps into an Optional of a record, and null into an empty one")
  void aNullableBeanMapsIntoAnOptional() {
    final var alice = new Employee("alice");
    final var bob = new Employee("bob");
    bob.setManager(alice);
    final var view = Telescope.mapperForward(Employee.class, EmployeeView.class).map(bob);
    assertEquals(
      new EmployeeView("bob", Optional.of(new EmployeeView("alice", Optional.empty(), List.of())), List.of()),
      view
    );
  }

  @Test
  @DisplayName("a manager that leads back up the graph is cut, and lifts to an empty Optional")
  void aBackEdgeLiftsToAnEmptyOptional() {
    final var alice = new Employee("alice");
    final var bob = new Employee("bob");
    alice.getReports().add(bob);
    bob.setManager(alice);
    final var view = Telescope.mapperForward(Employee.class, EmployeeView.class).map(alice);
    assertEquals("alice", view.name());
    assertSame(Optional.empty(), view.manager());
    assertEquals(new EmployeeView("bob", Optional.empty(), List.of()), view.reports().getFirst());
  }
}

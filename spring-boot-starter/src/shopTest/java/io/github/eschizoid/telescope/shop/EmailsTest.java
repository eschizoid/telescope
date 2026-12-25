package io.github.eschizoid.telescope.shop;

import static io.github.eschizoid.telescope.Telescope.traverse;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.Telescope;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The typed path the README shows under its mappers, which changes every email of a company. */
class EmailsTest {

  record User(String name, String email) {}

  record Team(String name, List<User> users) {}

  record Department(String name, List<Team> teams) {}

  record Company(String name, List<Department> departments) {}

  @Test
  @DisplayName("one path lowercases every email of a company, and leaves the company it was given as it was")
  void everyEmailOfACompany() {
    final var company = new Company(
      "Analytical Engines",
      List.of(
        new Department(
          "Research",
          List.of(
            new Team("Notes", List.of(new User("Ada", "ADA@example.com"), new User("Charles", "Charles@Example.com")))
          )
        ),
        new Department("Sales", List.of(new Team("East", List.of(new User("Mary", "MARY@EXAMPLE.COM")))))
      )
    );

    final Telescope<Company, String> emails = traverse(
      Company::departments,
      Department::teams,
      Team::users,
      User::email
    );
    final Company lowered = emails.update(company, String::toLowerCase);

    assertThat(emails.toList(lowered)).containsExactly("ada@example.com", "charles@example.com", "mary@example.com");
    assertThat(emails.toList(company)).containsExactly("ADA@example.com", "Charles@Example.com", "MARY@EXAMPLE.COM");
  }
}

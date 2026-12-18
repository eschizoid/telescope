package io.github.eschizoid.telescope;

import java.util.List;

/** A bean holding a list of teams, the root of a traverse that starts at {@code ofBean}. */
public class TraverseRoster {

  private List<TraverseTest.Team> teams;

  public TraverseRoster() {}

  public List<TraverseTest.Team> getTeams() {
    return teams;
  }

  public void setTeams(final List<TraverseTest.Team> teams) {
    this.teams = teams;
  }
}

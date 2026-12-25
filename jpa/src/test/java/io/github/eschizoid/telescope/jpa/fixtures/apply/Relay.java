package io.github.eschizoid.telescope.jpa.fixtures.apply;

import jakarta.persistence.EntityManager;

/**
 * A bean that changes a ticket while an account is changed, as a service a change asks may make a
 * change of its own: the ticket's buyer by an identifier naming no customer.
 */
public class Relay {

  private final EntityManager session;
  private final long ticket;

  public Relay(final EntityManager session, final long ticket) {
    this.session = session;
    this.ticket = ticket;
  }

  public String name(final AccountChanges changes) {
    AccountMappers.TICKET.with(session).update(
      session.find(Ticket.class, ticket),
      new TicketChanges(998L, null, "relayed")
    );
    return changes.name();
  }
}

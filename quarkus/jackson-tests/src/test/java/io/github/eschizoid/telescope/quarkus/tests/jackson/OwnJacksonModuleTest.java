package io.github.eschizoid.telescope.quarkus.tests.jackson;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.jackson.TelescopeModule;
import io.github.eschizoid.telescope.quarkus.jackson.TelescopeModuleCustomizer;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code TelescopeModule} beans the application declares, a qualified one among them, are the
 * modules the {@code JsonMapper} carries, and the customizer beans are not called.
 */
class OwnJacksonModuleTest {

  @RegisterExtension
  static final QuarkusExtensionTest APP = new QuarkusExtensionTest().withApplicationRoot(jar ->
    jar.addClasses(TicketWire.class, Ticket.class, NoteWire.class, Note.class, MemoWire.class, Memo.class, Beans.class)
  );

  /** A ticket as the API writes it. */
  public record TicketWire(String subject) {}

  /** A ticket as the service holds it. */
  public record Ticket(String title) {}

  /** A note as the API writes it. */
  public record NoteWire(String text) {}

  /** A note as the service holds it. */
  public record Note(String body) {}

  /** A memo as the API writes it. */
  public record MemoWire(String line) {}

  /** A memo as the service holds it. */
  public record Memo(String text) {}

  static final Mapper<TicketWire, Ticket> TICKETS = Telescope.mapper(
    TicketWire.class,
    Ticket.class,
    to(TicketWire::subject, Ticket::title)
  );

  static final Mapper<NoteWire, Note> NOTES = Telescope.mapper(
    NoteWire.class,
    Note.class,
    to(NoteWire::text, Note::body)
  );

  static final Mapper<MemoWire, Memo> MEMOS = Telescope.mapper(
    MemoWire.class,
    Memo.class,
    to(MemoWire::line, Memo::text)
  );

  @Singleton
  public static class Beans {

    @Produces
    @Singleton
    TelescopeModule own() {
      return TelescopeModule.of(NOTES);
    }

    @Produces
    @Singleton
    @Named("tickets")
    TelescopeModule ownTickets() {
      return TelescopeModule.of(TICKETS);
    }

    @Produces
    TelescopeModuleCustomizer memos() {
      return module -> module.add(MEMOS);
    }
  }

  @Inject
  JsonMapper json;

  @Test
  @DisplayName("each TelescopeModule bean the application declares, qualified or not, replaces the customizers' module")
  void ownModulesWin() {
    final var mappers = json
      .registeredModules()
      .stream()
      .filter(TelescopeModule.class::isInstance)
      .flatMap(module -> ((TelescopeModule) module).mappers().stream())
      .toList();
    assertThat(mappers).containsExactlyInAnyOrder(NOTES, TICKETS);
    assertThat(json.writeValueAsString(new Note("hi"))).isEqualTo("{\"text\":\"hi\"}");
    assertThat(json.writeValueAsString(new Ticket("printer"))).isEqualTo("{\"subject\":\"printer\"}");
    assertThat(json.writeValueAsString(new Memo("call"))).isEqualTo("{\"text\":\"call\"}");
  }
}

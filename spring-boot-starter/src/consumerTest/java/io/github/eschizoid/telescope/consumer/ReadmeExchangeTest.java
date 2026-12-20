package io.github.eschizoid.telescope.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.eschizoid.telescope.spring.web.TelescopeEndpoints;
import jakarta.persistence.EntityManagerFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The HTTP exchange the README opens with, and the startup block it shows, held to a run of the
 * README's resource. Each request the exchange shows is sent as written, in order, to a fresh
 * database holding the customer Ada Lovelace, and the response must carry the status, every header
 * and every field the README shows for it, with the value shown. A body the README shows whole is
 * the whole body; one it shortens with {@code …} leaves out fields, and holds none the response
 * does not.
 */
@SpringBootTest(
  classes = HeroApplication.class,
  webEnvironment = WebEnvironment.RANDOM_PORT,
  properties = "spring.datasource.url=jdbc:h2:mem:readme-exchange;DB_CLOSE_DELAY=-1"
)
class ReadmeExchangeTest {

  private static final Pattern REQUEST = Pattern.compile("(GET|POST|PATCH|PUT|DELETE) (\\S+)");
  private static final Pattern RESPONSE = Pattern.compile("HTTP/1\\.1 (\\d{3}) (.+)");
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @LocalServerPort
  private int port;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private EntityManagerFactory factory;

  @Autowired
  private TelescopeEndpoints endpoints;

  private static String readme() throws IOException {
    return Files.readString(Path.of(System.getProperty("user.dir")).getParent().resolve("README.md"));
  }

  /** The body of the first fence that opens with {@code opening}, its language line included. */
  private static String fence(final String readme, final String opening) {
    final var at = readme.indexOf(opening);
    assertThat(at).as("README has no fence opening with: %s", opening).isGreaterThanOrEqualTo(0);
    final var start = readme.indexOf('\n', at) + 1;
    return readme.substring(start, readme.indexOf("\n```", start));
  }

  /** One request the exchange shows, and the response it shows for it. */
  private record Step(
    String method,
    String path,
    String body,
    int status,
    String reason,
    List<String> headers,
    String answer
  ) {}

  /**
   * The exchange's steps: a request line, its body on the lines after it, then a blank line and the
   * response's status line, its headers and its body, each step apart from the next by a blank
   * line.
   */
  private static List<Step> steps(final String fence) {
    final var blocks = fence.strip().split("\n\n");
    final var steps = new ArrayList<Step>();
    for (var i = 0; i < blocks.length; i += 2) {
      final var request = blocks[i].lines().toList();
      final var line = REQUEST.matcher(request.getFirst());
      assertThat(line.matches()).as("not a request line: %s", request.getFirst()).isTrue();
      final var response = blocks[i + 1].lines().toList();
      final var status = RESPONSE.matcher(response.getFirst());
      assertThat(status.matches()).as("not a status line: %s", response.getFirst()).isTrue();
      final var headers = new ArrayList<String>();
      var at = 1;
      while (at < response.size() && !response.get(at).startsWith("{")) headers.add(response.get(at++));
      steps.add(
        new Step(
          line.group(1),
          line.group(2),
          String.join("\n", request.subList(1, request.size())),
          Integer.parseInt(status.group(1)),
          status.group(2),
          headers,
          String.join("\n", response.subList(at, response.size()))
        )
      );
    }
    return steps;
  }

  @Test
  @DisplayName(
    "each request of the README's exchange, sent in order to the README's resource, answers the status, headers" +
      " and fields the README shows"
  )
  void theExchangeIsARun() throws Exception {
    HeroApplication.seed(transactions, SharedEntityManagerCreator.createSharedEntityManager(factory));
    final var client = HttpClient.newHttpClient();
    final var steps = steps(fence(readme(), "```http\n"));
    assertThat(steps).extracting(Step::status).containsExactly(201, 200, 409, 404, 422);
    for (final var step : steps) {
      final var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + step.path()));
      if (step.body().isEmpty()) request.method(step.method(), HttpRequest.BodyPublishers.noBody());
      else request
        .header("Content-Type", "application/json")
        .method(step.method(), HttpRequest.BodyPublishers.ofString(step.body()));
      final var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      final var shown = step.method() + " " + step.path();
      final var actual = response.statusCode() + " " + response.headers().map() + "\n" + response.body();
      assertThat(response.statusCode()).as("%s answered %s", shown, actual).isEqualTo(step.status());
      assertThat(HttpStatus.valueOf(step.status()).getReasonPhrase()).isEqualTo(step.reason());
      for (final var header : step.headers()) {
        final var colon = header.indexOf(": ");
        assertThat(response.headers().firstValue(header.substring(0, colon)))
          .as("%s answered %s", shown, actual)
          .contains(header.substring(colon + 2));
      }
      if (step.answer().contains("…")) assertContains(
        JSON.readTree(response.body()),
        JSON.readTree(step.answer().replaceAll(",\\s*…", "")),
        shown + " answered " + actual
      );
      else if (!step.answer().isEmpty()) assertThat(JSON.readTree(response.body()))
        .as("%s answered %s", shown, actual)
        .isEqualTo(JSON.readTree(step.answer()));
    }
  }

  /** Every field {@code expected} holds is in {@code actual}, with the same value. */
  private static void assertContains(final JsonNode actual, final JsonNode expected, final String context) {
    if (expected.isObject()) {
      assertThat(actual.isObject()).as(context).isTrue();
      for (final var field : expected.properties()) {
        assertThat(actual.has(field.getKey())).as("%s has no %s", context, field.getKey()).isTrue();
        assertContains(actual.get(field.getKey()), field.getValue(), context);
      }
    } else if (expected.isArray()) {
      assertThat(actual.size()).as(context).isEqualTo(expected.size());
      for (var i = 0; i < expected.size(); i++) assertContains(actual.get(i), expected.get(i), context);
    } else {
      assertThat(actual).as(context).isEqualTo(expected);
    }
  }

  @Test
  @DisplayName("the README shows the block the starter logs at startup for the README's resource")
  void theStartupBlockIsTheLoggedOne() throws IOException {
    assertThat(fence(readme(), "```text\nMapped bodies")).isEqualTo(endpoints.toString());
  }
}

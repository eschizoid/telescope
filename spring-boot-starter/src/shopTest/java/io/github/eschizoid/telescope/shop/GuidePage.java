package io.github.eschizoid.telescope.shop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;

/** The guide of changing an object, read by the tests that run its examples. */
public final class GuidePage {

  private GuidePage() {}

  private static String text() throws IOException {
    return Files.readString(ReadmeTest.ROOT.resolve("docs/changing-an-object.md"));
  }

  private static String section(final String heading) throws IOException {
    final var text = text();
    final var start = text.indexOf(heading + "\n");
    assertThat(start).as("the guide has no section '%s'", heading).isNotNegative();
    final var end = text.indexOf("\n## ", start + heading.length());
    return end < 0 ? text.substring(start) : text.substring(start, end);
  }

  /** What follows {@code name} on its row of the picture under {@code heading}. */
  public static String row(final String heading, final String name) throws IOException {
    return section(heading)
      .lines()
      .filter(line -> line.startsWith(name + " "))
      .map(line -> line.substring(name.length()).strip())
      .findFirst()
      .orElseThrow();
  }

  /** That the section under {@code heading} holds a text block of {@code text}, line for line. */
  public static void assertPrints(final String heading, final String text) throws IOException {
    assertThat(section(heading)).contains("```text\n" + text + "\n```");
  }

  /** That the guide says {@code words}, however its prose is wrapped. */
  public static void assertSays(final String words) {
    try {
      assertThat(text().replaceAll("\\s+", " ")).contains(words.replaceAll("\\s+", " "));
    } catch (final IOException e) {
      throw new AssertionError(e);
    }
  }

  /**
   * That the first Java block after {@code marker} is code the test {@code name} of the test
   * package {@code in} holds, line after line.
   */
  public static void assertRuns(final String marker, final String in, final String name) throws IOException {
    final var block = ReadmeTest.fenceAfter(text(), marker);
    final var test = ReadmeTest.squashed(Files.readString(ReadmeTest.TESTS.resolve(in + "/" + name + ".java")));
    ReadmeTest.assertInOrder(block.lines().toList(), test, name);
  }

  /**
   * That the Java block under {@code heading} holds the whole body of each of {@code classes}, of
   * the test package {@code in}.
   */
  public static void assertShows(final String heading, final String in, final String... classes) throws IOException {
    final var block = ReadmeTest.squashed(ReadmeTest.fenceAfter(section(heading), heading.substring(3)));
    for (final var name : classes) {
      final var source = ReadmeTest.squashed(Files.readString(ReadmeTest.TESTS.resolve(in + "/" + name + ".java")));
      final var body = source.startsWith("interface")
        ? source.substring(source.indexOf('{') + 1, source.length() - 1)
        : source;
      assertThat(block).as("the block under '%s' shows %s", heading, name).contains(body);
    }
  }
}

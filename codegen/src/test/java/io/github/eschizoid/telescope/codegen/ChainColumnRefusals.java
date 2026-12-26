package io.github.eschizoid.telescope.codegen;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The text each cell of the chain column that owes a refusal is refused with, pinned in {@code
 * chain-column-refusals.txt} beside these classes: the whole text, the chain's name leading it and
 * every line after the first, which the generated path and the runtime path both give, the
 * exception's class left out and the cell's prefix written as {@code $}. A changed wording is then
 * one line of that file to read.
 *
 * <p>Run with {@code -Ptelescope.chainColumnPin}, the column writes the file from what the paths
 * give, in place of holding them to it; the families a run reaches are written again, the rest are
 * left as they are.
 */
final class ChainColumnRefusals {

  /** The resource holding the pinned texts. */
  static final String RESOURCE = "chain-column-refusals.txt";

  /** The file the column writes the texts it meets into, or null when it holds them to the pins. */
  private static final String WRITE_TO = System.getProperty("telescope.chainColumn.pin");

  /** The pinned text of each cell, by its key. */
  private static final Map<String, String> PINNED = read();

  /** The texts the paths gave in this run, by key, kept for writing. */
  private static final Map<String, String> MET = new ConcurrentHashMap<>();

  private ChainColumnRefusals() {}

  /**
   * Why {@code text}, the whole text both paths give for the cell {@code key}, is not the text
   * pinned for it, or null where it is. Where the column writes the file, the text is kept for it
   * instead.
   */
  static String differs(final String key, final String text) {
    MET.put(key, text);
    if (WRITE_TO != null) return null;
    final var pinned = PINNED.get(key);
    if (pinned == null) return "no text is pinned for the cell; the paths give: " + oneLine(text);
    return pinned.equals(text) ? null : "the pinned text is: " + oneLine(pinned) + "; the paths give: " + oneLine(text);
  }

  /** {@code text} on one line, each line break written as {@code \n}, as a failure reports it. */
  static String oneLine(final String text) {
    return text.replace("\\", "\\\\").replace("\n", "\\n");
  }

  /**
   * The keys of {@code family} pinned in the file that no cell of the run was held to. A cell whose
   * outcome is a registered difference meets its pin on the substrate where its outcome reads
   * otherwise than registered, and on that one alone.
   */
  static List<String> unreached(final String family) {
    if (WRITE_TO != null) return List.of();
    final var out = new ArrayList<String>();
    for (final var key : PINNED.keySet()) {
      if (ChainColumnRegisters.DIFFERENCES.containsKey(key)) continue;
      if (key.startsWith(family + ": ") && !MET.containsKey(key)) out.add(
        key + ": a text is pinned, and no cell refuses"
      );
    }
    return out;
  }

  /**
   * Writes the texts of {@code family} met in this run into the file, in place of the ones it held
   * for the family, where the column writes it. A run's test classes may be in several JVMs at
   * once, so the file is locked while it is read and written again.
   */
  static void written(final String family) {
    if (WRITE_TO == null || ChainColumn.IMAGE) return;
    try (
      final var channel = FileChannel.open(
        Path.of(WRITE_TO),
        StandardOpenOption.CREATE,
        StandardOpenOption.READ,
        StandardOpenOption.WRITE
      )
    ) {
      final var lock = channel.lock();
      try {
        rewrite(channel, family);
      } finally {
        lock.release();
      }
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Writes {@code family}'s texts into the file {@code channel} holds, locked, in place of its old
   * ones.
   */
  private static void rewrite(final FileChannel channel, final String family) throws IOException {
    final var bytes = ByteBuffer.allocate((int) channel.size());
    while (bytes.hasRemaining() && channel.read(bytes) >= 0) {
      // Reads the whole file, which the lock keeps from changing.
    }
    final var all = new TreeMap<>(parse(new String(bytes.array(), StandardCharsets.UTF_8)));
    all.keySet().removeIf(key -> key.startsWith(family + ": "));
    for (final var met : MET.entrySet())
      if (met.getKey().startsWith(family + ": ")) all.put(met.getKey(), met.getValue());
    final var out = new StringBuilder(HEADER);
    for (final var entry : all.entrySet()) {
      out.append(entry.getKey()).append('\n');
      for (final var line : entry.getValue().split("\n", -1)) out.append("    ").append(line).append('\n');
    }
    channel.truncate(0);
    channel.write(ByteBuffer.wrap(out.toString().getBytes(StandardCharsets.UTF_8)), 0);
  }

  /** What the file says before its entries. */
  private static final String HEADER =
    "# The text each cell of the chain column that owes a refusal is refused with, on the generated path\n" +
    "# and on the runtime path alike: the cell, then its whole text, every line indented. The exception's\n" +
    "# class is left out, and the cell's prefix is written as $. ChainColumnRefusals reads it; a run with\n" +
    "# -Ptelescope.chainColumnPin writes it again.\n";

  private static Map<String, String> read() {
    try (InputStream in = ChainColumnRefusals.class.getResourceAsStream(RESOURCE)) {
      if (in == null) return Map.of();
      return Collections.unmodifiableMap(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * The entries of {@code text}: each a line naming the cell, then its text with every line
   * indented.
   */
  private static Map<String, String> parse(final String text) {
    final var out = new TreeMap<String, String>();
    String key = null;
    for (final var line : text.split("\n", -1)) {
      if (line.startsWith("    ")) {
        if (key != null) out.merge(key, line.substring(4), (held, more) -> held + "\n" + more);
      } else if (!line.isEmpty() && !line.startsWith("#")) key = line;
    }
    return out;
  }
}

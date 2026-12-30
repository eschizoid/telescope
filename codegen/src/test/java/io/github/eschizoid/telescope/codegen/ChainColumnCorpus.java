package io.github.eschizoid.telescope.codegen;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.JavaFileObject;

/**
 * The cells of the chain column, each written as a chain, one file per family in {@code
 * chain-column-corpus/} beside these classes: a cell's name, the field holding its own chain, and
 * each file it compiles, with its prefix written as {@code $}; or, for a cell no chain can say,
 * why.
 */
final class ChainColumnCorpus {

  /** The folder holding a file per family. */
  private static final String FOLDER = "chain-column-corpus/";

  /** The prefix, the prefix in upper case, and a {@code $} of the source, as a file writes them. */
  private static final Pattern PLACEHOLDER = Pattern.compile("\\$(\\$|\\^)?");

  /** The cells of each family read so far, by family. */
  private static final Map<String, Map<String, Written>> FAMILIES = new ConcurrentHashMap<>();

  private ChainColumnCorpus() {}

  /**
   * A cell as written: why no chain can say it, or the class and field holding its own chain and
   * the files it compiles, as name and text with the prefix written as {@code $}.
   */
  record Written(String unsaid, String holder, String field, List<Map.Entry<String, String>> files) {
    /** The cell's sources, its classes led by {@code prefix}. */
    List<JavaFileObject> sources(final String prefix) {
      final var out = new ArrayList<JavaFileObject>(files.size());
      for (final var file : files)
        out.add(ProcessorHarness.source(led(file.getKey(), prefix), led(file.getValue(), prefix)));
      return out;
    }

    /**
     * The binary name of the class holding the cell's own chain, its classes led by {@code prefix}.
     */
    String holder(final String prefix) {
      return led(holder, prefix);
    }
  }

  /** The cell {@code key}, as {@code FAMILY: name}. */
  static Written of(final String key) {
    final var family = key.substring(0, key.indexOf(": "));
    final var cell = FAMILIES.computeIfAbsent(family, ChainColumnCorpus::read).get(key.substring(family.length() + 2));
    if (cell == null) throw new IllegalStateException(key + ": no chain is written for the cell in " + FOLDER);
    return cell;
  }

  /** The names of the cells written for {@code family}. */
  static List<String> names(final String family) {
    return List.copyOf(FAMILIES.computeIfAbsent(family, ChainColumnCorpus::read).keySet());
  }

  /** {@code text} with its classes led by {@code prefix}. */
  private static String led(final String text, final String prefix) {
    final var m = PLACEHOLDER.matcher(text);
    final var out = new StringBuilder(text.length() + 64);
    while (m.find()) {
      final var replacement =
        m.group(1) == null ? prefix : m.group(1).equals("$") ? "$" : prefix.toUpperCase(Locale.ROOT);
      m.appendReplacement(out, Matcher.quoteReplacement(replacement));
    }
    return m.appendTail(out).toString();
  }

  private static Map<String, Written> read(final String family) {
    try (InputStream in = ChainColumnCorpus.class.getResourceAsStream(FOLDER + family + ".txt")) {
      if (in == null) return Map.of();
      return Collections.unmodifiableMap(parse(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * The cells of {@code text}: a line naming each, then its {@code chain} or {@code unsaid} line,
   * then each {@code file} with its lines indented under it.
   */
  private static Map<String, Written> parse(final String text) {
    final var out = new TreeMap<String, Written>();
    String name = null;
    String unsaid = null;
    String holder = null;
    String field = null;
    List<Map.Entry<String, String>> files = new ArrayList<>();
    String file = null;
    List<String> lines = null;
    final var all = text.endsWith("\n") ? text.substring(0, text.length() - 1) : text;
    for (final var line : all.split("\n", -1)) {
      if (line.startsWith("#")) continue;
      if (file != null && (line.startsWith("    ") || line.isEmpty())) {
        lines.add(line.isEmpty() ? "" : line.substring(4));
        continue;
      }
      if (file != null) {
        files.add(Map.entry(file, String.join("\n", lines)));
        file = null;
      }
      if (line.startsWith("  unsaid ")) {
        unsaid = line.substring("  unsaid ".length());
      } else if (line.startsWith("  chain ")) {
        final var at = line.lastIndexOf('#');
        holder = line.substring("  chain ".length(), at);
        field = line.substring(at + 1);
      } else if (line.startsWith("  file ")) {
        file = line.substring("  file ".length());
        lines = new ArrayList<>();
      } else if (!line.isEmpty()) {
        if (name != null) out.put(name, new Written(unsaid, holder, field, List.copyOf(files)));
        name = line;
        unsaid = null;
        holder = null;
        field = null;
        files = new ArrayList<>();
      }
    }
    if (file != null) files.add(Map.entry(file, String.join("\n", lines)));
    if (name != null) out.put(name, new Written(unsaid, holder, field, List.copyOf(files)));
    return out;
  }
}

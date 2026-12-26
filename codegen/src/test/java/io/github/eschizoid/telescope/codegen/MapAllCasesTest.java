package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * What a {@code mapAll} says of each way a mapper reads its source, on both paths. Each case is
 * read by the words the build can see, refused naming the place no word reads, or noted with the
 * reason it counts something read without seeing it; never none of the three. Where a lambda reads,
 * the runtime path cannot see what, and warns that it checks only what {@code except} names.
 */
class MapAllCasesTest {

  /** What a path says: the mapper ran, was refused, ran with a note, or ran with a warning. */
  private enum Said {
    READ,
    REFUSED,
    NOTED,
    WARNED,
  }

  private static final String HEADER = """
    import static io.github.eschizoid.telescope.Telescope.*;
    import io.github.eschizoid.telescope.conversion.*;
    import io.github.eschizoid.telescope.annotations.*;
    import java.util.*;
    import java.time.*;
    import java.math.*;
    import java.util.function.*;
    import java.util.stream.*;
    """;

  private static final String HELP = """
      static void p(String what, Supplier<?> r) {
        String res;
        try {
          res = String.valueOf(r.get());
        } catch (Throwable e) {
          while (e.getCause() != null && e instanceof ExceptionInInitializerError) e = e.getCause();
          res = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()).replace("\\n", " // ");
        }
        System.out.println(what + " | " + res);
      }
    """;

  /**
   * Each case: what the generated path says and words it says it in, then the runtime path's. The
   * words of a ran mapper are what it gave.
   */
  static Stream<Arguments> cases() {
    final var refusedAd = "no word reads S.ad.secret";
    final var refusedAds = "no word reads S.ads.secret";
    final var refusedOwn = "no word reads S.secret";
    final var takenWhole = "mapAll counts S.ad as read, every property below it included, since F.c takes it whole";
    return Stream.of(
      Arguments.of("a1", "a lambda reads through a property", Said.REFUSED, refusedAd, Said.WARNED, ""),
      Arguments.of("a2", "a null guard reads nothing", Said.REFUSED, refusedAd, Said.WARNED, ""),
      Arguments.of("a3", "a comparison with null reads nothing", Said.REFUSED, refusedAd, Said.WARNED, ""),
      Arguments.of("a4", "steps read through a property", Said.REFUSED, refusedAd, Said.REFUSED, refusedAd),
      Arguments.of("a5", "a pair of one name reads through", Said.REFUSED, refusedAd, Said.REFUSED, refusedAd),
      Arguments.of("a6", "a pair of one name beside a null check", Said.REFUSED, refusedAd, Said.WARNED, ""),
      Arguments.of("a7", "a lambda hands a property to a method", Said.NOTED, takenWhole, Said.WARNED, ""),
      Arguments.of("a8", "a step hands a property to a method", Said.NOTED, takenWhole, Said.NOTED, takenWhole),
      Arguments.of("a9", "requireNonNull hands its argument on", Said.REFUSED, refusedAd, Said.WARNED, ""),
      Arguments.of("b1", "a stream's element read in a lambda", Said.REFUSED, refusedAds, Said.WARNED, ""),
      Arguments.of("b2", "a list converted by name", Said.REFUSED, refusedAds, Said.REFUSED, refusedAds),
      Arguments.of("b3", "an Optional's element read by a step", Said.REFUSED, refusedAd, Said.WARNED, ""),
      Arguments.of("b4", "a list of lists by name", Said.REFUSED, refusedAds, Said.REFUSED, refusedAds),
      Arguments.of("b5", "a map of lists by name", Said.REFUSED, refusedAds, Said.REFUSED, refusedAds),
      Arguments.of("b6", "a map's values by name", Said.REFUSED, refusedAds, Said.REFUSED, refusedAds),
      Arguments.of("b7", "an Optional by name", Said.REFUSED, refusedAd, Said.REFUSED, refusedAd),
      Arguments.of(
        "b8",
        "an array by name, refused by its own rule",
        Said.REFUSED,
        "cannot fill ad: nothing turns an Ad[] into an AdD[]",
        Said.REFUSED,
        "cannot fill ad: nothing turns an Ad[] into an AdD[]"
      ),
      Arguments.of(
        "b9",
        "each through a plain map",
        Said.NOTED,
        "mapAll counts S.ads as read by M.AD, a map(...) mapper",
        Said.NOTED,
        "mapAll counts S.ads as read by M.AD, a map(...) mapper"
      ),
      Arguments.of(
        "b10",
        "a step through a plain map",
        Said.NOTED,
        "mapAll counts S.ad as read by M.AD, a map(...) mapper",
        Said.NOTED,
        "mapAll counts S.ad as read by M.AD, a map(...) mapper"
      ),
      Arguments.of(
        "c1",
        "a property read at one place, not another",
        Said.REFUSED,
        "no word reads S.shipping.secret",
        Said.WARNED,
        ""
      ),
      Arguments.of(
        "c2",
        "a class holding itself",
        Said.REFUSED,
        "no word reads S.next.next and S.secret",
        Said.WARNED,
        ""
      ),
      Arguments.of("d1", "an interface source, its own names", Said.REFUSED, refusedOwn, Said.REFUSED, refusedOwn),
      Arguments.of("d2", "an interface source, getters", Said.REFUSED, refusedOwn, Said.REFUSED, refusedOwn),
      Arguments.of("d3", "a property of an interface", Said.REFUSED, "no word reads S.q.secret", Said.WARNED, ""),
      Arguments.of("d4", "an inherited getter", Said.REFUSED, refusedOwn, Said.REFUSED, refusedOwn),
      Arguments.of("d5", "a generic superclass", Said.REFUSED, "no word reads S.p.secret", Said.WARNED, ""),
      Arguments.of("d6", "a generic box", Said.REFUSED, "no word reads S.box.value.secret", Said.WARNED, ""),
      Arguments.of(
        "d7",
        "a generic box with its own property",
        Said.REFUSED,
        "no word reads S.box.secret and S.box.value.secret",
        Said.WARNED,
        ""
      ),
      Arguments.of(
        "d8",
        "a method of no getter's name",
        Said.NOTED,
        "mapAll does not ask about S.secret(), a method that is none of its properties",
        Said.NOTED,
        "mapAll does not ask about S.secret(), a method that is none of its properties"
      ),
      Arguments.of("d9", "a Boolean isX getter", Said.REFUSED, refusedOwn, Said.REFUSED, refusedOwn),
      Arguments.of(
        "d10",
        "a public field",
        Said.NOTED,
        "mapAll does not ask about S.secret, a public field",
        Said.NOTED,
        "mapAll does not ask about S.secret, a public field"
      ),
      Arguments.of(
        "d11",
        "the keys of a map",
        Said.NOTED,
        "mapAll does not ask about the keys of S.m, each of class Ad",
        Said.NOTED,
        "mapAll does not ask about the keys of S.m, each of class Ad"
      ),
      Arguments.of(
        "e1",
        "the cases of a sealed property",
        Said.REFUSED,
        "no word reads S.p[P1].secret",
        Said.REFUSED,
        "no word reads S.p[P1].secret"
      ),
      Arguments.of("e2", "a package whose name starts with java", Said.REFUSED, refusedAd, Said.WARNED, ""),
      Arguments.of(
        "e3",
        "a wildcard list, refused by its own rule",
        Said.REFUSED,
        "nothing turns a ? extends Ad into an AdD",
        Said.REFUSED,
        "nothing turns a ? extends Ad into an AdD"
      ),
      Arguments.of("g1", "a chain built in a method", Said.WARNED, "", Said.WARNED, ""),
      Arguments.of("h1", "a cast on the parameter", Said.READ, "T[v=xi]", Said.WARNED, ""),
      Arguments.of("h2", "parentheses round the parameter", Said.READ, "T[v=xi]", Said.WARNED, ""),
      Arguments.of("h3", "Optional.of the parameter", Said.READ, "T[v=ix]", Said.WARNED, ""),
      Arguments.of("h4", "a record pattern", Said.READ, "T[v=ix]", Said.WARNED, ""),
      Arguments.of("h7", "a mapper of a superclass", Said.READ, "T[v=N[id=i, x=x]]", Said.READ, "T[v=N[id=i, x=x]]"),
      Arguments.of(
        "h8",
        "a mapper that is no chain",
        Said.NOTED,
        "mapAll counts every property of S as read, since it hands the whole source to M.IN",
        Said.NOTED,
        "mapAll counts every property of S as read, since it hands the whole source to M.IN"
      ),
      Arguments.of("h13", "a switch on a property", Said.READ, "T[v=x]", Said.WARNED, ""),
      Arguments.of("k2", "except through a superclass", Said.READ, "T[id=i]", Said.READ, "T[id=i]"),
      Arguments.of(
        "k3",
        "except where one place reads it",
        Said.READ,
        "T[c=c, z=z, d=d]",
        Said.READ,
        "T[c=c, z=z, d=d]"
      ),
      Arguments.of(
        "k4",
        "seven unread, proposed as two excepts",
        Said.REFUSED,
        "except(S::a, S::b, S::c, S::d, S::e, S::f).except(S::g)",
        Said.REFUSED,
        "except(S::a, S::b, S::c, S::d, S::e, S::f).except(S::g)"
      ),
      Arguments.of("k4fix", "the two excepts as proposed", Said.READ, "T[id=i]", Said.READ, "T[id=i]"),
      Arguments.of("k6", "getters proposed by their own names", Said.REFUSED, "S::isGood", Said.REFUSED, "S::isGood"),
      Arguments.of("k6fix", "the getters as proposed", Said.READ, "T[id=i]", Said.READ, "T[id=i]"),
      Arguments.of(
        "s1",
        "a switch handing each case of a sealed source to its mapper",
        Said.READ,
        "T[id=i, payload=PP[lines=l]]",
        Said.WARNED,
        ""
      ),
      Arguments.of("s24", "a map's value read in a lambda", Said.REFUSED, "no word reads S.m.secret", Said.WARNED, ""),
      Arguments.of("s26", "an array's elements streamed", Said.REFUSED, "no word reads S.ads.secret", Said.WARNED, ""),
      Arguments.of(
        "s31",
        "List::getFirst between steps",
        Said.REFUSED,
        "no word reads S.ads.secret",
        Said.REFUSED,
        "no word reads S.ads.secret"
      ),
      Arguments.of("v16", "a map entry's value", Said.REFUSED, "no word reads S.e.secret", Said.WARNED, ""),
      Arguments.of(
        "s20",
        "a record's method named as a getter",
        Said.NOTED,
        "mapAll does not ask about S.getSecret()",
        Said.NOTED,
        "mapAll does not ask about S.getSecret()"
      ),
      Arguments.of(
        "s11",
        "an abstract class, whose subclasses are not known",
        Said.NOTED,
        "telescope cannot see every subclass of Pay at S.pay, so mapAll asks only about the properties of Pay",
        Said.WARNED,
        ""
      ),
      Arguments.of("v29", "a list of an unbounded wildcard, excepted", Said.READ, "T[v=i]", Said.WARNED, ""),
      Arguments.of("s22", "a map's values streamed", Said.REFUSED, "no word reads S.m.secret", Said.WARNED, ""),
      Arguments.of(
        "s23",
        "a map's entries streamed, the key read",
        Said.REFUSED,
        "no word reads S.m.secret",
        Said.WARNED,
        ""
      ),
      Arguments.of(
        "s10",
        "a wildcard standing for a bounded variable",
        Said.REFUSED,
        "no word reads S.b.value.secret",
        Said.WARNED,
        ""
      ),
      Arguments.of("n17", "the source itself as the value", Said.READ, "T[v=S[", Said.WARNED, ""),
      Arguments.of(
        "u1",
        "a method of the JDK the walk has never seen",
        Said.NOTED,
        "telescope cannot see what List.subList reads of Ad, so mapAll counts S.ads as read whole",
        Said.WARNED,
        ""
      ),
      Arguments.of(
        "u2",
        "a holder of the JDK the walk has never seen",
        Said.NOTED,
        "telescope cannot see what AtomicReference.get reads of Ad, so mapAll counts S.ref as read whole",
        Said.NOTED,
        "telescope cannot see what AtomicReference at S.ref holds of Ad, so mapAll does not ask about it"
      ),
      Arguments.of(
        "u3",
        "a list read for its size alone",
        Said.REFUSED,
        "no word reads S.ads beyond its size",
        Said.WARNED,
        ""
      ),
      Arguments.of("u3fix", "the list read for its size, excepted", Said.READ, "T[n=1]", Said.WARNED, ""),
      Arguments.of(
        "tonull",
        "a target that stays empty",
        Said.READ,
        "T[name=Ada, note=null]",
        Said.READ,
        "T[name=Ada, note=null]"
      ),
      Arguments.of(
        "tonullsource",
        "a target that stays empty reads nothing of a source property of its name",
        Said.REFUSED,
        "no word reads S.note",
        Said.REFUSED,
        "no word reads S.note"
      ),
      Arguments.of(
        "partner",
        "an anonymizer into a class of its own",
        Said.READ,
        "PartnerCustomer[number=C-9, name=***, country=DE]",
        Said.READ,
        "PartnerCustomer[number=C-9, name=***, country=DE]"
      ),
      Arguments.of(
        "partnerphone",
        "the anonymized class gaining a property",
        Said.REFUSED,
        "no word reads Customer.phone",
        Said.REFUSED,
        "no word reads Customer.phone"
      ),
      Arguments.of(
        "same",
        "a class mapped into itself",
        Said.NOTED,
        "mapAll from S to S copies every property by name, so it cannot notice one S gains",
        Said.NOTED,
        "mapAll from S to S copies every property by name, so it cannot notice one S gains"
      ),
      Arguments.of(
        "sameplain",
        "a class mapped into itself by map",
        Said.READ,
        "S[number=C-9, name=Ada]",
        Said.READ,
        "S[number=C-9, name=Ada]"
      ),
      Arguments.of(
        "s2",
        "a method handed a whole sealed source",
        Said.REFUSED,
        "Fn.payload is handed the whole E, so telescope cannot see what it reads: read those properties in words," +
          " hand each case to its mapper in a switch, or name them in except",
        Said.REFUSED,
        "Fn.payload is handed the whole E, so telescope cannot see what it reads: read those properties in words," +
          " hand each case to its mapper in a switch, or name them in except"
      )
    );
  }

  @ParameterizedTest(name = "{0}: {1}")
  @MethodSource("cases")
  @DisplayName("each way of reading a source is read, refused or noted, on both paths")
  void readRefusedOrNoted(
    final String id,
    final String what,
    final Said generated,
    final String generatedWords,
    final Said runtime,
    final String runtimeWords
  ) {
    final var sources = sources(id);
    final var plain = ProcessorHarness.compileFully(List.of(), List.of("-parameters"), sources);
    assertTrue(plain.success(), () -> id + " compiles without the processor: " + plain.errorMessages());
    final var processed = ProcessorHarness.compileFully(
      List.of(new BridgeProcessor()),
      List.of("-parameters"),
      sources
    );
    final var errors = new ArrayList<String>();
    final var notes = new ArrayList<String>();
    for (final var d : processed.diagnostics()) {
      final var message = d.getMessage(Locale.ROOT);
      if (d.getKind() == Diagnostic.Kind.ERROR) errors.add(message);
      if (d.getKind() == Diagnostic.Kind.NOTE && message.contains("mapAll")) notes.add(message);
    }
    final var onGenerated = errors.isEmpty()
      ? run(ApplyColumns.loader(processed), notes)
      : new Heard(Said.REFUSED, errors.getFirst());
    assertEquals(generated, onGenerated.said(), () -> id + " on the generated path: " + onGenerated.words());
    assertTrue(
      onGenerated.words().contains(generatedWords),
      () -> id + " on the generated path: " + onGenerated.words()
    );
    final var onRuntime = run(ApplyColumns.loader(plain), new ArrayList<>());
    assertEquals(runtime, onRuntime.said(), () -> id + " on the runtime path: " + onRuntime.words());
    assertTrue(onRuntime.words().contains(runtimeWords), () -> id + " on the runtime path: " + onRuntime.words());
  }

  /** What a path said, and in which words. */
  private record Heard(Said said, String words) {}

  /**
   * Runs the case's {@code Main} in {@code loader}, hearing what it prints and what telescope logs,
   * beside {@code notes}, the processor's.
   */
  private static Heard run(final ClassLoader loader, final List<String> notes) {
    final var logged = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord logRecord) {
        logged.add(logRecord.getLevel() + ": " + logRecord.getMessage());
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    final var root = Logger.getLogger("");
    final var printed = new ByteArrayOutputStream();
    final var out = System.out;
    root.addHandler(handler);
    synchronized (MapAllCasesTest.class) {
      System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
      try {
        Class.forName("m.Main", true, loader).getMethod("main", String[].class).invoke(null, (Object) new String[0]);
      } catch (final InvocationTargetException e) {
        throw new IllegalStateException("main threw", e.getCause());
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      } finally {
        System.setOut(out);
        root.removeHandler(handler);
      }
    }
    final var line = printed.toString(StandardCharsets.UTF_8).strip();
    final var result = line.startsWith("r | ") ? line.substring(4) : line;
    if (result.startsWith("IllegalStateException: ")) return new Heard(Said.REFUSED, result);
    for (final var entry : logged)
      if (entry.startsWith("INFO: ") && entry.contains("mapAll")) notes.add(entry.substring(6));
    if (!notes.isEmpty()) return new Heard(Said.NOTED, String.join("\n", notes));
    for (final var entry : logged) {
      if (entry.startsWith("WARNING: ") && entry.contains("what a lambda reads is not known")) return new Heard(
        Said.WARNED,
        entry
      );
    }
    return new Heard(Said.READ, result);
  }

  private static final Pattern CASE = Pattern.compile("^//CASE (\\S+)$", Pattern.MULTILINE);

  /**
   * The case {@code id}'s sources, each in the package its folder names, as the cases file holds
   * them.
   */
  private static JavaFileObject[] sources(final String id) {
    final var cases = cases(read());
    final var text = cases.get(id);
    assertTrue(text != null, () -> "no case " + id);
    final var sources = new ArrayList<JavaFileObject>();
    for (final var section : text.split("(?m)^//FILE +")) {
      if (section.isBlank()) continue;
      final var newline = section.indexOf('\n');
      final var path = section.substring(0, newline).strip();
      final var slash = path.lastIndexOf('/');
      final var pkg = path.substring(0, slash).replace('/', '.');
      final var name = path.substring(slash + 1, path.length() - ".java".length());
      final var body = section.substring(newline + 1).replace("//HELP", HELP);
      sources.add(ProcessorHarness.source(pkg + "." + name, "package " + pkg + ";\n" + HEADER + body));
    }
    return sources.toArray(JavaFileObject[]::new);
  }

  /** The cases file, each case's text by its id. */
  private static Map<String, String> cases(final String file) {
    final var cases = new LinkedHashMap<String, String>();
    final var matcher = CASE.matcher(file);
    String id = null;
    var start = 0;
    while (matcher.find()) {
      if (id != null) cases.put(id, file.substring(start, matcher.start()));
      id = matcher.group(1);
      start = matcher.end();
    }
    if (id != null) cases.put(id, file.substring(start));
    return cases;
  }

  private static String read() {
    try (final var in = MapAllCasesTest.class.getResourceAsStream("/mapall/cases.txt")) {
      assertTrue(in != null, "the cases file is on the test class path");
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}

package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import javax.tools.JavaFileObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A value refused is named by where it was sent, the source properties read for it, never by the
 * target property a word fills: in {@code map}'s refusal, in {@code check}'s problems and in {@code
 * trace}, alike on the generated and the runtime path.
 */
class SentPlaceTest {

  private static final String MODEL = """
    sp.Country
    public enum Country { DE, ES }
    sp.AddrIn
    public record AddrIn(String street, String country, Integer n) {}
    sp.Address
    public record Address(String street, Country country) {}
    sp.Holder
    public record Holder(AddrIn inner) {}
    sp.LineIn
    public record LineIn(String sku, String quantity) {}
    sp.Line
    public record Line(String sku, int quantity) {}
    sp.PayIn
    public sealed interface PayIn permits PayIn.Card { record Card(String digits) implements PayIn {} }
    sp.Pay
    public sealed interface Pay permits Pay.Card { record Card(int digits) implements Pay {} }
    sp.Row
    public record Row(String countryCode, String amountText, String flag, Integer cnt, AddrIn addr, Holder holder, java.util.List<LineIn> items, java.util.Map<String, LineIn> byKey, PayIn payment) {
      static Row ok() {
        return new Row("DE", "1", "true", 1, new AddrIn("s", "DE", 1), new Holder(new AddrIn("s", "DE", 1)), java.util.List.of(), java.util.Map.of(), new PayIn.Card("1"));
      }
      Row withCountryCode(String v) { return new Row(v, amountText, flag, cnt, addr, holder, items, byKey, payment); }
      Row withAmountText(String v) { return new Row(countryCode, v, flag, cnt, addr, holder, items, byKey, payment); }
      Row withFlag(String v) { return new Row(countryCode, amountText, v, cnt, addr, holder, items, byKey, payment); }
      Row withCnt(Integer v) { return new Row(countryCode, amountText, flag, v, addr, holder, items, byKey, payment); }
      Row withAddr(AddrIn v) { return new Row(countryCode, amountText, flag, cnt, v, holder, items, byKey, payment); }
      Row withHolder(Holder v) { return new Row(countryCode, amountText, flag, cnt, addr, v, items, byKey, payment); }
      Row withItems(java.util.List<LineIn> v) { return new Row(countryCode, amountText, flag, cnt, addr, holder, v, byKey, payment); }
      Row withByKey(java.util.Map<String, LineIn> v) { return new Row(countryCode, amountText, flag, cnt, addr, holder, items, v, payment); }
      Row withPayment(PayIn v) { return new Row(countryCode, amountText, flag, cnt, addr, holder, items, byKey, v); }
    }
    sp.OutCountry
    public record OutCountry(Country country) {}
    sp.OutAmount
    public record OutAmount(int amount) {}
    sp.OutVip
    public record OutVip(boolean vip) {}
    sp.OutCount
    public record OutCount(int count) {}
    sp.OutAddress
    public record OutAddress(Address address) {}
    sp.OutLines
    public record OutLines(java.util.List<Line> lines) {}
    sp.OutCodes
    public record OutCodes(java.util.Map<String, Line> byCode) {}
    sp.OutPay
    public record OutPay(Pay pay) {}
    sp.Contact
    public record Contact(Address address) {}
    sp.HolderOut
    public record HolderOut(Address inner) {}
    sp.OutHolder
    public record OutHolder(HolderOut box) {}
    sp.Mappers
    import static io.github.eschizoid.telescope.Telescope.map;
    import io.github.eschizoid.telescope.conversion.*;
    public interface Mappers {
      Mapper<AddrIn, Address> ADDR = map(AddrIn.class).to(Address.class);
      Mapper<LineIn, Line> LINE = map(LineIn.class).to(Line.class);
      Mapper<PayIn, Pay> PAY = map(PayIn.class).to(Pay.class);
      Mapper<Row, OutCountry> ENUM = map(Row.class).to(OutCountry.class).set(OutCountry::country).from(Row::countryCode);
      Mapper<Row, OutAmount> NUMBER = map(Row.class).to(OutAmount.class).set(OutAmount::amount).from(Row::amountText);
      Mapper<Row, OutVip> BOOLEAN = map(Row.class).to(OutVip.class).set(OutVip::vip).from(Row::flag);
      Mapper<Row, OutCount> PRIMITIVE = map(Row.class).to(OutCount.class).set(OutCount::count).from(Row::cnt);
      Mapper<Row, OutCount> PRIMITIVE_PATH = map(Row.class).to(OutCount.class).set(OutCount::count).from(Row::addr, AddrIn::n);
      Mapper<Row, OutCountry> PATH = map(Row.class).to(OutCountry.class).set(OutCountry::country).from(Row::addr, AddrIn::country);
      Mapper<Row, OutAddress> NESTED = map(Row.class).to(OutAddress.class).set(OutAddress::address).from(Row::addr, ADDR);
      Mapper<Holder, HolderOut> HOLDER = map(Holder.class).to(HolderOut.class).set(HolderOut::inner).from(Holder::inner, ADDR);
      Mapper<Row, OutHolder> NESTED_DEEP = map(Row.class).to(OutHolder.class).set(OutHolder::box).from(Row::holder, HOLDER);
      Mapper<Row, OutLines> LIST = map(Row.class).to(OutLines.class).set(OutLines::lines).from(Row::items, LINE);
      Mapper<Row, OutCodes> MAP = map(Row.class).to(OutCodes.class).set(OutCodes::byCode).from(Row::byKey, LINE);
      Mapper<Row, OutPay> SEALED = map(Row.class).to(OutPay.class).set(OutPay::pay).from(Row::payment, PAY);
      Mapper<Row, Address> ADDRESS = map(Row.class).to(Address.class).set(Address::street).to(null).set(Address::country).from(Row::countryCode);
      Mapper<Row, Contact> WHOLE = map(Row.class).to(Contact.class).set(Contact::address).from(ADDRESS);
    }
    sp.Run
    import io.github.eschizoid.telescope.conversion.*;
    import java.util.*;
    public final class Run {
      static String one(final Mapper<Row, ?> m, final Row in) {
        String mapped;
        try {
          m.map(in);
          mapped = "mapped";
        } catch (RuntimeException e) {
          mapped = e.getMessage().lines().findFirst().orElse("");
        }
        final var checked = m.check(in);
        final var problems = checked instanceof Checked.Refused<?> r ? r.problems().toString() : "accepted";
        final var traced = m.trace(in).toString().lines().findFirst().orElse("");
        return mapped + "\\n" + problems + "\\n" + traced;
      }
      public static String run() {
        final var ok = Row.ok();
        final var bad = new AddrIn("s", "XX", 1);
        final var line = new LineIn("b", "x");
        return String.join("\\n",
          one(Mappers.ENUM, ok.withCountryCode("XX")),
          one(Mappers.NUMBER, ok.withAmountText("z")),
          one(Mappers.BOOLEAN, ok.withFlag("maybe")),
          one(Mappers.PRIMITIVE, ok.withCnt(null)),
          one(Mappers.PRIMITIVE_PATH, ok.withAddr(new AddrIn("s", "DE", null))),
          one(Mappers.PATH, ok.withAddr(bad)),
          one(Mappers.NESTED, ok.withAddr(bad)),
          one(Mappers.NESTED_DEEP, ok.withHolder(new Holder(bad))),
          one(Mappers.LIST, ok.withItems(List.of(new LineIn("a", "1"), line))),
          one(Mappers.MAP, ok.withByKey(Map.of("k", line))),
          one(Mappers.SEALED, ok.withPayment(new PayIn.Card("x"))),
          one(Mappers.WHOLE, ok.withCountryCode("XX")));
      }
    }
    """;

  @Test
  @DisplayName("a refused value is named where it was sent, never by the property a word fills, on both paths")
  void namedWhereItWasSent() {
    final var expected = new StringBuilder();
    for (final var c : new String[][] {
      { "ENUM", "OutCountry", "countryCode", "not one of DE, ES" },
      { "NUMBER", "OutAmount", "amountText", "not a number" },
      { "BOOLEAN", "OutVip", "flag", "not true or false" },
      { "PRIMITIVE", "OutCount", "cnt", "missing" },
      { "PRIMITIVE_PATH", "OutCount", "addr.n", "missing" },
      { "PATH", "OutCountry", "addr.country", "not one of DE, ES" },
      { "NESTED", "OutAddress", "addr.country", "not one of DE, ES" },
      { "NESTED_DEEP", "OutHolder", "holder.inner.country", "not one of DE, ES" },
      { "LIST", "OutLines", "items[1].quantity", "not a number" },
      { "MAP", "OutCodes", "byKey[k].quantity", "not a number" },
      { "SEALED", "OutPay", "payment.digits", "not a number" },
      { "WHOLE", "Contact", "countryCode", "not one of DE, ES" },
    }) {
      final var made = "Mappers." + c[0] + " could not make " + article(c[1]) + c[1] + ": " + c[2] + " is " + c[3];
      if (!expected.isEmpty()) expected.append('\n');
      expected
        .append(made)
        .append('\n')
        .append("[")
        .append(c[2])
        .append(" is ")
        .append(c[3])
        .append("]\n")
        .append(made);
    }
    assertEquals(expected.toString(), bothPaths());
  }

  private static String article(final String noun) {
    return "AEIOU".indexOf(noun.charAt(0)) >= 0 ? "an " : "a ";
  }

  /** What {@code sp.Run.run} gives, the same on the runtime and generated path. */
  private static String bothPaths() {
    final var sources = new ArrayList<JavaFileObject>();
    final var lines = MODEL.split("\n");
    var i = 0;
    while (i < lines.length) {
      final var name = lines[i++];
      final var body = new StringBuilder("package sp;\n");
      while (i < lines.length && !lines[i].matches("sp\\.\\w+")) body.append(lines[i++]).append('\n');
      sources.add(ProcessorHarness.source(name, body.toString()));
    }
    final var columns = new ApplyColumns(sources.toArray(JavaFileObject[]::new));
    final var runtime = ApplyColumns.run(columns.runtime, "sp.Run", "run");
    assertEquals(runtime, ApplyColumns.run(columns.generated, "sp.Run", "run"), "both paths name one place");
    return runtime;
  }
}

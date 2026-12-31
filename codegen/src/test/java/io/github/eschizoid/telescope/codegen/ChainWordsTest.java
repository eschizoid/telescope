package io.github.eschizoid.telescope.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.regex.Pattern;
import javax.annotation.processing.Processor;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a user of a {@code map(...).to(...)} mapper reads when it is refused: the same words at
 * compile time and on first use, none of them the older form's (a row, a pair, a bridge, a chain or
 * the runtime path), each cause produced by compiling and running a mapper that has it.
 */
class ChainWordsTest {

  /** Words a mapper's user should not have to know. */
  private static final Pattern OLDER_WORDS = Pattern.compile(
    "\\b(chains?|rows?|pairs?|bridges?|Bridge)\\b|runtime path"
  );

  private static int compilations = 0;

  /** The model {@code types} with the interface {@code M} declaring {@code mappers}. */
  private static String model(final String pkg, final String mappers, final String types) {
    return (
      "package " +
      pkg +
      ";\nimport static io.github.eschizoid.telescope.Telescope.map;\n" +
      "import static io.github.eschizoid.telescope.Telescope.mapStrict;\n" +
      "import io.github.eschizoid.telescope.conversion.Mapper;\nimport java.util.*;\nimport java.time.*;\n" +
      "public interface M {\n" +
      mappers +
      "\n}\n" +
      types
    );
  }

  /**
   * What the processor reports, and what the mapper {@code M.X} throws on first use with no
   * processor.
   */
  private record Said(List<String> compiled, String thrown, List<String> logged) {}

  @SuppressWarnings("unchecked")
  private static Said said(final String mappers, final String types) throws IOException {
    final var pkg = "w" + ++compilations;
    final var source = model(pkg, mappers, types);
    final var processed = ProcessorHarness.compileFully(
      List.<Processor>of(new MapperProcessor()),
      List.of(),
      ProcessorHarness.source(pkg + ".M", source)
    );
    final var compiled = new ArrayList<String>();
    for (final var d : processed.diagnostics()) {
      if (d.getKind() == Diagnostic.Kind.OTHER) continue;
      final var message = d.getMessage(Locale.ROOT);
      if (message.contains("auxiliary class")) continue;
      compiled.add(message.replace("\n  ", "\n"));
    }
    if (mappers.isEmpty()) return new Said(compiled, null, List.of());
    final var plain = ProcessorHarness.compileFully(List.of(), List.of(), ProcessorHarness.source(pkg + ".M", source));
    assertTrue(plain.success(), () -> plain.diagnostics().toString());
    final var dir = Files.createTempDirectory("chain-words");
    for (final var e : plain.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    final var logged = new ArrayList<String>();
    final var handler = new Handler() {
      @Override
      public void publish(final LogRecord record) {
        logged.add(new SimpleFormatter().formatMessage(record));
      }

      @Override
      public void flush() {}

      @Override
      public void close() {}
    };
    final var logger = Logger.getLogger("io.github.eschizoid.telescope");
    logger.addHandler(handler);
    String thrown = null;
    try (
      final var loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, ChainWordsTest.class.getClassLoader())
    ) {
      final var mapper = (Mapper<Object, Object>) loader.loadClass(pkg + ".M").getField("X").get(null);
      mapper.map(null);
    } catch (final IllegalStateException refused) {
      thrown = refused.getMessage();
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    } finally {
      logger.removeHandler(handler);
    }
    return new Said(compiled, thrown, logged);
  }

  /**
   * The refusal of {@code types}' mapper {@code M.X}, the same on both paths and in a mapper's
   * words.
   */
  private static String refusal(final String mappers, final String types) throws IOException {
    final var said = said(mappers, types);
    assertEquals(1, said.compiled().size(), () -> String.join("\n", said.compiled()));
    assertEquals(said.compiled().getFirst(), said.thrown());
    assertFalse(OLDER_WORDS.matcher(said.thrown()).find(), said.thrown());
    return said.thrown();
  }

  private static final String X = "Mapper<A, B> X = map(A.class).to(B.class);";

  @Test
  @DisplayName("a number that could lose its value is refused with a step to write instead")
  void narrowing() throws IOException {
    assertEquals(
      "M.X cannot fill q: a long may not fit an int\n" +
        "\n" +
        "  FIELD  TYPE  COMES FROM\n" +
        "  q      int   A.q, a long\n" +
        "\n" +
        "  WRITE  .set(B::q).from(A::q, Math::toIntExact)\n" +
        "         throws when it does not fit",
      refusal(X, "record A(long q) {}\nrecord B(int q) {}")
    );
  }

  @Test
  @DisplayName("a date written as text, or text read as a date, is refused with the step that names a format")
  void dateAndText() throws IOException {
    assertEquals(
      "M.X cannot fill d: a LocalDate needs a format to become a String\n" +
        "\n" +
        "  FIELD  TYPE    COMES FROM\n" +
        "  d      String  A.d, a LocalDate\n" +
        "\n" +
        "  WRITE  .set(B::d).from(A::d, …::format)\n" +
        "         a DateTimeFormatter constant of yours",
      refusal(X, "record A(LocalDate d) {}\nrecord B(String d) {}")
    );
    assertEquals(
      "M.X cannot fill d: a String needs a format to become a LocalDate\n" +
        "\n" +
        "  FIELD  TYPE       COMES FROM\n" +
        "  d      LocalDate  A.d, a String\n" +
        "\n" +
        "  WRITE  .set(B::d).from(A::d, …)\n" +
        "         a method that reads your format, as LocalDate::parse",
      refusal(X, "record A(String d) {}\nrecord B(LocalDate d) {}")
    );
  }

  @Test
  @DisplayName("two types no rule turns one into the other are refused by their simple names")
  void noRule() throws IOException {
    assertEquals(
      "M.X cannot fill c: nothing turns a List<String> into a Map<String, String>\n" +
        "\n" +
        "  FIELD  TYPE                 COMES FROM\n" +
        "  c      Map<String, String>  A.c, a List<String>\n" +
        "\n" +
        "  WRITE  .set(B::c).from(A::c, …)\n" +
        "         a method of yours that takes a List<String>",
      refusal(X, "record A(List<String> c) {}\nrecord B(Map<String, String> c) {}")
    );
    refusal(X, "record C(String s) {}\nrecord A(C c) {}\nrecord B(String c) {}");
    assertEquals(
      "M.X cannot fill q: nothing turns a UUID into a String\n" +
        "\n" +
        "  FIELD  TYPE    COMES FROM\n" +
        "  q      String  A.q, a UUID\n" +
        "\n" +
        "  WRITE  .set(B::q).from(A::q, …)\n" +
        "         a method of yours that takes a UUID",
      refusal(X, "record A(UUID q) {}\nrecord B(String q) {}")
    );
    refusal(
      X,
      "sealed interface S permits S1 {}\nrecord S1(String x) implements S {}\nclass T {}\nrecord A(S s) {}\nrecord B(T s) {}"
    );
  }

  /** A date written as text below the mapper's own classes, in {@code C} and {@code D}. */
  private static final String DATE_BELOW =
    "record C(String d) {}\nrecord D(LocalDate d) {}\nrecord A(C c) {}\nrecord B(D c) {}";

  @Test
  @DisplayName(
    "two types refused below the mapper's classes offer a mapper of the class holding them, not another type for it"
  )
  void typesRefusedBelow() throws IOException {
    assertEquals(
      "M.X cannot fill c.d: a String needs a format to become a LocalDate\n" +
        "\n" +
        "  FIELD  TYPE       COMES FROM\n" +
        "  c.d    LocalDate  C.d, a String\n" +
        "\n" +
        "  WRITE  .set(B::c).from(A::c, …)\n" +
        "         a mapper of C to D\n" +
        "  WITH   .set(D::d).from(C::d, …)\n" +
        "         in that mapper: a method that reads your format, as LocalDate::parse",
      refusal(X, DATE_BELOW)
    );
    final var fixed = said(
      "Mapper<C, D> Y = map(C.class).to(D.class).set(D::d).from(C::d, LocalDate::parse);\n" +
        "Mapper<A, B> X = map(A.class).to(B.class).set(B::c).from(A::c, Y);",
      DATE_BELOW
    );
    assertEquals(List.of(), fixed.compiled());
    assertNull(fixed.thrown());
  }

  /** A list whose elements' class lacks a property the target's elements have. */
  private static final String ITEMS =
    "record F(String s) {}\nrecord H(String s, int q) {}\nrecord E(List<F> items) {}\nrecord G(List<H> items) {}";

  @Test
  @DisplayName(
    "a property of a list's elements nothing fills offers a mapper of the elements first, named by each on the list"
  )
  void unfilledInAList() throws IOException {
    assertEquals(
      "M.X cannot fill items.q: F has no q\n" +
        "\n" +
        "  FIELD    TYPE  COMES FROM\n" +
        "  items.q  int   nothing: F has no q\n" +
        "\n" +
        "  WRITE  .each(G::items, …)\n" +
        "         a mapper of F to H that sets q\n" +
        "  OR     int q\n" +
        "         in F\n" +
        "  OR     take q out of H",
      refusal("Mapper<E, G> X = map(E.class).to(G.class);", ITEMS)
    );
    final var fixed = said(
      "Mapper<F, H> FH = map(F.class).to(H.class).set(H::q).to(0);\n" +
        "Mapper<E, G> X = map(E.class).to(G.class).each(G::items, FH);",
      ITEMS
    );
    assertEquals(List.of(), fixed.compiled());
    assertNull(fixed.thrown());
  }

  /** A sealed interface of two cases, and one class it would become. */
  private static final String SEALED =
    "sealed interface P permits P1, P2 {}\nrecord P1(String l) implements P {}\nrecord P2(String e) implements P {}\n" +
    "record Q(String l) {}\nrecord R(P p) {}\nrecord S(Q p) {}";

  @Test
  @DisplayName("a sealed interface mapped into one class is refused as that, at the mapper's own classes and below")
  void sealedIntoOneClass() throws IOException {
    assertEquals(
      "M.X cannot map P: it is a sealed interface, and Q is one class\n" +
        "\n" +
        "  FIELD  TYPE    COMES FROM\n" +
        "  l      String  nothing: a P is a P1 or a P2, and P2 has no l\n" +
        "\n" +
        "  WRITE  .set(Q::l).from(M::…)\n" +
        "         a static method of yours that takes the P, switches on it and gives the String\n" +
        "  OR     sealed interface Q permits …\n" +
        "         a case of Q for P1 and for P2",
      refusal("Mapper<P, Q> X = map(P.class).to(Q.class);", SEALED)
    );
    assertEquals(
      "M.X cannot fill p: P is a sealed interface, and Q is one class\n" +
        "\n" +
        "  FIELD  TYPE  COMES FROM\n" +
        "  p      Q     R.p, a P\n" +
        "\n" +
        "  WRITE  .set(S::p).from(R::p, …)\n" +
        "         a method of yours that switches on P and gives a Q\n" +
        "  OR     sealed interface Q permits …\n" +
        "         a case of Q for P1 and for P2",
      refusal("Mapper<R, S> X = map(R.class).to(S.class);", SEALED)
    );
    final var fixed = said(
      "static Q q(P p) {\n" +
        "  return switch (p) {\n" +
        "    case P1 one -> new Q(one.l());\n" +
        "    case P2 two -> new Q(two.e());\n" +
        "  };\n" +
        "}\n" +
        "Mapper<R, S> X = map(R.class).to(S.class).set(S::p).from(R::p, M::q);",
      SEALED
    );
    assertEquals(List.of(), fixed.compiled());
    assertNull(fixed.thrown());
  }

  @Test
  @DisplayName("an interface, a raw list or two maps' keys on the target's side are refused with what to write")
  void interfaceRawAndKeys() throws IOException {
    assertEquals(
      "M.X cannot fill customer: Named is an interface, so there is no class to make from a Customer\n" +
        "\n" +
        "  FIELD     TYPE   COMES FROM\n" +
        "  customer  Named  WithCustomer.customer, a Customer\n" +
        "\n" +
        "  WRITE  .set(WithNamed::customer).from(WithCustomer::customer, …)\n" +
        "         a method of yours that takes a Customer and gives a Named",
      refusal(
        "Mapper<WithCustomer, WithNamed> X = map(WithCustomer.class).to(WithNamed.class);",
        "record Customer(String name) {}\ninterface Named { String name(); }\nrecord WithCustomer(Customer customer) {}\n" +
          "record WithNamed(Named customer) {}"
      )
    );
    final var raw = "@SuppressWarnings(\"rawtypes\") record RawTags(List tags) {}\nrecord Tags(List<String> tags) {}";
    assertEquals(
      "M.X cannot fill tags: RawTags.tags is a List without <…>, so nothing says what it holds\n" +
        "\n" +
        "  FIELD  TYPE          COMES FROM\n" +
        "  tags   List<String>  RawTags.tags, a List\n" +
        "\n" +
        "  WRITE  List<String> tags\n" +
        "         in RawTags",
      refusal("Mapper<RawTags, Tags> X = map(RawTags.class).to(Tags.class);", raw)
    );
    final var typed = said(
      "Mapper<RawTags, Tags> X = map(RawTags.class).to(Tags.class);",
      "record RawTags(List<String> tags) {}\nrecord Tags(List<String> tags) {}"
    );
    assertEquals(List.of(), typed.compiled());
    assertNull(typed.thrown());
    assertEquals(
      "M.X cannot fill stock: its keys are Long, and the keys of StockByName.stock are String\n" +
        "\n" +
        "  FIELD  TYPE                COMES FROM\n" +
        "  stock  Map<Long, Integer>  StockByName.stock, a Map<String, Integer>\n" +
        "\n" +
        "  WRITE  .set(StockById::stock).from(StockByName::stock, …)\n" +
        "         a static method of yours that takes the Map<String, Integer> and gives a Map<Long, Integer>",
      refusal(
        "Mapper<StockByName, StockById> X = map(StockByName.class).to(StockById.class);",
        "record StockByName(Map<String, Integer> stock) {}\nrecord StockById(Map<Long, Integer> stock) {}"
      )
    );
  }

  /** Two sealed interfaces whose first source case has every property of two target cases. */
  private static final String TWO_FIT =
    "sealed interface Pay2 permits Card2, Cash2 {}\nrecord Card2(String last4, String email) implements Pay2 {}\n" +
    "record Cash2(String currency) implements Pay2 {}\n" +
    "sealed interface View2 permits CardView2, PayPalView2, CashView2 {}\n" +
    "record CardView2(String last4) implements View2 {}\nrecord PayPalView2(String email) implements View2 {}\n" +
    "record CashView2(String currency) implements View2 {}\nrecord Pay2Holder(Pay2 payment) {}\n" +
    "record View2Holder(View2 payment) {}";

  /** A sealed interface whose own method gives the order's id, and a message the mapper fills. */
  private static final String EVENTS =
    "sealed interface OrderEvent permits Placed, Shipped { String orderId(); }\n" +
    "record Placed(String orderId) implements OrderEvent {}\nrecord Shipped(String orderId) implements OrderEvent {}\n";

  /** The mapper of the events, whose words fill every property of the message but one it gains. */
  private static final String EVENT_MAPPER =
    "Mapper<OrderEvent, Message> X = mapStrict(OrderEvent.class).to(Message.class)\n" +
    "  .set(Message::orderId).from(OrderEvent::orderId)\n" +
    "  .set(Message::text).to(\"x\");";

  @Test
  @DisplayName("a sealed interface of properties of its own, mapped with words, is refused for the one field it lacks")
  void sealedWithWordsNamesTheField() throws IOException {
    final var works = said(EVENT_MAPPER, EVENTS + "record Message(String orderId, String text) {}");
    assertEquals(List.of(), works.compiled());
    assertNull(works.thrown());
    assertEquals(
      "M.X cannot fill region: OrderEvent has no region\n" +
        "\n" +
        "  FIELD   TYPE    COMES FROM\n" +
        "  region  String  nothing: OrderEvent has no region\n" +
        "\n" +
        "  WRITE  .set(Message::region).from(…)\n" +
        "         the property of OrderEvent that holds it\n" +
        "  OR     .set(Message::region).to(null)\n" +
        "         left empty on purpose",
      refusal(EVENT_MAPPER, EVENTS + "record Message(String orderId, String text, String region) {}")
    );
  }

  @Test
  @DisplayName("a case that fits two cases, or none, offers a method that switches on the cases, and it compiles")
  void casesOfferASwitch() throws IOException {
    assertEquals(
      "M.X cannot choose a case for Card2: it has every property of CardView2 and of PayPalView2\n" +
        "\n" +
        "  Card2        last4, email\n" +
        "  CardView2    last4\n" +
        "  PayPalView2  email\n" +
        "\n" +
        "  WRITE  static View2 view2(Pay2 pay2)\n" +
        "         a method of yours that switches on Pay2, named in from(…)\n" +
        "  OR     a property in PayPalView2 that Card2 lacks",
      refusal("Mapper<Pay2Holder, View2Holder> X = map(Pay2Holder.class).to(View2Holder.class);", TWO_FIT)
    );
    final var switched = said(
      "static View2 view2(Pay2 pay2) {\n" +
        "  return switch (pay2) {\n" +
        "    case Card2 card -> new CardView2(card.last4());\n" +
        "    case Cash2 cash -> new CashView2(cash.currency());\n" +
        "  };\n" +
        "}\n" +
        "Mapper<Pay2Holder, View2Holder> X = map(Pay2Holder.class).to(View2Holder.class)" +
        ".set(View2Holder::payment).from(Pay2Holder::payment, M::view2);",
      TWO_FIT
    );
    assertEquals(List.of(), switched.compiled());
    assertNull(switched.thrown());
    assertEquals(
      "M.X cannot map PayPal3: no case of View3 takes it\n" +
        "\n" +
        "  PayPal3      email\n" +
        "  CardView3    last4           PayPal3 has no last4\n" +
        "  PayPalView3  email, payerId  PayPal3 has no payerId\n" +
        "\n" +
        "  WRITE  String payerId\n" +
        "         in PayPal3\n" +
        "  OR     take payerId out of PayPalView3\n" +
        "  OR     static View3 view3(Pay3 pay3)\n" +
        "         a method of yours that switches on Pay3, named in from(…)",
      refusal(
        "Mapper<Pay3Holder, View3Holder> X = map(Pay3Holder.class).to(View3Holder.class);",
        "sealed interface Pay3 permits Card3, PayPal3 {}\nrecord Card3(String last4) implements Pay3 {}\n" +
          "record PayPal3(String email) implements Pay3 {}\nsealed interface View3 permits CardView3, PayPalView3 {}\n" +
          "record CardView3(String last4) implements View3 {}\n" +
          "record PayPalView3(String email, String payerId) implements View3 {}\nrecord Pay3Holder(Pay3 payment) {}\n" +
          "record View3Holder(View3 payment) {}"
      )
    );
  }

  /** A sealed pair whose card a mapper of its own maps with a line. */
  private static final String CARD_MAPPED =
    "sealed interface Payment permits Card, Cash {}\nrecord Card(String last4) implements Payment {}\n" +
    "record Cash(String currency) implements Payment {}\nsealed interface PaymentView permits CardView, CashView {}\n" +
    "record CardView(String last4) implements PaymentView {}\nrecord CashView(String currency) implements PaymentView {}";

  @Test
  @DisplayName(
    "a case another mapper maps with lines offers the case of a switch that calls it, and the switch compiles"
  )
  void caseMappedElsewhere() throws IOException {
    final var card =
      "Mapper<Card, CardView> CARD = map(Card.class).to(CardView.class).set(CardView::last4).to(\"****\");\n";
    assertEquals(
      "M.X cannot map Card: it would match Card to CardView by name and never use M.CARD\n" +
        "\n" +
        "  WRITE  case Card card -> M.CARD.map(card);\n" +
        "         in a method of yours that switches on Payment, used in place of X\n" +
        "  OR     take the set(...) lines out of M.CARD\n" +
        "         X then maps Card by name",
      refusal(card + "Mapper<Payment, PaymentView> X = map(Payment.class).to(PaymentView.class);", CARD_MAPPED)
    );
    final var switched = said(
      card +
        "Mapper<CashView, CashView> X = map(CashView.class).to(CashView.class);\n" +
        "static PaymentView view(Payment payment) {\n" +
        "  return switch (payment) {\n" +
        "    case Card card -> M.CARD.map(card);\n" +
        "    case Cash cash -> new CashView(cash.currency());\n" +
        "  };\n" +
        "}",
      CARD_MAPPED
    );
    assertEquals(List.of(), switched.compiled());
  }

  @Test
  @DisplayName("an enum constant two lines name is refused showing both lines")
  void constantTwice() throws IOException {
    assertEquals(
      "M.X maps Status.ARCHIVED twice\n" +
        "\n" +
        "  .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)\n" +
        "  .set(StatusView.NEW).from(Status.ARCHIVED)\n" +
        "\n" +
        "  WRITE  one of the two",
      refusal(
        "Mapper<Status, StatusView> X = map(Status.class).to(StatusView.class)\n" +
          "  .set(StatusView.CLOSED).from(Status.ARCHIVED, Status.DELETED)\n" +
          "  .set(StatusView.NEW).from(Status.ARCHIVED);",
        "enum Status { NEW, PAID, ARCHIVED, DELETED }\nenum StatusView { NEW, PAID, CLOSED }"
      )
    );
  }

  @Test
  @DisplayName("a generic interface of yours on both sides with other type arguments offers its own map")
  void genericInterfaceOfYours() throws IOException {
    assertEquals(
      "M.X cannot fill box: a Box<Item> has to become a Box<Line>, and Box is an interface, which telescope cannot" +
        " build\n" +
        "\n" +
        "  FIELD  TYPE       COMES FROM\n" +
        "  box    Box<Line>  Holder.box, a Box<Item>\n" +
        "\n" +
        "  WRITE  .set(View::box).from(s -> s.box().map(…))\n" +
        "         Box's own map, handed the mapper of an Item",
      refusal(
        "Mapper<Holder, View> X = map(Holder.class).to(View.class);",
        "record Item(String sku) {}\nrecord Line(String sku) {}\n" +
          "interface Box<T> { T getValue(); <U> Box<U> map(java.util.function.Function<? super T, ? extends U> each); }\n" +
          "record Holder(Box<Item> box) {}\nrecord View(Box<Line> box) {}"
      )
    );
  }

  @Test
  @DisplayName("a generic abstract class of yours on both sides with other type arguments offers a method of yours")
  void genericAbstractClassOfYours() throws IOException {
    assertEquals(
      "M.X cannot fill box: a Box<Item> has to become a Box<Line>, and Box is an abstract class, which telescope" +
        " cannot build\n" +
        "\n" +
        "  FIELD  TYPE       COMES FROM\n" +
        "  box    Box<Line>  Holder.box, a Box<Item>\n" +
        "\n" +
        "  WRITE  .set(View::box).from(Holder::box, …)\n" +
        "         a method of yours that takes a Box<Item> and gives a Box<Line>",
      refusal(
        "Mapper<Holder, View> X = map(Holder.class).to(View.class);",
        "record Item(String sku) {}\nrecord Line(String sku) {}\n" +
          "abstract class Box<T> { public abstract T getValue(); }\n" +
          "record Holder(Box<Item> box) {}\nrecord View(Box<Line> box) {}"
      )
    );
  }

  @Test
  @DisplayName(
    "an interface source whose getters read the missing properties is refused with the line to write for each"
  )
  void interfaceSource() throws IOException {
    final var mappers = "Mapper<V, B> X = map(V.class).to(B.class);";
    assertEquals(
      "M.X cannot fill s: V is an interface, whose properties are not matched by name\n" +
        "\n" +
        "  WRITE  .set(B::s).from(V::getS)",
      refusal(mappers, "interface V { String getS(); }\nrecord B(String s) {}")
    );
    assertEquals(
      "M.X cannot fill s, ok and n: V is an interface, whose properties are not matched by name\n" +
        "\n" +
        "  WRITE  .set(B::s).from(V::getS)\n" +
        "  AND    .set(B::ok).from(V::isOk)\n" +
        "  AND    .set(B::n).from(…)",
      refusal(mappers, "interface V { String getS(); boolean isOk(); }\nrecord B(String s, boolean ok, int n) {}")
    );
  }

  @Test
  @DisplayName("the line the interface refusal offers compiles, and maps the interface the same on both paths")
  void interfaceSourceLineRuns() throws IOException {
    final var said = said(
      "Mapper<V, B> X = map(V.class).to(B.class).set(B::s).from(V::getS);\n" +
        "static B run() { return X.map(() -> \"shelf\"); }",
      "interface V { String getS(); }\nrecord B(String s) {}"
    );
    assertTrue(said
      .compiled()
      .stream()
      .noneMatch(m -> m.contains("error")), () -> String.join("\n", said.compiled()));
    assertEquals(null, said.thrown());
    assertEquals("B[s=shelf]", ran("Mapper<V, B> X = map(V.class).to(B.class).set(B::s).from(V::getS);", true));
    assertEquals("B[s=shelf]", ran("Mapper<V, B> X = map(V.class).to(B.class).set(B::s).from(V::getS);", false));
  }

  /**
   * What {@code M.X} of an interface {@code V} with {@code getS()} gives for one whose {@code
   * getS()} is {@code "shelf"}, compiled with the processor or without it.
   */
  private static String ran(final String mappers, final boolean processed) throws IOException {
    final var pkg = "w" + ++compilations;
    final var source = model(
      pkg,
      mappers + "\nstatic Object run() { return X.map(() -> \"shelf\"); }",
      "interface V { String getS(); }\nrecord B(String s) {}"
    );
    final var compiled = ProcessorHarness.compileFully(
      processed ? List.<Processor>of(new MapperProcessor()) : List.of(),
      List.of(),
      ProcessorHarness.source(pkg + ".M", source)
    );
    assertTrue(compiled.success(), () -> compiled.diagnostics().toString());
    final var dir = Files.createTempDirectory("chain-words-run");
    for (final var e : compiled.classes().entrySet()) {
      final var file = dir.resolve(e.getKey().replace('.', '/') + ".class");
      Files.createDirectories(file.getParent());
      Files.write(file, e.getValue());
    }
    for (final var e : compiled.resources().entrySet()) {
      final var file = dir.resolve(e.getKey());
      Files.createDirectories(file.getParent());
      Files.writeString(file, e.getValue());
    }
    try (
      final var loader = new URLClassLoader(new URL[] { dir.toUri().toURL() }, ChainWordsTest.class.getClassLoader())
    ) {
      final var m = loader.loadClass(pkg + ".M");
      final var mapper = (Mapper<?, ?>) m.getField("X").get(null);
      assertEquals(processed, mapper.explain().generated());
      return String.valueOf(m.getMethod("run").invoke(null));
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName("an abstract class or a plain interface to build is refused as one nothing can make")
  void cannotMake() throws IOException {
    assertEquals(
      "M.X cannot make a B: it is abstract\n" +
        "\n" +
        "  WRITE  …\n" +
        "         a record or a class with a builder, a constructor of its fields or setters, in place of B",
      refusal(X, "record A(String c) {}\nabstract class B { public abstract String getC(); }")
    );
    assertEquals(
      "M.X cannot make a B: it is an interface\n" +
        "\n" +
        "  WRITE  …\n" +
        "         a record or a class with a builder, a constructor of its fields or setters, in place of B\n" +
        "  OR     sealed interface B permits …\n" +
        "         each case mapped to a case",
      refusal(X, "record A(String c) {}\ninterface B { String getC(); }")
    );
  }

  @Test
  @DisplayName(
    "map keys, enums and an each of other elements are refused in a mapper's words, and two mappers of one pair are not"
  )
  void otherRefusals() throws IOException {
    refusal(X, "enum E1 { X }\nenum E2 { X }\nrecord A(Map<E1, String> m) {}\nrecord B(Map<E2, String> m) {}");
    refusal(X, "enum E1 { X, Y }\nenum E2 { X }\nrecord A(Optional<E1> e) {}\nrecord B(Optional<E2> e) {}");
    refusal(X, "enum E1 { X, Y }\nenum E2 { X }\nrecord A(E1 e) {}\nrecord B(E2 e) {}");
    refusal(
      "Mapper<C, D> INNER = map(C.class).to(D.class);\nMapper<A, B> X = map(A.class).to(B.class).each(B::items, INNER);",
      "record C(String s) {}\nrecord D(String s) {}\nrecord E(String s) {}\nrecord A(List<E> items) {}\nrecord B(List<D> items) {}"
    );
    final var twice = said(
      X + "\nMapper<A, B> Y = map(A.class).to(B.class);",
      "record A(String c) {}\nrecord B(String c) {}"
    );
    assertTrue(twice.compiled().isEmpty(), () -> String.join("\n", twice.compiled()));
  }

  @Test
  @DisplayName("a mapper with no generated code is warned on in a mapper's words, and says it runs slower")
  void noGeneratedCode() throws IOException {
    final var said = said(X, "record A(String c) {}\nrecord B(String c) {}");
    assertEquals(1, said.logged().size(), () -> String.join("\n", said.logged()));
    final var warning = said.logged().getFirst();
    assertTrue(warning.contains("is not checked at compile time and runs slower"), warning);
    assertFalse(OLDER_WORDS.matcher(warning).find(), warning);
    final var held = said(
      "",
      "record A(String c) {}\nrecord B(String c) {}\nclass Holder {\n  Mapper<A, B> x = io.github.eschizoid.telescope.Telescope.map(A.class).to(B.class);\n}\n" +
        "class Outer {\n  static class Inner {\n    static final Mapper<A, B> Y = io.github.eschizoid.telescope.Telescope.map(A.class).to(B.class);\n  }\n}"
    );
    assertEquals(2, held.compiled().size(), () -> String.join("\n", held.compiled()));
    for (final var message : held.compiled()) assertFalse(OLDER_WORDS.matcher(message).find(), message);
  }
}

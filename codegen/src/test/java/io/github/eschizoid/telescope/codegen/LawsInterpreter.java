package io.github.eschizoid.telescope.codegen;

import io.github.eschizoid.telescope.codegen.LawsModel.ApplyModel;
import io.github.eschizoid.telescope.codegen.LawsModel.Cls;
import io.github.eschizoid.telescope.codegen.LawsModel.Each;
import io.github.eschizoid.telescope.codegen.LawsModel.Fixed;
import io.github.eschizoid.telescope.codegen.LawsModel.Kinds;
import io.github.eschizoid.telescope.codegen.LawsModel.Lambda;
import io.github.eschizoid.telescope.codegen.LawsModel.ListOf;
import io.github.eschizoid.telescope.codegen.LawsModel.MapModel;
import io.github.eschizoid.telescope.codegen.LawsModel.MapOf;
import io.github.eschizoid.telescope.codegen.LawsModel.Named;
import io.github.eschizoid.telescope.codegen.LawsModel.Obj;
import io.github.eschizoid.telescope.codegen.LawsModel.Opt;
import io.github.eschizoid.telescope.codegen.LawsModel.Path;
import io.github.eschizoid.telescope.codegen.LawsModel.Prop;
import io.github.eschizoid.telescope.codegen.LawsModel.Rename;
import io.github.eschizoid.telescope.codegen.LawsModel.Scalar;
import io.github.eschizoid.telescope.codegen.LawsModel.SetOf;
import io.github.eschizoid.telescope.codegen.LawsModel.Step;
import io.github.eschizoid.telescope.codegen.LawsModel.Ty;
import io.github.eschizoid.telescope.codegen.LawsModel.Using;
import io.github.eschizoid.telescope.codegen.LawsModel.Word;
import io.github.eschizoid.telescope.codegen.LawsValues.EnumV;
import io.github.eschizoid.telescope.codegen.LawsValues.ObjV;
import io.github.eschizoid.telescope.codegen.LawsValues.SetV;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * What the documented rules of {@code map(...).to(...)} and {@code apply(...).to(...)} give, worked
 * out over plain values with no telescope class: the expected side of every law the machine checks.
 * Each rule is the sentence of {@code docs/mapping.md}, {@code docs/changing-an-object.md} or
 * ADR-0028 and ADR-0029 it cites; where the documents leave a case open, the machine does not
 * invent it.
 */
final class LawsInterpreter {

  private LawsInterpreter() {}

  /**
   * A value the rules refuse: what was sent, or what a step gave, and where it was sent, the source
   * properties and positions it was read through, each level adding its own on the way out.
   */
  static final class Refused extends Exception {

    private static final long serialVersionUID = 1L;

    private final transient ArrayDeque<String> segments = new ArrayDeque<>();

    Refused(final String why) {
      super(why, null, false, false);
    }

    /** The refusal, now inside source property {@code name}. */
    Refused under(final String name) {
      segments.addFirst(name);
      return this;
    }

    /** The refusal, now inside the element at {@code position} of a list or a map. */
    Refused at(final Object position) {
      segments.addFirst("[" + position + "]");
      return this;
    }

    /** Where the refused value was sent: {@code lines[1].quantity}. */
    String place() {
      final var place = new StringBuilder();
      for (final var segment : segments) {
        if (!segment.startsWith("[") && !place.isEmpty()) place.append('.');
        place.append(segment);
      }
      return place.toString();
    }
  }

  // ---- map --------------------------------------------------------------------------------

  /** What {@code MAP.map(source)} gives. */
  static Object map(final MapModel m, final ObjV source) throws Refused {
    if (source == null) return null; // a null source gives a null result
    return object(m, source, m.cls(m.source()), m.cls(m.target()), m.words(), new IdentityHashMap<>());
  }

  private static Object object(
    final MapModel m,
    final ObjV src,
    final Cls s,
    final Cls t,
    final List<Word> words,
    final IdentityHashMap<Object, Boolean> converting
  ) throws Refused {
    // An object that leads back to one the mapper is still converting becomes null at that point.
    if (converting.put(src, Boolean.TRUE) != null) return null;
    final var out = new ObjV(t.name());
    for (final var tp : t.props()) {
      final var word = words
        .stream()
        .filter(w -> w.target().equals(tp.name()))
        .findFirst()
        .orElse(null);
      try {
        out.put(
          tp.name(),
          word == null
            ? convert(m, src.get(tp.name()), s.prop(tp.name()).ty(), tp.ty(), converting)
            : word(m, word, src, s, tp.ty(), converting)
        );
      } catch (final Refused refused) {
        throw refused.under(sent(word, tp));
      }
    }
    converting.remove(src);
    return out;
  }

  /**
   * Where the value filling target property {@code tp} was sent: the source property {@code word}
   * reads, its path joined by a dot, or the property of the same name where no word fills it; the
   * target property for a word that reads no property of its own.
   */
  private static String sent(final Word word, final Prop tp) {
    return switch (word) {
      case null -> tp.name();
      case Rename r -> r.source();
      case Step st -> st.source();
      case Path p -> p.source() + "." + p.inner();
      case Named n -> n.source();
      case Each e -> e.source();
      case Kinds k -> k.source();
      case Fixed __ -> tp.name();
      case Using __ -> tp.name();
      case Lambda __ -> tp.name();
    };
  }

  private static Object word(
    final MapModel m,
    final Word w,
    final ObjV src,
    final Cls s,
    final Ty target,
    final IdentityHashMap<Object, Boolean> converting
  ) throws Refused {
    return switch (w) {
      case Rename r -> {
        // Nothing sent, a null or an empty Optional, is what an orElse answers.
        final var sent = src.get(r.source());
        if (r.orElse() != null && (sent == null || (sent instanceof Optional<?> o && o.isEmpty()))) {
          yield literal(r.orElse());
        }
        yield orElse(convert(m, sent, s.prop(r.source()).ty(), target, converting), r.orElse());
      }
      case Step st -> {
        // A null skips the steps after it and the word gives null.
        final var v = src.get(st.source());
        yield needed(orElse(v == null ? null : step(st.fn(), v), st.orElse()), target);
      }
      case Path p -> {
        final var v = (ObjV) src.get(p.source());
        yield needed(orElse(v == null ? null : v.get(p.inner()), p.orElse()), target);
      }
      case Fixed f -> literal(f.literal());
      case Using u -> "L";
      // A lambda is handed the whole source and calls what it calls, a null included.
      case Lambda l -> src.get(l.a()) + "+" + src.get(l.b());
      case Named n -> convert(m, src.get(n.source()), s.prop(n.source()).ty(), target, converting);
      // A renamed each converts the source property it names as the each of its name would.
      case Each e -> convert(m, src.get(e.source()), s.prop(e.source()).ty(), target, converting);
      // Each case of the sealed value goes to the mapper taking it, which maps it by name into its
      // own case.
      case Kinds k -> {
        final var v = (ObjV) src.get(k.source());
        if (v == null) yield null;
        final var out = new ObjV("KiH");
        out.put("v", object(m, v, m.cls(v.cls), m.cls(LawsModel.kindOf(v.cls)), List.of(), converting));
        yield out;
      }
    };
  }

  private static Object step(final String fn, final Object v) {
    return switch (fn) {
      case "upper" -> ((String) v).toUpperCase(Locale.ROOT);
      case "twice" -> (Integer) v * 2;
      case "len" -> ((String) v).length();
      default -> throw new IllegalArgumentException(fn);
    };
  }

  /** {@code value}, refused where it is a null a primitive {@code target} would have to take. */
  private static Object needed(final Object value, final Ty target) throws Refused {
    if (value == null && target == Scalar.INT) throw new Refused("missing");
    return value;
  }

  private static Object orElse(final Object value, final String literal) {
    return value == null && literal != null ? literal(literal) : value;
  }

  /** The value a literal of a model's source stands for. */
  static Object literal(final String literal) {
    if (literal.startsWith("\"")) return literal.substring(1, literal.length() - 1);
    if (literal.endsWith("L")) return Long.parseLong(literal.substring(0, literal.length() - 1));
    if (literal.equals("true") || literal.equals("false")) return Boolean.parseBoolean(literal);
    if (literal.startsWith("Color.") || literal.startsWith("Hue.")) return new EnumV(
      literal.substring(literal.indexOf('.') + 1)
    );
    return Integer.parseInt(literal);
  }

  /** A value of {@code from} as a property of {@code to} holds it, by the rules of one name. */
  private static Object convert(
    final MapModel m,
    final Object v,
    final Ty from,
    final Ty to,
    final IdentityHashMap<Object, Boolean> converting
  ) throws Refused {
    if (v == null) {
      // A null never becomes 0 or false: one a primitive would have to take is refused. A
      // nullable value lifts to an empty Optional.
      if (to == Scalar.INT) throw new Refused("missing");
      if (to instanceof Opt && !(from instanceof Opt)) return Optional.empty();
      return null;
    }
    if (from instanceof Scalar f && to instanceof Scalar t) return scalar(v, f, t);
    // An Optional of a value into the value: an empty one is a null.
    if (from instanceof Opt f && f.element() instanceof Scalar e && to instanceof Scalar t) {
      final var inner = (Optional<?>) v;
      return inner.isEmpty() ? convert(m, null, e, t, converting) : scalar(inner.get(), e, t);
    }
    // An Optional of an object into a nullable object of another class: an empty one is a null.
    if (from instanceof Opt f && to instanceof Obj) {
      final var inner = (Optional<?>) v;
      return inner.isEmpty() ? null : convert(m, inner.get(), f.element(), to, converting);
    }
    if (from instanceof Obj f && to instanceof Obj t) {
      // The words of the chain are words of its pair, wherever the pair is reached.
      final var own = f.cls().equals(m.source()) && t.cls().equals(m.target());
      return object(m, (ObjV) v, m.cls(f.cls()), m.cls(t.cls()), own ? m.words() : List.of(), converting);
    }
    if (from instanceof Obj && to instanceof Opt t) return Optional.ofNullable(
      convert(m, v, from, t.element(), converting)
    );
    if (from instanceof Opt f && to instanceof Opt t) {
      final var inner = ((Optional<?>) v);
      return inner.isEmpty()
        ? Optional.empty()
        : Optional.ofNullable(convert(m, inner.get(), f.element(), t.element(), converting));
    }
    if (from instanceof MapOf f && to instanceof MapOf t) {
      final var out = new LinkedHashMap<String, Object>();
      for (final var e : ((Map<?, ?>) v).entrySet()) {
        try {
          out.put((String) e.getKey(), convert(m, e.getValue(), f.value(), t.value(), converting));
        } catch (final Refused refused) {
          throw refused.at(e.getKey());
        }
      }
      return out;
    }
    final var elements = v instanceof SetV s ? s.elements() : (List<?>) v;
    final var fromElement = from instanceof ListOf l ? l.element() : ((SetOf) from).element();
    final var toElement = to instanceof ListOf l ? l.element() : ((SetOf) to).element();
    final var out = new ArrayList<>();
    final var shown = new HashSet<String>();
    var index = 0;
    for (final var e : elements) {
      final Object c;
      try {
        c = convert(m, e, fromElement, toElement, converting);
      } catch (final Refused refused) {
        // An element of a list is named by its index; one of a set has none.
        throw from instanceof ListOf ? refused.at(index) : refused;
      }
      index++;
      // A list fills a set, which keeps one of equal elements.
      if (to instanceof ListOf || shown.add(LawsValues.show(c))) out.add(c);
    }
    return to instanceof ListOf ? out : new SetV(out);
  }

  /** The built-in conversions of ADR-0002 between two scalars. */
  static Object scalar(final Object v, final Scalar from, final Scalar to) throws Refused {
    if (from == to) return v;
    return switch (to) {
      case STRING -> v instanceof EnumV e ? e.name() : v.toString();
      case INT, INTEGER -> from == Scalar.STRING ? parse(() -> Integer.parseInt((String) v), v) : v;
      case LONG -> from == Scalar.STRING ? parse(() -> Long.parseLong((String) v), v) : ((Number) v).longValue();
      case BOOLEAN -> {
        if (v.equals("true") || v.equals("false")) yield Boolean.parseBoolean((String) v);
        throw new Refused("not a boolean: " + v);
      }
      case COLOR, HUE -> {
        final var name = v instanceof EnumV e ? e.name() : (String) v;
        if (to == Scalar.COLOR && name.equals("GOLD")) throw new Refused("no constant " + name);
        if (!List.of("RED", "GREEN", "BLUE", "GOLD").contains(name)) throw new Refused("no constant " + name);
        yield new EnumV(name);
      }
    };
  }

  private interface Parse {
    Object get();
  }

  private static Object parse(final Parse parse, final Object v) throws Refused {
    try {
      return parse.get();
    } catch (final NumberFormatException e) {
      throw new Refused("not a number: " + v);
    }
  }

  // ---- apply ------------------------------------------------------------------------------

  /** What {@code U.update(held, sent)} or {@code U.replace(held, sent)} leaves in {@code held}. */
  static ObjV apply(final ApplyModel m, final ObjV held, final ObjV sent, final boolean replace) throws Refused {
    final var out = (ObjV) LawsValues.copy(held);
    // The whole change is worked out first; a refusal anywhere leaves the held object as it was.
    into(m, out, m.cls(m.held()), sent, replace, true, null);
    return out;
  }

  private static void into(
    final ApplyModel m,
    final ObjV held,
    final Cls h,
    final ObjV sent,
    final boolean replace,
    final boolean root,
    final String through
  ) throws Refused {
    final var named = m.cls(m.sent()).props().stream().map(Prop::name).toList();
    for (final var hp : h.props()) {
      final var name = hp.name();
      // The bean answers null: an update never writes a null, and a replace writes it.
      if (root && name.equals(m.bean())) {
        if (replace) held.put(name, null);
        continue;
      }
      // A held property the sent class does not name is not written, protected or not.
      if (root && !named.contains(m.sentOf(name))) continue;
      if (!root && !m.cls(sent.cls).has(name)) continue;
      final var sv = sent.get(root ? m.sentOf(name) : name);
      final var cur = held.get(name);
      if (root && name.equals(m.lines())) {
        held.put(name, lines(m, (List<?>) cur, (List<?>) sv, replace));
        // A list an adder and a remover write keeps the order it holds: what stays, then what is
        // new.
        if (replace && m.linesView() && held.get(name) instanceof List<?> now && cur instanceof List<?> was) {
          final var kept = new ArrayList<Object>();
          for (final var e : was) if (now.contains(e)) kept.add(e);
          for (final var e : now) if (!was.contains(e)) kept.add(e);
          held.put(name, kept);
        }
        continue;
      }
      // A nested object or map of objects an updater of M is named for: what it makes is complete.
      final var updater = root ? m.updaters().get(name) : null;
      switch (hp.ty()) {
        case Scalar s -> {
          if (sv != null) held.put(
            name,
            upper(through, name, scalar(sv, sentScalar(m, sent, root ? m.sentOf(name) : name, sv), s))
          );
          else if (replace) {
            if (s == Scalar.INT) throw new Refused("replace needs a value for " + name);
            held.put(name, null);
          }
        }
        case Obj o -> {
          if (sv == null && root && replace && m.defaulted().contains(name)) {
            // The orElse of a renamed object gives a new one where nothing is sent, on replace.
            final var made = new ObjV(o.cls());
            for (final var p : m.cls(o.cls()).props()) made.put(p.name(), null);
            held.put(name, made);
          } else if (sv == null) {
            if (replace) held.put(name, null);
          } else if (cur == null) {
            // An update sending an object of nulls only builds none.
            if (replace || !nothing((ObjV) sv)) held.put(
              name,
              whole(m, (ObjV) sv, m.cls(o.cls()), updater != null, updater)
            );
          } else into(m, (ObjV) cur, m.cls(o.cls()), (ObjV) sv, replace, false, updater);
        }
        case ListOf l -> held.put(name, values(cur, (List<?>) sv, replace, false));
        case SetOf s -> held.put(name, values(cur, (List<?>) sv, replace, true));
        case MapOf mp -> held.put(name, map(m, mp, cur, (Map<?, ?>) sv, replace, updater));
        case Opt o -> {
          if (sv != null) held.put(name, sv);
          else if (replace) held.put(name, null);
        }
      }
    }
  }

  /** {@code value} of property {@code name}, upper-cased where {@code SAME}'s word writes it. */
  private static Object upper(final String through, final String name, final Object value) {
    return "SAME".equals(through) && name.equals("a") && value != null
      ? ((String) value).toUpperCase(Locale.ROOT)
      : value;
  }

  /** Whether {@code sent} sends nothing: every property null, or an object sending nothing. */
  private static boolean nothing(final ObjV sent) {
    for (final var v : sent.props.values()) if (v != null && !(v instanceof ObjV o && nothing(o))) return false;
    return true;
  }

  /** The declared scalar type of sent property {@code name}, else the one {@code v} reads as. */
  private static Scalar sentScalar(final ApplyModel m, final ObjV sent, final String name, final Object v) {
    final var cls = m.cls(sent.cls);
    if (cls != null && cls.has(name) && cls.prop(name).ty() instanceof Scalar declared) return declared;
    return sentScalar(v);
  }

  private static Scalar sentScalar(final Object v) {
    return switch (v) {
      case String s -> Scalar.STRING;
      case Long l -> Scalar.LONG;
      case Boolean b -> Scalar.BOOLEAN;
      case EnumV e -> Scalar.COLOR;
      default -> Scalar.INTEGER;
    };
  }

  /**
   * A list or set of plain values: what was sent replaces the held contents, an empty one included;
   * a null was not sent.
   */
  private static Object values(final Object cur, final List<?> sent, final boolean replace, final boolean set) {
    // On update a null is not sent; a replace sending null empties the held container, and leaves a
    // held null as it is. An empty one sent empties the held one, on update as on replace.
    if (sent == null) return replace && cur != null ? empty(set) : cur;
    final var out = new ArrayList<Object>();
    final var shown = new HashSet<String>();
    for (final var e : sent) if (!set || shown.add(LawsValues.show(e))) out.add(e);
    return set ? new SetV(out) : out;
  }

  private static Object empty(final boolean set) {
    return set ? new SetV(new ArrayList<>()) : new ArrayList<>();
  }

  /**
   * A map: an update merges the entries sent with a value, a replace makes the map sent the map.
   */
  private static Object map(
    final ApplyModel m,
    final MapOf mp,
    final Object cur,
    final Map<?, ?> sent,
    final boolean replace,
    final String through
  ) throws Refused {
    @SuppressWarnings("unchecked")
    final var held = (Map<String, Object>) cur;
    if (sent == null) return replace && held != null ? new LinkedHashMap<>() : held;
    final var out = new LinkedHashMap<String, Object>();
    if (!replace && held != null) out.putAll(held);
    if (
      !replace &&
      sent
        .values()
        .stream()
        .allMatch(v -> v == null)
    ) return held;
    for (final var e : sent.entrySet()) {
      final var key = (String) e.getKey();
      final var v = e.getValue();
      if (v == null) {
        if (replace) out.put(key, null);
        continue;
      }
      if (mp.value() instanceof Obj o) {
        final var was = held == null ? null : (ObjV) held.get(key);
        if (was == null) {
          // An update sending an object of nulls only under a new key builds none.
          if (replace || !nothing((ObjV) v)) out.put(key, whole(m, (ObjV) v, m.cls(o.cls()), through != null, through));
        } else {
          into(m, was, m.cls(o.cls()), (ObjV) v, replace, false, through);
          out.put(key, was);
        }
      } else out.put(key, v);
    }
    // An update that writes no entry leaves the map as it was, a null included.
    return !replace && held == null && out.isEmpty() ? null : out;
  }

  /** The elements an updater matching on {@code id} writes. */
  private static Object lines(final ApplyModel m, final List<?> cur, final List<?> sent, final boolean replace)
    throws Refused {
    // On update a null or empty collection is not sent, and an element of nulls only with no key is
    // nothing sent. A replace sending null empties the held collection; sending an empty one where
    // none is held leaves an empty one.
    if (sent == null) return replace && cur != null ? new ArrayList<>() : cur;
    if (sent.isEmpty() && !replace) return cur;
    if (!replace) {
      final var read = new ArrayList<Object>();
      for (final var e : sent) if (!(e instanceof ObjV o && o.get("id") == null && nothing(o))) read.add(e);
      if (read.isEmpty()) return cur;
      if (read.size() < sent.size()) return lines(m, cur, read, false);
    }
    final var seen = new HashSet<Object>();
    for (final var e : sent) {
      if (e == null) throw new Refused("a null element");
      final var id = ((ObjV) e).get("id");
      if (id == null) continue;
      if (!seen.add(id)) throw new Refused("id " + id + " sent twice");
      if (held(cur, id) == null) throw new Refused("no element whose id is " + id);
    }
    final var ln = m.cls("Ln");
    final var out = new ArrayList<Object>();
    if (!replace && cur != null) out.addAll(cur);
    for (final var e : sent) {
      final var id = ((ObjV) e).get("id");
      if (id == null) out.add(whole(m, (ObjV) e, ln, true, null));
      else {
        final var was = held(cur, id);
        into(m, was, ln, (ObjV) e, replace, false, null);
        if (replace) out.add(was);
      }
    }
    // A replace leaves the elements in the order sent.
    return out;
  }

  private static ObjV held(final List<?> cur, final Object id) {
    if (cur == null) return null;
    for (final var e : cur) if (id.equals(((ObjV) e).get("id"))) return (ObjV) e;
    return null;
  }

  /**
   * A new object built whole from what was sent. A new element, an {@code element}, is complete: a
   * null for a primitive other than its key is refused, as a replace refuses it; so is an object an
   * updater makes where another names it. Any other new object leaves the primitive at its default.
   * {@code through} names the updater making it, whose words write it.
   */
  private static ObjV whole(
    final ApplyModel m,
    final ObjV sent,
    final Cls h,
    final boolean element,
    final String through
  ) throws Refused {
    final var out = new ObjV(h.name());
    for (final var hp : h.props()) {
      final var sv = sent.get(hp.name());
      if (element && sv == null && hp.ty() == Scalar.INT && !hp.name().equals("id")) throw new Refused(
        "a new element needs a value for " + hp.name()
      );
      out.put(
        hp.name(),
        switch (hp.ty()) {
          // The words of the updater write its own pair at every depth: the id of an H made
          // below.
          case Scalar s when m.self() != null && h.name().equals(m.held()) && hp.name().equals("id") -> m
            .self()
            .equals("\"made\"")
            ? "made"
            : null;
          case Scalar s -> sv == null
            ? (s == Scalar.INT ? 0 : null)
            : upper(through, hp.name(), scalar(sv, sentScalar(m, sent, hp.name(), sv), s));
          case Obj o -> sv == null ? null : whole(m, (ObjV) sv, m.cls(o.cls()), false, null);
          case ListOf l -> sv == null ? null : values(null, (List<?>) sv, true, false);
          case SetOf s -> sv == null ? null : values(null, (List<?>) sv, true, true);
          case MapOf mp -> sv == null ? null : map(m, mp, null, (Map<?, ?>) sv, true, null);
          case Opt o -> sv;
        }
      );
    }
    return out;
  }
}

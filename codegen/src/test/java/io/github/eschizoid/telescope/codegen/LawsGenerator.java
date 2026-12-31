package io.github.eschizoid.telescope.codegen;

import io.github.eschizoid.telescope.codegen.LawsModel.ApplyModel;
import io.github.eschizoid.telescope.codegen.LawsModel.Cls;
import io.github.eschizoid.telescope.codegen.LawsModel.Each;
import io.github.eschizoid.telescope.codegen.LawsModel.Fixed;
import io.github.eschizoid.telescope.codegen.LawsModel.Inner;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Invents models, mappers over them and values for them, from one seed. Everything it makes is
 * within the documented rules, so the interpreter knows the answer; a shape the rules leave open is
 * not made. To make a new shape, add a case to {@link #pair} or {@link #heldProp}, teach the
 * interpreter its rule, and say which law it serves in {@code docs/laws.md}.
 */
final class LawsGenerator {

  private final Random random;
  private final String pkg;

  /**
   * What text a source property holds where it is converted: a number, a constant, a boolean or
   * any.
   */
  private final Map<String, String> flavors = new HashMap<>();

  private final Map<String, Cls> classes = new LinkedHashMap<>();
  private int counter;

  LawsGenerator(final long seed, final String pkg) {
    this.random = new Random(seed);
    this.pkg = pkg;
  }

  private boolean chance(final int percent) {
    return random.nextInt(100) < percent;
  }

  private <T> T pick(final List<T> from) {
    return from.get(random.nextInt(from.size()));
  }

  // ---- map models -------------------------------------------------------------------------

  /** Two scalar types of one name a chain converts between with no word, by ADR-0002. */
  private static final List<Scalar[]> SCALAR_PAIRS = List.of(
    new Scalar[] { Scalar.STRING, Scalar.STRING },
    new Scalar[] { Scalar.INTEGER, Scalar.INTEGER },
    new Scalar[] { Scalar.INT, Scalar.INT },
    new Scalar[] { Scalar.INTEGER, Scalar.LONG },
    new Scalar[] { Scalar.INT, Scalar.LONG },
    new Scalar[] { Scalar.INTEGER, Scalar.STRING },
    new Scalar[] { Scalar.STRING, Scalar.INTEGER },
    new Scalar[] { Scalar.STRING, Scalar.LONG },
    new Scalar[] { Scalar.COLOR, Scalar.STRING },
    new Scalar[] { Scalar.STRING, Scalar.COLOR },
    new Scalar[] { Scalar.COLOR, Scalar.HUE },
    new Scalar[] { Scalar.BOOLEAN, Scalar.STRING },
    new Scalar[] { Scalar.BOOLEAN, Scalar.BOOLEAN },
    new Scalar[] { Scalar.INT, Scalar.INTEGER },
    new Scalar[] { Scalar.INTEGER, Scalar.INT }
  );

  /** A model of {@code map(S.class).to(T.class)}. */
  MapModel mapModel() {
    final var sProps = new ArrayList<Prop>();
    final var tProps = new ArrayList<Prop>();
    final var words = new ArrayList<Word>();
    final var inners = new ArrayList<Inner>();
    final var self = chance(15);
    final var sRecord = !self && chance(50);
    final var count = 2 + random.nextInt(4);
    for (var i = 0; i < count; i++) {
      final var name = "p" + i;
      final var kind = random.nextInt(100);
      if (kind < 45) {
        final var pair = pick(SCALAR_PAIRS);
        final var sourceName = chance(25) ? name + "Src" : name;
        // Now and then an Optional of the value is read under another name, with an orElse: an
        // empty Optional is nothing, which the orElse answers whatever the property holds.
        if (!sourceName.equals(name) && pair[0] != Scalar.INT && chance(30)) {
          addSource(sProps, "S", sourceName, new Opt(pair[0]), pair[1]);
          tProps.add(new Prop(name, pair[1]));
          words.add(new Rename(name, sourceName, chance(70) ? fallback(pair[1]) : null));
          continue;
        }
        addSource(sProps, "S", sourceName, pair[0], pair[1]);
        tProps.add(new Prop(name, pair[1]));
        if (!sourceName.equals(name)) {
          final var orElse = pair[1] == Scalar.STRING && pair[0] != Scalar.INT && chance(50) ? "\"dflt\"" : null;
          words.add(new Rename(name, sourceName, orElse));
        }
        // Now and then a second target reads the same source property under its own name: a
        // renaming word is one more reader, never the property's owner.
        if (chance(15)) {
          tProps.add(new Prop(name + "Too", pair[1]));
          words.add(new Rename(name + "Too", sourceName, null));
        }
      } else if (kind < 70) {
        final var pair = pair(1);
        // A renamed object, list of objects or Optional with no mapper is refused on both paths:
        // only scalars and their containers are renamed by name. A list of objects is renamed now
        // and then with a mapper named after its step, the each of its name renamed.
        final var renamedEach = pair[1] instanceof ListOf l && l.element() instanceof Obj && chance(25);
        final var sourceName = (!holdsObject(pair[1]) && chance(20)) || renamedEach ? name + "Src" : name;
        addSource(sProps, "S", sourceName, pair[0], pair[1]);
        tProps.add(new Prop(name, pair[1]));
        // A mapper of the pair is declared only where a word names it: the processor refuses a
        // chain that leaves unnamed another chain of a pair it converts.
        if (renamedEach || (chance(50) && (pair[1] instanceof Obj || sourceName.equals(name)))) {
          final var inner = innerOf(pair, inners);
          if (inner != null && pair[1] instanceof Obj) words.add(new Named(name, sourceName, inner));
          else if (inner != null) words.add(new Each(name, sourceName, inner));
        }
        if (!sourceName.equals(name) && words.stream().noneMatch(w -> w.target().equals(name))) {
          words.add(new Rename(name, sourceName, null));
        }
        // A container of values read again into a second target, under its own name.
        if (!holdsObject(pair[1]) && chance(15)) {
          tProps.add(new Prop(name + "Too", pair[1]));
          words.add(new Rename(name + "Too", sourceName, null));
        }
      } else if (kind < 78) {
        final var fn = pick(List.of("upper", "twice", "len"));
        final var in = fn.equals("twice") ? Scalar.INTEGER : Scalar.STRING;
        final var out = fn.equals("upper") ? Scalar.STRING : Scalar.INTEGER;
        final var sourceName = chance(50) ? name + "Src" : name;
        addSource(sProps, "S", sourceName, in, in);
        tProps.add(new Prop(name, out));
        words.add(new Step(name, sourceName, fn, out == Scalar.STRING && chance(50) ? "\"dflt\"" : null));
      } else if (kind < 84) {
        final var n = nested(1);
        final var inner = n[0].props().get(0);
        if (!(inner.ty() instanceof Scalar) || inner.ty() == Scalar.INT) {
          i--;
          continue;
        }
        addSource(sProps, "S", name + "Via", new Obj(n[0].name()), null);
        tProps.add(new Prop(name, inner.ty()));
        words.add(
          new Path(
            name,
            name + "Via",
            n[0].name(),
            inner.name(),
            inner.ty() == Scalar.STRING && chance(50) ? "\"dflt\"" : null
          )
        );
      } else if (kind < 89) {
        final var fixed = pick(
          List.of(
            new Object[] { Scalar.STRING, "\"fixed\"" },
            new Object[] { Scalar.INTEGER, "7" },
            new Object[] { Scalar.COLOR, "Color.GREEN" }
          )
        );
        tProps.add(new Prop(name, (Scalar) fixed[0]));
        words.add(new Fixed(name, (String) fixed[1]));
      } else if (kind < 93) {
        tProps.add(new Prop(name, Scalar.STRING));
        words.add(new Using(name));
      } else if (kind < 97 && words.stream().noneMatch(Kinds.class::isInstance)) {
        // A sealed value, each of its cases handed to its own mapper.
        classes.put(
          "KiA",
          new Cls("KiA", chance(60), List.of(new Prop("a", Scalar.STRING), new Prop("n", Scalar.INTEGER)))
        );
        classes.put("KiB", new Cls("KiB", chance(60), List.of(new Prop("b", Scalar.STRING))));
        classes.put(
          "KiAV",
          new Cls("KiAV", chance(60), List.of(new Prop("a", Scalar.STRING), new Prop("n", Scalar.LONG)))
        );
        classes.put("KiBV", new Cls("KiBV", chance(60), List.of(new Prop("b", Scalar.STRING))));
        classes.put("KiH", new Cls("KiH", chance(50), List.of(new Prop("v", new Obj("KiV")))));
        flavor("KiA.a", Scalar.STRING);
        flavor("KiB.b", Scalar.STRING);
        final var sourceName = chance(50) ? name + "Kind" : name;
        addSource(sProps, "S", sourceName, new Obj("Ki"), null);
        tProps.add(new Prop(name, new Obj("KiH")));
        words.add(new Kinds(name, sourceName, chance(50)));
      } else {
        addSource(sProps, "S", name + "A", Scalar.STRING, Scalar.STRING);
        addSource(sProps, "S", name + "B", chance(50) ? Scalar.STRING : Scalar.INTEGER, Scalar.STRING);
        tProps.add(new Prop(name, Scalar.STRING));
        words.add(new Lambda(name, name + "A", name + "B"));
      }
    }
    if (chance(30)) addSource(sProps, "S", "unread", Scalar.STRING, Scalar.STRING);
    if (self) {
      sProps.add(new Prop("kids", new ListOf(new Obj("S"))));
      tProps.add(new Prop("kids", new ListOf(new Obj("T"))));
    }
    // A bean asking a bean beside every kind of container, often.
    if (words.stream().noneMatch(w -> w instanceof Using) && chance(40)) {
      final var name = "p" + count;
      tProps.add(new Prop(name, Scalar.STRING));
      words.add(new Using(name));
    }
    classes.put("S", new Cls("S", sRecord, sProps));
    final var tKind = random.nextInt(3);
    classes.put("T", new Cls("T", tKind == 0, tKind == 2, tProps));
    return new MapModel(pkg, new LinkedHashMap<>(classes), "S", "T", words, inners, Map.copyOf(flavors));
  }

  /** A literal of scalar {@code ty}, as an orElse gives it. */
  private static String fallback(final Scalar ty) {
    return switch (ty) {
      case STRING -> "\"dflt\"";
      case INTEGER, INT -> "7";
      case LONG -> "7L";
      case BOOLEAN -> "true";
      case COLOR -> "Color.RED";
      case HUE -> "Hue.GOLD";
    };
  }

  private void addSource(final List<Prop> props, final String cls, final String name, final Ty ty, final Ty target) {
    props.add(new Prop(name, ty));
    flavor(cls + "." + name, target);
  }

  /**
   * Records what text property {@code at} holds, for the conversion into {@code target} its pair
   * makes.
   */
  private void flavor(final String at, final Ty target) {
    final Ty t =
      target instanceof ListOf l
        ? l.element()
        : target instanceof SetOf st
          ? st.element()
          : target instanceof MapOf mp
            ? mp.value()
            : target instanceof Opt o
              ? o.element()
              : target;
    flavors.put(
      at,
      switch (t) {
        case Scalar s when s == Scalar.INT || s == Scalar.INTEGER || s == Scalar.LONG -> "num";
        case Scalar s when s == Scalar.COLOR || s == Scalar.HUE -> "enum";
        case Scalar s when s == Scalar.BOOLEAN -> "bool";
        case null, default -> "text";
      }
    );
  }

  /** A pair of non-scalar types of one name: a nested class, a container, an Optional. */
  private Ty[] pair(final int depth) {
    final var kind = random.nextInt(12);
    final Scalar[] scalars = boxedPair();
    return switch (kind) {
      case 0, 1 -> {
        final var n = nested(depth);
        yield new Ty[] { new Obj(n[0].name()), new Obj(n[1].name()) };
      }
      case 2 -> new Ty[] { new ListOf(scalars[0]), new ListOf(scalars[1]) };
      case 3 -> new Ty[] { new ListOf(scalars[0]), new SetOf(scalars[1]) };
      case 4 -> new Ty[] { new SetOf(scalars[0]), chance(50) ? new ListOf(scalars[1]) : new SetOf(scalars[1]) };
      case 5 -> new Ty[] { new MapOf(scalars[0]), new MapOf(scalars[1]) };
      case 6 -> {
        final var n = nested(depth);
        yield new Ty[] { new ListOf(new Obj(n[0].name())), new ListOf(new Obj(n[1].name())) };
      }
      case 7 -> {
        final var n = nested(depth);
        // A nullable value maps into an Optional of another class.
        yield new Ty[] { new Obj(n[0].name()), new Opt(new Obj(n[1].name())) };
      }
      case 10 -> {
        final var n = nested(depth);
        // An Optional of an object maps into a nullable object of another class.
        yield new Ty[] { new Opt(new Obj(n[0].name())), new Obj(n[1].name()) };
      }
      // Containers in containers, their elements converted.
      case 8 -> new Ty[] { new ListOf(new ListOf(scalars[0])), new ListOf(new ListOf(scalars[1])) };
      case 9 -> new Ty[] { new MapOf(new ListOf(scalars[0])), new MapOf(new ListOf(scalars[1])) };
      default -> {
        if (chance(50)) yield new Ty[] { new Opt(scalars[0]), new Opt(scalars[1]) };
        final var n = nested(depth);
        yield new Ty[] { new Opt(new Obj(n[0].name())), new Opt(new Obj(n[1].name())) };
      }
    };
  }

  private static boolean holdsObject(final Ty ty) {
    return switch (ty) {
      case Obj o -> true;
      case ListOf l -> holdsObject(l.element());
      case SetOf s -> holdsObject(s.element());
      case MapOf m -> holdsObject(m.value());
      case Opt o -> holdsObject(o.element());
      case Scalar s -> false;
    };
  }

  private Scalar[] boxedPair() {
    while (true) {
      final var pair = pick(SCALAR_PAIRS);
      if (pair[0] != Scalar.INT && pair[1] != Scalar.INT) return pair;
    }
  }

  /** A source class and a target class of one shape, their properties paired by name. */
  private Cls[] nested(final int depth) {
    final var id = ++counter;
    final var s = new ArrayList<Prop>();
    final var t = new ArrayList<Prop>();
    final var count = 1 + random.nextInt(3);
    for (var i = 0; i < count; i++) {
      final var name = "q" + i;
      if (depth < 2 && chance(20)) {
        final var n = nested(depth + 1);
        s.add(new Prop(name, new Obj(n[0].name())));
        t.add(new Prop(name, new Obj(n[1].name())));
        continue;
      }
      final var pair = pick(SCALAR_PAIRS);
      s.add(new Prop(name, pair[0]));
      flavor("N" + id + "." + name, pair[1]);
      t.add(new Prop(name, pair[1]));
    }
    final var source = new Cls("N" + id, chance(50), s);
    final var targetKind = random.nextInt(3);
    final var target = new Cls("V" + id, targetKind == 0, targetKind == 2, t);
    classes.put(source.name(), source);
    classes.put(target.name(), target);
    return new Cls[] { source, target };
  }

  /**
   * The field of an inner mapper of the pair's classes, declared where the pair holds two classes.
   */
  private String innerOf(final Ty[] pair, final List<Inner> inners) {
    final Ty s = pair[0] instanceof ListOf l ? l.element() : pair[0];
    final Ty t = pair[1] instanceof ListOf l ? l.element() : pair[1];
    if (!(s instanceof Obj so) || !(t instanceof Obj to)) return null;
    final var field = "INNER_" + so.cls();
    if (inners.stream().noneMatch(i -> i.field().equals(field))) inners.add(new Inner(field, so.cls(), to.cls()));
    return field;
  }

  // ---- map values -------------------------------------------------------------------------

  /**
   * A source value for {@code m}: shared objects sometimes, and a cycle where the classes allow
   * one.
   */
  ObjV mapValue(final MapModel m) {
    flavors.putAll(m.flavors());
    final var made = new ArrayList<ObjV>();
    ObjV root = null;
    while (root == null) root = (ObjV) value(new Obj(m.source()), m, "S", made, 0);
    final var s = m.cls(m.source());
    if (s.has("kids") && !s.record() && chance(30) && root.get("kids") instanceof List<?> kids) {
      // A source object listed among its own children.
      @SuppressWarnings("unchecked")
      final var list = (List<Object>) kids;
      list.add(root);
    }
    return root;
  }

  private Object value(final Ty ty, final MapModel m, final String at, final List<ObjV> made, final int depth) {
    if (!(ty instanceof Opt) && ty != Scalar.INT && chance(15)) return null;
    return switch (ty) {
      case Scalar s -> scalar(s, at);
      case Obj o when o.cls().equals("Ki") -> value(new Obj(chance(50) ? "KiA" : "KiB"), m, at, made, depth);
      case Obj o -> {
        final var shared = made
          .stream()
          .filter(v -> v.cls.equals(o.cls()))
          .findFirst();
        if (shared.isPresent() && chance(25)) yield shared.get();
        final var cls = m.cls(o.cls());
        final var v = new ObjV(cls.name());
        made.add(v);
        for (final var p : cls.props()) {
          final var deeper = p.name().equals("kids") && depth >= 2;
          v.put(p.name(), deeper ? new ArrayList<>() : value(p.ty(), m, cls.name() + "." + p.name(), made, depth + 1));
        }
        yield v;
      }
      case ListOf l -> {
        final var out = new ArrayList<>();
        final var n = random.nextInt(4);
        for (var i = 0; i < n; i++) out.add(value(l.element(), m, at, made, depth + 1));
        if (n > 0 && chance(20)) out.add(out.get(0));
        yield out;
      }
      case SetOf st -> {
        final var out = new ArrayList<>();
        final var shown = new HashSet<String>();
        final var n = random.nextInt(4);
        for (var i = 0; i < n; i++) {
          final var e = value(st.element(), m, at, made, depth + 1);
          if (shown.add(LawsValues.show(e))) out.add(e);
        }
        yield new SetV(out);
      }
      case MapOf mp -> {
        final var out = new LinkedHashMap<String, Object>();
        final var n = random.nextInt(3);
        for (var i = 0; i < n; i++) out.put("k" + random.nextInt(3), value(mp.value(), m, at, made, depth + 1));
        yield out;
      }
      case Opt o -> chance(35) ? Optional.empty() : Optional.ofNullable(value(o.element(), m, at, made, depth + 1));
    };
  }

  private Object scalar(final Scalar s, final String at) {
    return switch (s) {
      case STRING -> switch (flavors.getOrDefault(at, "text")) {
        case "num" -> pick(List.of("12", "-3", "0", "4096", chance(30) ? "x1" : "7"));
        case "enum" -> pick(List.of("RED", "BLUE", chance(30) ? "PURPLE" : "GREEN"));
        case "bool" -> pick(List.of("true", "false", chance(30) ? "yes" : "true"));
        default -> pick(List.of("ann", "Bo", "", "a b"));
      };
      case INTEGER, INT -> pick(List.of(0, 1, -7, 42, 100000));
      case LONG -> pick(List.of(0L, 5L, -9L));
      case BOOLEAN -> random.nextBoolean();
      case COLOR -> new EnumV(pick(List.of("RED", "GREEN", "BLUE")));
      case HUE -> new EnumV(pick(List.of("RED", "GREEN", "BLUE", "GOLD")));
    };
  }

  // ---- apply models -----------------------------------------------------------------------

  /** Whether the apply model being invented renames an object whose twin by name is refused. */
  private boolean refusedTwin;

  /** A model of {@code apply(X.class).to(H.class)}. */
  ApplyModel applyModel() {
    final var held = new ArrayList<Prop>();
    final var sent = new ArrayList<Prop>();
    final var renames = new LinkedHashMap<String, String>();
    final var updaters = new LinkedHashMap<String, String>();
    refusedTwin = false;
    // Now and then a class that contains itself, whose words give the next it makes its id.
    final var self = chance(25);
    held.add(new Prop("id", Scalar.STRING));
    final var pool = new ArrayList<>(
      List.of("name", "count", "level", "big", "flag", "color", "inner", "tags", "set", "flags", "rooms", "lines")
    );
    final var count = 2 + random.nextInt(5);
    String lines = null;
    for (var i = 0; i < count && !pool.isEmpty(); i++) {
      final var name = pool.remove(random.nextInt(pool.size()));
      var props = heldProp(name);
      var sentName = name;
      // Any pair may be renamed: a renamed property changes as its namesake would, nested objects,
      // lists, sets and maps included, and the lines an each writes are then written by the
      // updater named after their step, the each of their name renamed.
      if (self && name.equals("lines")) continue;
      final var renamable =
        !self &&
        (!(props[0].ty() instanceof Scalar) || LawsModel.boxed(props[0].ty()).equals(LawsModel.boxed(props[1].ty())));
      if (renamable && name.equals("lines") && chance(35)) {
        sentName = name + "Sent";
        renames.put(name, sentName);
      } else if (renamable && !name.equals("lines") && chance(35)) {
        sentName = name + "Sent";
        renames.put(name, sentName);
        // A from(...) takes only a value the held property can hold, so a renamed object or
        // container is sent as the held class; an object as NB, N with no primitive, since a sent
        // class holds none.
        if (!(props[0].ty() instanceof Scalar)) {
          // Now and then an object as N, whose int a sent class may not hold: refused by name,
          // and so renamed.
          final var refused = name.equals("inner") && !refusedTwin && chance(20);
          if (refused) refusedTwin = true;
          final var same = refused ? props[0].ty() : boxedNested(props[0].ty());
          props = new Prop[] { new Prop(name, same), new Prop(name, same) };
        }
      } else if (!self && (name.equals("inner") || name.equals("rooms")) && chance(35)) {
        // A nested object, or the objects of a map, written through an updater of their own: one of
        // two classes, or, for a nested object, one of a single class whose word changes a value.
        if (name.equals("inner") && chance(50)) {
          final var same = boxedNested(props[0].ty());
          props = new Prop[] { new Prop(name, same), new Prop(name, same) };
          updaters.put(name, "SAME");
        } else updaters.put(name, "INNER");
      }
      held.add(props[0]);
      sent.add(new Prop(sentName, props[1].ty()));
      if (name.equals("lines")) lines = name;
    }
    if (self) {
      held.add(new Prop("next", new Obj("H")));
      sent.add(new Prop("next", new Obj("X")));
    }
    // Now and then a property a bean writes, whose bean answers null.
    final var bean = !self && chance(40) ? "note" : null;
    if (bean != null) held.add(new Prop(bean, Scalar.STRING));
    classes.put("H", new Cls("H", false, held));
    classes.put("X", new Cls("X", chance(70), sent));
    // The held id is never sent, so it needs no word; protect guards it in half the models.
    final var protect = chance(50) ? List.of("id") : List.<String>of();
    final var given = !self ? null : protect.contains("id") ? "protect" : chance(60) ? "\"made\"" : "null";
    return new ApplyModel(
      pkg,
      new LinkedHashMap<>(classes),
      "X",
      "H",
      protect,
      renames,
      lines,
      lines != null && chance(50),
      renames.containsKey("inner") && !refusedTwin && chance(50) ? Set.of("inner") : Set.of(),
      refusedTwin,
      updaters,
      given,
      bean
    );
  }

  /** A held property of {@code name} and the sent property it is written from. */
  private Prop[] heldProp(final String name) {
    return switch (name) {
      case "name" -> props(name, Scalar.STRING, Scalar.STRING);
      // Now and then sent as text, which a change converts as map converts it.
      case "count" -> props(name, Scalar.INTEGER, chance(30) ? Scalar.STRING : Scalar.INTEGER);
      case "level" -> props(name, Scalar.INT, chance(30) ? Scalar.STRING : Scalar.INTEGER);
      case "big" -> props(name, Scalar.LONG, chance(50) ? Scalar.INTEGER : Scalar.LONG);
      case "flag" -> props(name, Scalar.BOOLEAN, Scalar.BOOLEAN);
      // Now and then held as a Hue and sent as a Color, each of whose constants a Hue holds, so map
      // converts it by constant name; a Hue sent into a Color is refused, GOLD having no constant.
      case "color" -> chance(30) ? props(name, Scalar.HUE, Scalar.COLOR) : props(name, Scalar.COLOR, Scalar.COLOR);
      case "inner" -> {
        innerClasses();
        yield props(name, new Obj("N"), new Obj("NX"));
      }
      case "tags" -> props(name, new ListOf(Scalar.STRING), new ListOf(Scalar.STRING));
      case "set" -> props(name, new SetOf(Scalar.STRING), new ListOf(Scalar.STRING));
      case "flags" -> props(name, new MapOf(Scalar.STRING), new MapOf(Scalar.STRING));
      case "rooms" -> {
        innerClasses();
        yield props(name, new MapOf(new Obj("N")), new MapOf(new Obj("NX")));
      }
      default -> {
        classes.put(
          "Ln",
          new Cls(
            "Ln",
            false,
            List.of(new Prop("id", Scalar.LONG), new Prop("qty", Scalar.INTEGER), new Prop("sku", Scalar.STRING))
          )
        );
        classes.put(
          "LnX",
          new Cls(
            "LnX",
            true,
            List.of(new Prop("id", Scalar.LONG), new Prop("qty", Scalar.INTEGER), new Prop("sku", Scalar.STRING))
          )
        );
        yield props(name, new ListOf(new Obj("Ln")), new ListOf(new Obj("LnX")));
      }
    };
  }

  private static Prop[] props(final String name, final Ty held, final Ty sent) {
    return new Prop[] { new Prop(name, held), new Prop(name, sent) };
  }

  /** {@code ty} with N, the nested class holding a primitive, replaced by NB, which holds none. */
  private Ty boxedNested(final Ty ty) {
    return switch (ty) {
      case Obj o when o.cls().equals("N") -> {
        classes.put(
          "NB",
          new Cls(
            "NB",
            false,
            List.of(new Prop("a", Scalar.STRING), new Prop("b", Scalar.INTEGER), new Prop("c", Scalar.INTEGER))
          )
        );
        yield new Obj("NB");
      }
      case MapOf mp -> new MapOf(boxedNested(mp.value()));
      default -> ty;
    };
  }

  private void innerClasses() {
    if (classes.containsKey("N")) return;
    classes.put(
      "N",
      new Cls(
        "N",
        false,
        List.of(new Prop("a", Scalar.STRING), new Prop("b", Scalar.INTEGER), new Prop("c", Scalar.INT))
      )
    );
    classes.put(
      "NX",
      new Cls(
        "NX",
        true,
        List.of(new Prop("a", Scalar.STRING), new Prop("b", Scalar.INTEGER), new Prop("c", Scalar.INTEGER))
      )
    );
  }

  // ---- apply values -----------------------------------------------------------------------

  /** A held object of {@code m}: its lines keyed 1 to 4, each key once. */
  ObjV heldValue(final ApplyModel m) {
    final var h = m.cls(m.held());
    final var v = new ObjV(h.name());
    for (final var p : h.props()) {
      v.put(
        p.name(),
        switch (p.name()) {
          case "id" -> "h1";
          case "next" -> chance(40) ? null : nextHeld(m);
          case "lines" -> {
            if (chance(15)) yield null;
            final var out = new ArrayList<>();
            final var n = random.nextInt(4);
            for (var i = 1; i <= n; i++) out.add(new ObjV("Ln").put("id", (long) i).put("qty", i).put("sku", "s" + i));
            yield out;
          }
          default -> heldScalarOrMore(p.ty());
        }
      );
    }
    return v;
  }

  /** The H a held H holds under {@code next}, holding none itself. */
  private ObjV nextHeld(final ApplyModel m) {
    final var v = new ObjV("H");
    for (final var p : m.cls("H").props()) {
      v.put(
        p.name(),
        switch (p.name()) {
          case "id" -> "h2";
          case "next" -> null;
          default -> heldScalarOrMore(p.ty());
        }
      );
    }
    return v;
  }

  private Object heldScalarOrMore(final Ty ty) {
    if (ty != Scalar.INT && chance(20)) return null;
    return switch (ty) {
      case Scalar s -> scalar(s, "");
      case Obj o -> new ObjV(o.cls()).put("a", "a0").put("b", 1).put("c", 2);
      case ListOf l -> new ArrayList<>(List.of("t1", "t2"));
      case SetOf s -> new SetV(new ArrayList<>(List.of("s1")));
      case MapOf mp -> {
        final var out = new LinkedHashMap<String, Object>();
        out.put("k1", mp.value() instanceof Obj o ? new ObjV(o.cls()).put("a", "r").put("b", 3).put("c", 4) : "v1");
        if (chance(50)) out.put(
          "k2",
          mp.value() instanceof Obj o ? new ObjV(o.cls()).put("a", "q").put("b", 5).put("c", 6) : "v2"
        );
        yield out;
      }
      case Opt o -> Optional.empty();
    };
  }

  /** A change of {@code m}, mostly valid: a refused one now and then, sent by a client. */
  ObjV sentValue(final ApplyModel m, final ObjV held) {
    final var x = m.cls(m.sent());
    final var v = new ObjV(x.name());
    for (final var p : x.props()) {
      final var heldName = m
        .renames()
        .entrySet()
        .stream()
        .filter(e -> e.getValue().equals(p.name()))
        .map(Map.Entry::getKey)
        .findFirst()
        .orElse(p.name());
      v.put(
        p.name(),
        chance(45)
          ? null
          : p.name().equals("next") && m.self() != null
            ? sentValue(m, held == null ? null : (ObjV) held.get("next"))
            : sent(p.ty(), heldName, held)
      );
    }
    return v;
  }

  /** A change sending nothing. */
  static ObjV nothing(final ApplyModel m) {
    final var x = m.cls(m.sent());
    final var v = new ObjV(x.name());
    for (final var p : x.props()) v.put(p.name(), null);
    return v;
  }

  private Object sent(final Ty ty, final String heldName, final ObjV held) {
    return switch (ty) {
      // Text sent for a number is a number as text, now and then one that is none.
      case Scalar s when s == Scalar.STRING && (heldName.equals("count") || heldName.equals("level")) -> pick(
        List.of("12", "-3", "0", chance(30) ? "x1" : "7")
      );
      case Scalar s -> scalar(s, "");
      case Obj o -> nx(o.cls());
      case ListOf l when l.element() instanceof Obj -> lineChanges(held == null ? null : (List<?>) held.get(heldName));
      case ListOf l -> {
        final var n = random.nextInt(3);
        final var out = new ArrayList<>();
        for (var i = 0; i < n; i++) out.add(pick(List.of("x", "y", "y")));
        if (chance(5)) out.add(null);
        yield out;
      }
      case MapOf mp -> {
        final var out = new LinkedHashMap<String, Object>();
        final var n = random.nextInt(3);
        for (var i = 0; i < n; i++) out.put(
          "k" + (1 + random.nextInt(3)),
          chance(20) ? null : mp.value() instanceof Obj o ? nx(o.cls()) : "w" + i
        );
        yield out;
      }
      default -> null;
    };
  }

  /**
   * A sent nested object of class {@code cls}: NX, or N where a renamed property sends the held
   * class.
   */
  private ObjV nx(final String cls) {
    return new ObjV(cls)
      .put("a", chance(50) ? null : "a9")
      .put("b", chance(50) ? null : 9)
      .put("c", cls.equals("N") ? (Object) (chance(50) ? 0 : 8) : chance(50) ? null : 8);
  }

  private Object lineChanges(final List<?> held) {
    final var out = new ArrayList<>();
    final var n = random.nextInt(3);
    for (var i = 0; i < n; i++) {
      final var roll = random.nextInt(100);
      Long id = null;
      if (roll < 55 && held != null && !held.isEmpty()) id = (Long) ((ObjV) pick(held)).get("id");
      else if (roll < 62) id = 9L;
      // no such element
      else if (roll < 65) {
        out.add(null);
        continue;
      }
      out.add(
        new ObjV("LnX").put("id", id).put("qty", chance(40) ? null : 50 + i).put("sku", chance(50) ? null : "n" + i)
      );
    }
    return out;
  }
}

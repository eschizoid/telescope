package io.github.eschizoid.telescope.codegen;

import io.github.eschizoid.telescope.codegen.LawsModel.Cls;
import io.github.eschizoid.telescope.codegen.LawsModel.ListOf;
import io.github.eschizoid.telescope.codegen.LawsModel.MapOf;
import io.github.eschizoid.telescope.codegen.LawsModel.Obj;
import io.github.eschizoid.telescope.codegen.LawsModel.Opt;
import io.github.eschizoid.telescope.codegen.LawsModel.Scalar;
import io.github.eschizoid.telescope.codegen.LawsModel.SetOf;
import io.github.eschizoid.telescope.codegen.LawsModel.Ty;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * Values as the interpreter holds them, and the bridge between them and the objects of a compiled
 * model. A value is null, a {@code String}, {@code Integer}, {@code Long} or {@code Boolean}, an
 * {@link EnumV}, an {@link ObjV}, a {@code List}, a {@link SetV}, a {@code Map} keyed by text or an
 * {@code Optional}. Two values are the same where {@link #show} gives the same text.
 */
final class LawsValues {

  private LawsValues() {}

  /** An enum constant, by name: the classes of the two columns are not the same classes. */
  record EnumV(String name) {}

  /** A set: its elements, in no order that counts. */
  record SetV(List<Object> elements) {}

  /** An object of a class of the model, its properties in the order the class declares them. */
  static final class ObjV {

    final String cls;
    final LinkedHashMap<String, Object> props = new LinkedHashMap<>();

    ObjV(final String cls) {
      this.cls = cls;
    }

    Object get(final String prop) {
      return props.get(prop);
    }

    ObjV put(final String prop, final Object value) {
      props.put(prop, value);
      return this;
    }
  }

  // ---- show -------------------------------------------------------------------------------

  /** The text two equal values share: sets in sorted order, maps by key, a cycle as {@code ^}. */
  static String show(final Object value) {
    return show(value, new IdentityHashMap<>());
  }

  private static String show(final Object v, final IdentityHashMap<Object, Boolean> path) {
    return switch (v) {
      case null -> "null";
      case String s -> "\"" + s + "\"";
      case Long l -> l + "L";
      case EnumV e -> e.name();
      case ObjV o -> {
        if (path.put(o, Boolean.TRUE) != null) yield "^" + o.cls;
        final var out = new StringBuilder(o.cls).append("{");
        var first = true;
        for (final var e : o.props.entrySet()) {
          if (!first) out.append(", ");
          first = false;
          out.append(e.getKey()).append("=").append(show(e.getValue(), path));
        }
        path.remove(o);
        yield out.append("}").toString();
      }
      case SetV s -> {
        final var shown = new ArrayList<String>();
        for (final var e : s.elements()) shown.add(show(e, path));
        shown.sort(null);
        yield "set" + shown;
      }
      case List<?> l -> {
        final var shown = new ArrayList<String>();
        for (final var e : l) shown.add(show(e, path));
        yield shown.toString();
      }
      case Map<?, ?> m -> {
        final var sorted = new TreeMap<String, String>();
        for (final var e : m.entrySet()) sorted.put(String.valueOf(e.getKey()), show(e.getValue(), path));
        yield "map" + sorted;
      }
      case Optional<?> o -> o.isPresent() ? "Opt[" + show(o.get(), path) + "]" : "Opt[]";
      default -> v.toString();
    };
  }

  // ---- copy -------------------------------------------------------------------------------

  /** A deep copy of {@code value}, sharing where it shares. */
  static Object copy(final Object value) {
    return copy(value, new IdentityHashMap<>());
  }

  private static Object copy(final Object v, final IdentityHashMap<Object, Object> done) {
    return switch (v) {
      case ObjV o -> {
        final var seen = done.get(o);
        if (seen != null) yield seen;
        final var c = new ObjV(o.cls);
        done.put(o, c);
        for (final var e : o.props.entrySet()) c.props.put(e.getKey(), copy(e.getValue(), done));
        yield c;
      }
      case SetV s -> new SetV(copyAll(s.elements(), done));
      case List<?> l -> copyAll(l, done);
      case Map<?, ?> m -> {
        final var c = new LinkedHashMap<String, Object>();
        for (final var e : m.entrySet()) c.put((String) e.getKey(), copy(e.getValue(), done));
        yield c;
      }
      case Optional<?> o -> o.map(x -> copy(x, done));
      case null, default -> v;
    };
  }

  private static List<Object> copyAll(final Collection<?> values, final IdentityHashMap<Object, Object> done) {
    final var c = new ArrayList<>();
    for (final var e : values) c.add(copy(e, done));
    return c;
  }

  // ---- build ------------------------------------------------------------------------------

  /** The objects of one compiled model, built from values and read back into them. */
  static final class Bridge {

    private final Map<String, Cls> classes;
    private final ClassLoader loader;
    private final String pkg;

    Bridge(final Map<String, Cls> classes, final ClassLoader loader, final String pkg) {
      this.classes = classes;
      this.loader = loader;
      this.pkg = pkg;
    }

    Class<?> type(final String simple) {
      // A case of a sealed value may be declared inside its sealed interface.
      for (final var outer : List.of("", "Ki$", "KiV$")) {
        try {
          return Class.forName(pkg + "." + outer + simple, true, loader);
        } catch (final ClassNotFoundException e) {
          if (outer.equals("KiV$")) throw new IllegalStateException(e);
        }
      }
      throw new IllegalStateException(simple);
    }

    /** The object {@code value} describes, as {@code ty}; one object for each value object. */
    Object build(final Object value, final Ty ty) {
      return build(value, ty, new IdentityHashMap<>());
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private Object build(final Object v, final Ty ty, final IdentityHashMap<Object, Object> done) {
      if (v == null) return null;
      return switch (ty) {
        case Scalar s -> switch (s) {
          case COLOR, HUE -> Enum.valueOf((Class) type(s.java), ((EnumV) v).name());
          default -> v;
        };
        // A value of a sealed interface is one of its cases, by the class it names.
        case Obj o -> buildObj((ObjV) v, classes.getOrDefault(o.cls(), classes.get(((ObjV) v).cls)), done);
        case ListOf l -> {
          final var out = new ArrayList<>();
          for (final var e : (List<?>) v) out.add(build(e, l.element(), done));
          yield out;
        }
        case SetOf s -> {
          final var out = new LinkedHashSet<>();
          for (final var e : ((SetV) v).elements()) out.add(build(e, s.element(), done));
          yield out;
        }
        case MapOf m -> {
          final var out = new LinkedHashMap<String, Object>();
          for (final var e : ((Map<String, ?>) v).entrySet()) out.put(e.getKey(), build(e.getValue(), m.value(), done));
          yield out;
        }
        case Opt o -> ((Optional<?>) v).map(x -> build(x, o.element(), done));
      };
    }

    private Object buildObj(final ObjV v, final Cls cls, final IdentityHashMap<Object, Object> done) {
      final var seen = done.get(v);
      if (seen != null) return seen;
      final var type = type(cls.name());
      try {
        if (cls.ctor()) {
          // The constructor takes the properties in the reverse of the order the class declares.
          final var args = new Object[cls.props().size()];
          for (var i = 0; i < args.length; i++) {
            final var p = cls.props().get(args.length - 1 - i);
            args[i] = build(v.get(p.name()), p.ty(), done);
          }
          final var made = type.getConstructors()[0].newInstance(args);
          done.put(v, made);
          return made;
        }
        if (cls.record()) {
          final var args = new Object[cls.props().size()];
          for (var i = 0; i < args.length; i++) {
            final var p = cls.props().get(i);
            args[i] = build(v.get(p.name()), p.ty(), done);
          }
          final var made = type.getDeclaredConstructors()[0].newInstance(args);
          done.put(v, made);
          return made;
        }
        final var made = type.getConstructor().newInstance();
        done.put(v, made);
        for (final var p : cls.props()) {
          setter(type, p.name()).invoke(made, build(v.get(p.name()), p.ty(), done));
        }
        return made;
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException("cannot build " + cls.name(), e);
      }
    }

    // ---- read -----------------------------------------------------------------------------

    /** The value {@code object}, of {@code ty}, holds. */
    Object read(final Object object, final Ty ty) {
      return read(object, ty, new IdentityHashMap<>());
    }

    private Object read(final Object o, final Ty ty, final IdentityHashMap<Object, Object> done) {
      if (o == null) return null;
      return switch (ty) {
        case Scalar s -> o instanceof Enum<?> e ? new EnumV(e.name()) : o;
        case Obj ob -> {
          final var cls = classes.getOrDefault(ob.cls(), classes.get(o.getClass().getSimpleName()));
          if (cls == null) yield "?" + o.getClass().getSimpleName() + ":" + o;
          if (!o.getClass().getSimpleName().equals(cls.name())) yield "?" + o.getClass().getSimpleName() + ":" + o;
          final var seen = done.get(o);
          if (seen != null) yield seen;
          final var v = new ObjV(cls.name());
          done.put(o, v);
          for (final var p : cls.props()) v.put(p.name(), read(get(o, cls, p.name()), p.ty(), done));
          yield v;
        }
        case ListOf l -> {
          if (!(o instanceof List<?> list)) yield "?" + o.getClass().getSimpleName() + o;
          final var out = new ArrayList<>();
          for (final var e : list) out.add(read(e, l.element(), done));
          yield out;
        }
        case SetOf s -> {
          if (!(o instanceof Set<?> set)) yield "?" + o.getClass().getSimpleName() + o;
          final var out = new ArrayList<>();
          for (final var e : set) out.add(read(e, s.element(), done));
          yield new SetV(out);
        }
        case MapOf m -> {
          final var out = new LinkedHashMap<String, Object>();
          for (final var e : ((Map<?, ?>) o).entrySet())
            out.put(String.valueOf(e.getKey()), read(e.getValue(), m.value(), done));
          yield out;
        }
        case Opt op -> ((Optional<?>) o).map(x -> read(x, op.element(), done));
      };
    }

    /** Property {@code prop} of {@code o}, read through its accessor. */
    Object get(final Object o, final Cls cls, final String prop) {
      try {
        final Method m = o.getClass().getMethod(cls.record() ? prop : "get" + LawsModel.cap(prop));
        return m.invoke(o);
      } catch (final ReflectiveOperationException e) {
        throw new IllegalStateException("cannot read " + cls.name() + "." + prop, e);
      }
    }

    private static Method setter(final Class<?> type, final String prop) {
      final var name = "set" + LawsModel.cap(prop);
      for (final var m : type.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == 1) return m;
      throw new IllegalStateException(type.getSimpleName() + " has no " + name);
    }
  }
}

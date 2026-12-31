package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.conversion.FromMapProvider;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.NullDefaults;
import io.github.eschizoid.telescope.internal.Records;
import io.github.eschizoid.telescope.internal.pairing.MapValueTypes;
import io.github.eschizoid.telescope.internal.pairing.Property;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.RefusalLayout;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import io.github.eschizoid.telescope.introspection.OpticNode;
import io.github.eschizoid.telescope.mapping.Extract;
import io.github.eschizoid.telescope.mapping.MapExtractStep;
import io.github.eschizoid.telescope.mapping.Require;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The engine behind {@link Telescope#fromMap(Class, MapExtractStep...)} — the untyped {@code
 * Map<String, Object> → T} boundary factory. The {@code Telescope} facade validates nothing and
 * delegates here, keeping the factories-delegate-to-engines shape.
 *
 * <p>Every component / property is resolved once at build time to a slot: the map key it reads, the
 * conversion it applies and whether the key is required. A row decides the slot it names. Every
 * other slot reads the key with its own name and converts the value as the binder generated for
 * {@code @FromMap} converts it, so with no rows the two paths read the same map the same way.
 *
 * <p>On the record path the per-call forward is fully positional: a source {@code Map.get} plus
 * converter per slot, the type default where a slot has no value (the JLS default for its declared
 * type, or an empty {@code List}/{@code Set}/{@code Map}/{@code Optional}), and one cached
 * canonical-constructor invocation — no name lookup survives. On the bean path the writer's {@code
 * construct} contract stays name-driven, so one {@code name→index} lookup per property remains.
 */
final class FromMap {

  private FromMap() {}

  /**
   * What one component / property is filled from.
   *
   * @param key the map key the slot answers to
   * @param converter applied to a non-null value under {@code key}; null for a slot not written
   * @param required whether a missing value refuses the source rather than defaulting
   * @param written whether the value is converted and written; false for a bean property the writer
   *     cannot set, whose key is at most checked for presence
   */
  private record Slot(String key, Function<Object, Object> converter, boolean required, boolean written) {}

  /**
   * The refusal of the property {@code name} of {@code target}, declared {@code declared}, which no
   * row names and whose type has no conversion, as {@code refusal} says: what the map cannot
   * become, the property, and the lines to write.
   */
  private static String unread(
    final Class<?> target,
    final String name,
    final Type declared,
    final FromMapCoercions.Refusal refusal,
    final Beans.BeanWriter<?> writer
  ) {
    final var owner = target.getSimpleName();
    final var at = refusal.at();
    final var atName = typeText(at);
    final var reason = switch (refusal.kind()) {
      case NO_BINDER -> "nothing says how a Map becomes " + Tables.article(atName);
      case COLLECTION_SUBTYPE -> !(at instanceof Class<?> raw) || !raw.isInterface()
        ? atName + " is a class of its own for " + collectionWord(at)
        : declared instanceof ParameterizedType
          ? Tables.article(atName) + " is neither a List, a Set nor a Map"
          : Tables.article(atName) +
            (Map.class.isAssignableFrom(raw) ? " with no key and value types" : " with no element type") +
            " cannot be read";
      default -> switch (at) {
        case Class<?> c when c.isArray() -> "an array cannot be read from a map value";
        case GenericArrayType __ -> "an array cannot be read from a map value";
        case TypeVariable<?> v -> "its type " +
        v.getName() +
        " is a type variable, which a map value cannot be read as";
        case WildcardType w -> "its type argument " +
        w.getTypeName() +
        " is a wildcard, which a map value cannot be read as";
        default -> Tables.article(atName) + " cannot be read from a map value";
      };
    };
    final var accessor = target.isRecord() ? name : Applying.FACTS.accessor(target, name);
    final var layout = RefusalLayout.of(
      "Telescope.fromMap(" + owner + ".class) cannot read " + name + ": " + reason
    ).field(name, typeText(declared), "the value of \"" + name + "\"");
    if (refusal.kind() == MapValueTypes.Kind.NO_BINDER) layout.write(
      "@FromMap",
      "on " + atName + ", compiled with telescope-codegen"
    );
    if (refusal.kind() == MapValueTypes.Kind.COLLECTION_SUBTYPE) layout.write(
      declaredAs(at, declared) + " " + name,
      "in " + owner
    );
    layout.write(
      "extract(\"" +
        name +
        "\", " +
        owner +
        "::" +
        (accessor != null ? accessor : name) +
        ", " +
        RefusalLayout.UNKNOWN +
        ")",
      "a method of yours that takes the value of \"" + name + "\" and gives the " + typeText(declared)
    );
    if (refusal.kind() == MapValueTypes.Kind.NO_BINDER && at instanceof Class<?> nested) layout.then(
      "In a named module, module-info.java also declares: provides " +
        FromMapProvider.class.getName() +
        " with " +
        nested.getCanonicalName() +
        "FromMap.Provider;"
    );
    return layout.text();
  }

  /**
   * What {@code type}, a class of its own for a collection, is a class for: a list, a set, a map.
   */
  private static String collectionWord(final Type type) {
    final var raw = type instanceof Class<?> c ? c : null;
    if (raw == null) return "a collection";
    if (List.class.isAssignableFrom(raw)) return "a list";
    if (Set.class.isAssignableFrom(raw)) return "a set";
    if (Map.class.isAssignableFrom(raw)) return "a map";
    return "a collection";
  }

  /**
   * The interface {@code at}, a class of its own for a collection, is declared as in its place: a
   * {@code List}, {@code Set} or {@code Map} of the type arguments {@code declared} gives it, or
   * {@code …} where none does.
   */
  private static String declaredAs(final Type at, final Type declared) {
    final var word = collectionWord(at);
    final var iface = switch (word) {
      case "a list" -> "List";
      case "a set" -> "Set";
      case "a map" -> "Map";
      default -> "Collection";
    };
    final var arguments = new ArrayList<String>();
    if (declared instanceof ParameterizedType parameterized) {
      for (final var argument : parameterized.getActualTypeArguments()) arguments.add(typeText(argument));
    } else if (at instanceof Class<?> raw && raw.getGenericSuperclass() instanceof ParameterizedType parent) {
      for (final var argument : parent.getActualTypeArguments()) arguments.add(typeText(argument));
    }
    if (arguments.isEmpty()) arguments.add(
      iface.equals("Map") ? RefusalLayout.UNKNOWN + ", " + RefusalLayout.UNKNOWN : RefusalLayout.UNKNOWN
    );
    return iface + "<" + String.join(", ", arguments) + ">";
  }

  /** {@code type} by simple names, its arguments included. */
  private static String typeText(final Type type) {
    return switch (type) {
      case Class<?> c when c.isArray() -> typeText(c.getComponentType()) + "[]";
      case Class<?> c -> c.getSimpleName();
      case ParameterizedType p -> {
        final var arguments = new ArrayList<String>();
        for (final var argument : p.getActualTypeArguments()) arguments.add(typeText(argument));
        yield typeText(p.getRawType()) + "<" + String.join(", ", arguments) + ">";
      }
      case GenericArrayType a -> typeText(a.getGenericComponentType()) + "[]";
      default -> type.getTypeName();
    };
  }

  private static final ReflectionProps INTERFACE_PROPS = new ReflectionProps();

  @SuppressWarnings("unchecked")
  static <T> Mapper<Map<String, Object>, T> build(final Class<T> target, final MapExtractStep... rows) {
    Objects.requireNonNull(target, "target");
    Objects.requireNonNull(rows, "rows");
    // A class nothing can make is refused by its cause, before anything asks how it is built.
    if (!target.isRecord() && (target.isInterface() || Modifier.isAbstract(target.getModifiers()))) {
      final var refusal = RefusalLayout.of(
        "Telescope.fromMap(" +
          target.getSimpleName() +
          ".class) cannot make " +
          Tables.article(target.getSimpleName()) +
          ": it is " +
          (target.isInterface() ? "an interface" : "abstract")
      );
      // An interface's readers are the components of a record that implements it.
      final var readers = target.isInterface() ? INTERFACE_PROPS.interfaceReaders(target) : List.<Property<Type>>of();
      if (readers.isEmpty()) refusal.write(
        "Telescope.fromMap(" + RefusalLayout.UNKNOWN + ".class)",
        "a record, or a class with setters, a builder or a constructor of its properties"
      );
      else {
        final var components = new ArrayList<String>(readers.size());
        for (final var reader : readers) components.add(typeText(reader.declared()) + " " + reader.name());
        refusal
          .write(
            "record " +
              RefusalLayout.UNKNOWN +
              "(" +
              String.join(", ", components) +
              ") implements " +
              target.getSimpleName() +
              " {}",
            "a record of yours that implements " + target.getSimpleName()
          )
          .with("Telescope.fromMap(" + RefusalLayout.UNKNOWN + ".class)", "that record");
      }
      throw new IllegalArgumentException(refusal.text());
    }
    final var byField = new LinkedHashMap<String, MapExtractStep>();
    for (final var row : rows) {
      if (!(row instanceof Extract<?, ?>) && !(row instanceof Require<?, ?>)) throw new IllegalArgumentException(
        "Telescope.fromMap rows must be built via MapExtractStep.extract(...) or MapExtractStep.required(...)"
      );
      final var fieldName = PropertyNames.property(LambdaIntrospection.methodNameOf(row.targetAccessor()));
      if (byField.put(fieldName, row) != null) throw new IllegalArgumentException(
        "Telescope.fromMap: duplicate extract row for target field '" + fieldName + "'"
      );
    }
    // Fail loud on a row that matches no target component/property — the slot alignment below
    // would otherwise silently ignore it (the extract key never read, the converter never run).
    final var known = target.isRecord()
      ? Arrays.stream(target.getRecordComponents()).map(RecordComponent::getName).toList()
      : List.of(Beans.propertyNames(target));
    final Beans.BeanWriter<T> writer = target.isRecord() ? null : Beans.autoWriter(target);
    // A bean property is converted to the type its write takes: its getter's type, or the type of
    // a setter that a value of the getter's type cannot be passed to. The generated binder
    // converts to the same type.
    final var typeByName = LinkedHashMap.<String, Type>newLinkedHashMap(known.size());
    if (target.isRecord()) {
      for (final var comp : target.getRecordComponents()) typeByName.put(comp.getName(), comp.getGenericType());
    } else {
      for (final var name : known) typeByName.put(name, Beans.conversionType(writer, target, name));
    }
    for (final var fieldName : byField.keySet()) {
      if (!known.contains(fieldName)) throw new IllegalArgumentException(
        "Telescope.fromMap: extract row targets '" +
          fieldName +
          "', which is not a component/property of " +
          target.getSimpleName() +
          ". Known fields: " +
          known +
          "."
      );
    }
    final var kind = target.isRecord() ? "component" : "property";
    // A key @FromMap(required = ...) declares is the component's own name, so it can bind only a
    // slot that reads that name: one no row names, or a row reading the same key. A mapper whose
    // rows all read other keys never asks the provider, which may not be able to answer.
    final var readsOwnName = known
      .stream()
      .anyMatch(name -> !byField.containsKey(name) || byField.get(name).key().equals(name));
    final List<String> declaredRequired;
    try {
      declaredRequired = readsOwnName ? FromMapCoercions.requiredOf(target) : List.of();
    } catch (final UnsupportedOperationException e) {
      throw new IllegalArgumentException(
        "Telescope.fromMap: " + target.getSimpleName() + " has a registered @FromMap binder, but " + e.getMessage(),
        e
      );
    }
    if (writer != null) {
      for (final var name : known) {
        final var ambiguity = Beans.setterAmbiguity(writer, target, name);
        if (ambiguity != null) throw new IllegalArgumentException("Telescope.fromMap: " + ambiguity);
      }
    }
    final var slots = LinkedHashMap.<String, Slot>newLinkedHashMap(known.size());
    for (final var entry : typeByName.entrySet()) {
      final var name = entry.getKey();
      final var row = byField.get(name);
      if (row != null) {
        slots.put(
          name,
          new Slot(
            row.key(),
            (Function<Object, Object>) row.converter(),
            row instanceof Require<?, ?> || (row.key().equals(name) && declaredRequired.contains(name)),
            true
          )
        );
        continue;
      }
      // A bean property the writer cannot set is never converted, and its type is never resolved:
      // its value would be dropped, so neither a value that does not convert nor a type with no
      // conversion can refuse anything on its account. A declared requirement on it still holds,
      // so its key is checked for presence and nothing more. The generated binder leaves the
      // same property out.
      final var written = writer == null || writer.writes(name) || Beans.writtenOnlyConverted(writer, target, name);
      if (!written) {
        slots.put(name, new Slot(name, null, declaredRequired.contains(name), false));
        continue;
      }
      // A component no row names reads the key with its own name, converted as the generated
      // binder converts it, and is required when the target's own @FromMap(required = ...) says
      // so. A type with no conversion is refused here, where the generated binder refuses it too.
      final var refusal = FromMapCoercions.refusalOf(entry.getValue());
      if (refusal.isPresent()) throw new IllegalArgumentException(
        unread(target, name, entry.getValue(), refusal.get(), writer)
      );
      final var converter = FromMapCoercions.converterFor(entry.getValue(), (reason, cause) ->
        new IllegalArgumentException(
          "Telescope.fromMap: " +
            kind +
            " '" +
            name +
            "' of " +
            target.getSimpleName() +
            " is declared " +
            DeepMap.simpleTypeName(entry.getValue()) +
            " and no row names it: " +
            reason,
          cause
        )
      );
      slots.put(name, new Slot(name, named(converter, name), declaredRequired.contains(name), true));
    }
    if (writer != null) refuseUnwritableRows(target, writer, byField);
    final Function<Map<String, Object>, T> forward =
      writer == null ? recordForward(target, slots) : beanForward(target, writer, slots);
    // The slot alignment above already decided every component's fate — surface those decisions
    // as the explain() trail instead of throwing them away: one Extracted row per slot that reads a
    // key, saying which key and what an absent key does to it, and one MISSING_SOURCE skip per
    // slot that neither is written nor requires its key. The report is derived from the same data
    // the forward path runs on, so it cannot drift.
    final var trail = new ArrayList<OpticNode>(known.size());
    for (final var comp : known) {
      final var slot = slots.get(comp);
      if (!slot.written() && !slot.required()) {
        trail.add(new OpticNode.Skipped(comp, OpticNode.Reason.MISSING_SOURCE));
        continue;
      }
      trail.add(
        new OpticNode.Extracted(
          slot.key(),
          comp,
          DeepMap.simpleTypeName(typeByName.get(comp)),
          slot.required() ? OpticNode.WhenAbsent.REFUSES : OpticNode.WhenAbsent.DEFAULTS
        )
      );
    }
    return Mapper.create(forward, (Class<Map<String, Object>>) (Class<?>) Map.class, target, trail);
  }

  /**
   * Record path — the full positional bind. Each canonical component resolves at build time to its
   * slot (source key + converter) and its type default; the forward call fills a positional args
   * array and invokes the cached canonical-constructor handle via {@link Records#construct(Class,
   * Object[])}. No name-keyed dispatch survives to the hot path.
   */
  @SuppressWarnings("unchecked")
  private static <T> Function<Map<String, Object>, T> recordForward(
    final Class<T> target,
    final Map<String, Slot> slots
  ) {
    final var comps = target.getRecordComponents();
    final var n = comps.length;
    final var keys = new String[n];
    final var converters = (Function<Object, Object>[]) new Function<?, ?>[n];
    final var defaults = new Object[n];
    final var names = new String[n];
    final var required = new boolean[n];
    for (var i = 0; i < n; i++) {
      names[i] = comps[i].getName();
      final var slot = slots.get(names[i]);
      keys[i] = slot.key();
      converters[i] = slot.converter();
      required[i] = slot.required();
      defaults[i] = unfilledDefault(comps[i].getType(), comps[i].getGenericType());
    }
    final var refusal = MissingKeys.of(target, "component", keys, names, required);
    return mapSrc -> {
      if (mapSrc == null) return null;
      refusal.check(mapSrc);
      final var args = new Object[n];
      for (var i = 0; i < n; i++) {
        final var value = mapSrc.get(keys[i]);
        args[i] = value == null ? defaults[i] : converters[i].apply(value);
      }
      return Records.construct(target, args);
    };
  }

  /**
   * Bean path — build-time alignment to the writer's property order. The writer's {@code construct}
   * contract is name-driven, so the per-call closure keeps a name entry point but resolves it
   * through one prebuilt name→index map into the positional arrays. The writer's own internals
   * (setter resolution) are unchanged here.
   */
  @SuppressWarnings("unchecked")
  private static <T> Function<Map<String, Object>, T> beanForward(
    final Class<T> target,
    final Beans.BeanWriter<T> writer,
    final Map<String, Slot> slots
  ) {
    final var propertyNames = Beans.propertyNames(target);
    final var n = propertyNames.length;
    final var keys = new String[n];
    final var converters = (Function<Object, Object>[]) new Function<?, ?>[n];
    final var defaults = new Object[n];
    final var required = new boolean[n];
    final var written = new boolean[n];
    final var indexByName = HashMap.<String, Integer>newHashMap(n);
    for (var i = 0; i < n; i++) {
      indexByName.put(propertyNames[i], i);
      final var slot = slots.get(propertyNames[i]);
      keys[i] = slot.key();
      converters[i] = slot.converter();
      required[i] = slot.required();
      written[i] = slot.written();
      final var propertyType = Beans.conversionType(writer, target, propertyNames[i]);
      defaults[i] = unfilledDefault(rawOf(propertyType), propertyType);
    }
    // A property written only through a setter its getter's type cannot reach is left out of the
    // writer's build, so its converted value is written once the bean exists.
    final var afterBuild = new ArrayList<Integer>();
    final var convertedWriters = (BiConsumer<Object, Object>[]) new BiConsumer<?, ?>[n];
    for (var i = 0; i < n; i++) {
      if (!written[i] || !Beans.writtenOnlyConverted(writer, target, propertyNames[i])) continue;
      afterBuild.add(i);
      convertedWriters[i] = Beans.convertedWriter(target, propertyNames[i]);
    }
    final var refusal = MissingKeys.of(target, "property", keys, propertyNames, required);
    return mapSrc -> {
      if (mapSrc == null) return null;
      refusal.check(mapSrc);
      final Function<String, Object> valueByName = name -> {
        final var i = indexByName.get(name);
        if (i == null) return null;
        final var value = written[i] ? mapSrc.get(keys[i]) : null;
        return value == null ? defaults[i] : converters[i].apply(value);
      };
      final var bean = writer.construct(propertyNames, valueByName);
      for (final var i : afterBuild) convertedWriters[i].accept(bean, valueByName.apply(propertyNames[i]));
      return bean;
    };
  }

  /**
   * {@code converter}, whose refusal of a value is placed inside the property {@code name}, so it
   * names where the value is as the generated binder names it.
   */
  private static Function<Object, Object> named(final Function<Object, Object> converter, final String name) {
    return raw -> {
      try {
        return converter.apply(raw);
      } catch (final ValueRefused refused) {
        throw refused.under(name);
      }
    };
  }

  /**
   * Refuses a row naming a bean property the bean's writer has no way to set: a getter with no
   * setter, builder method or constructor parameter behind it. Its value would be read and dropped,
   * or never read at all, so a source that carried it would come back without it and nothing would
   * say so.
   */
  private static void refuseUnwritableRows(
    final Class<?> target,
    final Beans.BeanWriter<?> writer,
    final Map<String, MapExtractStep> byField
  ) {
    for (final var row : byField.entrySet()) {
      // A row converts its value for the property's own type, which this setter cannot take.
      final var refusal = Beans.setterRefusal(writer, target, row.getKey());
      if (refusal != null) throw new IllegalArgumentException("Telescope.fromMap: " + refusal);
      if (!writer.writes(row.getKey())) throw new IllegalArgumentException(
        "Telescope.fromMap: a row names property '" +
          row.getKey() +
          "' of " +
          target.getSimpleName() +
          ", which has no setter, builder method or constructor parameter to write it, so the value" +
          " read for key \"" +
          row.getValue().key() +
          "\" would be dropped. Remove the row, or give " +
          target.getSimpleName() +
          " a way to write '" +
          row.getKey() +
          "'."
      );
    }
  }

  /**
   * The class behind a declared type, or null for a type variable, wildcard or generic array, which
   * have none. A component declared with type arguments is a {@link ParameterizedType}, whose raw
   * type the reflection API always reports as a {@link Class}; reading only for a {@code Class}
   * would answer null for every such component and leave the fit test below testing nothing.
   */
  private static Class<?> rawOf(final Type type) {
    if (type instanceof Class<?> raw) return raw;
    return type instanceof ParameterizedType parameterized ? (Class<?>) parameterized.getRawType() : null;
  }

  /**
   * The value for a slot the map leaves without one: the JLS default for its declared type, except
   * that {@code List}, {@code Set}, {@code Map} and {@code Optional} come back empty. That is what
   * the binder generated for {@code @FromMap} produces, so the two paths hand back the same record
   * for the same map.
   *
   * <p>Only the empty containers and the empty {@code Optional} are taken from the substitution
   * table. The rest of it stands in for a null the mapping engine met, {@code ""} for a {@code
   * String} and {@code ZERO} for a {@code BigDecimal}, which is a different question from what a
   * missing value leaves behind. The table returns null for a primitive, which a primitive slot
   * cannot hold, so a primitive takes its own default from the helper the rebuild path uses.
   *
   * <p>The table answers for a container family, and its empty singleton does not fit every member
   * of one: a component declared {@code ArrayList} cannot hold it. Such a component reaches here
   * only when a row names it or the bean's writer cannot set it, since any other is refused while
   * the mapper is built, and it is left {@code null}.
   */
  private static Object unfilledDefault(final Class<?> raw, final Type generic) {
    if (raw != null && raw.isPrimitive()) return Placeholders.primitiveDefault(raw);
    final var tabled = NullDefaults.defaultFor(generic);
    final var emptyContainer = tabled instanceof Collection<?> || tabled instanceof Map<?, ?>;
    if (!emptyContainer && !(tabled instanceof Optional<?>)) return null;
    return raw == null || raw.isInstance(tabled) ? tabled : null;
  }
}

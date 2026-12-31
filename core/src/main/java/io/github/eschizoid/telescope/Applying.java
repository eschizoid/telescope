package io.github.eschizoid.telescope;

import io.github.eschizoid.telescope.Telescope.Accessor;
import io.github.eschizoid.telescope.conversion.ApplyCode;
import io.github.eschizoid.telescope.conversion.Changes;
import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.conversion.Matching;
import io.github.eschizoid.telescope.conversion.RefusedValueException;
import io.github.eschizoid.telescope.conversion.ServiceNeeds;
import io.github.eschizoid.telescope.conversion.Updater;
import io.github.eschizoid.telescope.conversion.Writes;
import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.LambdaIntrospection;
import io.github.eschizoid.telescope.internal.NativeImage;
import io.github.eschizoid.telescope.internal.Records;
import io.github.eschizoid.telescope.internal.pairing.ApplyRules;
import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import io.github.eschizoid.telescope.internal.pairing.ChainRules;
import io.github.eschizoid.telescope.internal.pairing.ChainWording;
import io.github.eschizoid.telescope.internal.pairing.CheckWording;
import io.github.eschizoid.telescope.internal.pairing.EntityFacts;
import io.github.eschizoid.telescope.internal.pairing.IgnoringRules;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReferenceShapes;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.RefusalLayout;
import java.io.Serializable;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.text.Format;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The runtime path of a mapper declared by {@code apply(...).to(...)}: its words read and checked
 * by the shared {@link ApplyRules}, then run through the accessors {@link Beans} and {@link
 * Records} bind, with no generated code. Every refusal of a change is made by {@link #prepare}, at
 * every depth, before any write is made.
 */
final class Applying implements ApplyCode<Object, Object> {

  private static final ReflectionProps PROPS = new ReflectionProps();

  /**
   * Whether {@code property} of {@code held} may be the owning side of a relation, which a
   * collection's {@code mappedBy} names. Outside a native image every property may, and the class
   * it holds is opened to look. Inside one, where the members of a class no conversion opens are
   * hidden, only a property whose field or getter carries the persistence API's {@code ManyToOne}
   * or {@code OneToOne}, read by name, so a class without that API on its path answers false.
   */
  static boolean joins(final Class<?> held, final String property) {
    if (!NativeImage.IN_IMAGE) return true;
    for (Class<?> at = held; at != null && at != Object.class; at = at.getSuperclass()) {
      try {
        if (relation(at.getDeclaredField(property).getAnnotations())) return true;
      } catch (final NoSuchFieldException | SecurityException | LinkageError absent) {
        // The property may be backed by no field of this class.
      }
    }
    final var getter = Beans.propertyGetter(held, property);
    return getter != null && relation(getter.getAnnotations());
  }

  /**
   * Whether {@code annotations} hold the persistence API's {@code ManyToOne} or {@code OneToOne}.
   */
  private static boolean relation(final Annotation[] annotations) {
    for (final var annotation : annotations) {
      final var name = annotation.annotationType().getName();
      if (
        name.equals("jakarta.persistence.ManyToOne") ||
        name.equals("jakarta.persistence.OneToOne") ||
        name.equals("javax.persistence.ManyToOne") ||
        name.equals("javax.persistence.OneToOne")
      ) return true;
    }
    return false;
  }

  /** What the world of classes at run time knows of a held class. */
  static final ApplyRules.Facts<Type> FACTS = new ApplyRules.Facts<>() {
    @Override
    public boolean setter(final Type owner, final String property) {
      final var type = (Class<?>) PROPS.erasure(owner);
      return !type.isRecord() && Beans.capturedWriter(type, property) != null;
    }

    @Override
    public boolean ownEquals(final Type type) {
      final var raw = (Class<?>) PROPS.erasure(type);
      if (raw.isPrimitive()) return true;
      try {
        return raw.getMethod("equals", Object.class).getDeclaringClass() != Object.class;
      } catch (final NoSuchMethodException none) {
        return false;
      }
    }

    @Override
    public boolean buildable(final Type owner) {
      return Beans.noArgConstructor((Class<?>) PROPS.erasure(owner)) != null;
    }

    @Override
    public boolean generated(final Type owner, final String property) {
      return ContainerCopy.generated((Class<?>) PROPS.erasure(owner), property);
    }

    @Override
    public boolean version(final Type owner, final String property) {
      return ContainerCopy.version((Class<?>) PROPS.erasure(owner), property);
    }

    @Override
    public EntityFacts.Reference<Type> reference(final Type owner, final String property) {
      final var reference = ContainerCopy.reference((Class<?>) PROPS.erasure(owner), property);
      return reference == null
        ? null
        : new EntityFacts.Reference<>(reference.entity(), reference.identifier(), reference.identifierType());
    }

    @Override
    public String mappedBy(final Type owner, final String collection) {
      return ContainerCopy.backReference((Class<?>) PROPS.erasure(owner), collection);
    }

    @Override
    public boolean joins(final Type owner, final String property) {
      return Applying.joins((Class<?>) PROPS.erasure(owner), property);
    }

    @Override
    public String accessor(final Type owner, final String property) {
      return getter((Class<?>) PROPS.erasure(owner), property);
    }

    @Override
    public boolean setterTakes(final Type element, final String property, final Type owner) {
      return Beans.setterTakes((Class<?>) PROPS.erasure(element), property, (Class<?>) PROPS.erasure(owner));
    }

    @Override
    public boolean adder(final Type owner, final String collection) {
      return Beans.collectionMembers((Class<?>) PROPS.erasure(owner), collection).adder() != null;
    }

    @Override
    public boolean remover(final Type owner, final String collection) {
      return Beans.collectionMembers((Class<?>) PROPS.erasure(owner), collection).remover() != null;
    }
  };

  private static final ApplyRules<Type> RULES = new ApplyRules<>(PROPS, FACTS);
  private static final ChainRules<Type> CHAINS = new ChainRules<>(PROPS);

  /**
   * The chain read and checked: the plan the shared rules decided, the words it refers to, and what
   * the mapper needs.
   */
  record Plan(String name, ApplyRules.Plan<Type> rules, List<ChainWord> words, List<ServiceNeeds.Need> needs) {}

  /**
   * Reads {@code words}, of the mapper {@code name} names changing a {@code held} from a {@code
   * sent}, refusing in one message every property nothing accounts for, every word naming what no
   * change can write, and every lambda where a word takes a method reference.
   *
   * @throws IllegalStateException listing every refusal
   */
  static Plan plan(final String name, final Class<?> sent, final Class<?> held, final List<ChainWord> words) {
    final var ruleWords = new ArrayList<ApplyRules.Word<Type>>();
    final var protects = new ArrayList<ApplyRules.Protect>();
    final var excepts = new ArrayList<IgnoringRules.Named<Type>>();
    final var kept = new ArrayList<ChainWord>();
    final var own = new ArrayList<ServiceNeeds.Need>();
    final var nested = new ArrayList<Object>();
    final var refusals = new ArrayList<String>();
    String keyHeld = null;
    String keySent = null;
    var keyed = false;
    for (final var word : words) {
      switch (word) {
        case ChainWord.Protect protect -> {
          for (final var accessor : protect.properties()) {
            final var written = held.getSimpleName() + "::" + ApplyChain.nameOf(accessor);
            if (LambdaIntrospection.isLambda(accessor)) {
              refusals.add(
                ChainWording.lambdaGiven(
                  name,
                  "protect",
                  held.getSimpleName(),
                  "protect(" + held.getSimpleName() + "::...)"
                )
              );
              continue;
            }
            protects.add(new ApplyRules.Protect(propertyOf(accessor, held), written));
          }
        }
        case ChainWord.Except except -> {
          for (final var accessor : except.properties()) {
            if (LambdaIntrospection.isLambda(accessor)) {
              refusals.add(
                ChainWording.lambdaGiven(
                  name,
                  "ignoring",
                  sent.getSimpleName(),
                  "ignoring(" + sent.getSimpleName() + "::...)"
                )
              );
              continue;
            }
            final Class<?> owner = LambdaIntrospection.receiverClassOf(accessor);
            excepts.add(
              new IgnoringRules.Named<>(
                owner,
                propertyOf(accessor, owner),
                owner.getSimpleName() + "::" + ApplyChain.nameOf(accessor)
              )
            );
          }
        }
        case ChainWord.Matching matching -> {
          if (keyed) {
            refusals.add(ApplyWording.matchingTwice(name));
            continue;
          }
          keyed = true;
          keyHeld = propertyOf(matching.held(), held);
          keySent = matching.sent() == null ? null : propertyOf(matching.sent(), sent);
        }
        case ChainWord.EachEdit each -> {
          final var refused = refusedLambda(name, held, each);
          if (refused != null) {
            refusals.add(refused);
            continue;
          }
          if (each.mapper() == null) {
            refusals.add(
              ApplyWording.updaterStillNull(
                name,
                "each(" +
                  held.getSimpleName() +
                  "::" +
                  ApplyChain.nameOf(each.target()) +
                  ", " +
                  RefusalLayout.UNKNOWN +
                  ")",
                propertyOf(each.target(), held),
                sent.getSimpleName()
              )
            );
            continue;
          }
          final var mapper = each.mapper();
          final var matched = mapper instanceof ApplyChain<?, ?> chain && chain.code().keyed();
          ruleWords.add(
            new ApplyRules.Word<>(
              ApplyRules.Kind.EACH,
              propertyOf(each.target(), held),
              held.getSimpleName() + "::" + ApplyChain.nameOf(each.target()),
              null,
              mapper.sourceClass(),
              mapper.targetClass(),
              matched,
              nameOfMapper(mapper),
              excepted(mapper),
              false,
              false,
              false,
              // The values of a map an updater with no matching makes are complete.
              matched ? List.of() : incomplete((ApplyChain<?, ?>) mapper)
            )
          );
          kept.add(word);
          nested.add(mapper);
        }
        default -> {
          // A setOnce holds the word it waits for, which writes only an object a change makes.
          final var once = word instanceof ChainWord.Once;
          final var inner = word instanceof ChainWord.Once wrapped ? wrapped.word() : word;
          final var refused = refusedLambda(name, held, inner);
          if (refused != null) {
            refusals.add(refused);
            continue;
          }
          final var unheld = refusedValue(name, held, inner, once);
          if (unheld != null) {
            refusals.add(unheld);
            continue;
          }
          final var written = held.getSimpleName() + "::" + ApplyChain.nameOf(inner.target());
          final var property = propertyOf(inner.target(), held);
          switch (inner) {
            case ChainWord.FromSource from -> ruleWords.add(
              new ApplyRules.Word<>(
                ApplyRules.Kind.FROM,
                property,
                written,
                read(from.steps().getFirst(), sent),
                null,
                null,
                false,
                null,
                Set.of(),
                from.steps().size() == 1 && from.orElse() == null,
                from.steps().size() == 1 && from.orElse() != null,
                once
              )
            );
            case ChainWord.Through through -> {
              // The mapper takes what the step gives and makes what the property holds, checked by
              // name, since the word's types no longer say it.
              final var reads = read(through.step(), sent);
              final var misfit =
                reads == null
                  ? null
                  : CHAINS.wholeRefusal(
                      name,
                      sent,
                      held,
                      reads,
                      property,
                      through.mapper().sourceClass(),
                      through.mapper().targetClass()
                    );
              if (misfit != null) {
                refusals.add(misfit);
                continue;
              }
              ruleWords.add(
                new ApplyRules.Word<>(
                  ApplyRules.Kind.FROM,
                  property,
                  written,
                  read(through.step(), sent),
                  null,
                  null,
                  false,
                  null,
                  Set.of(),
                  false,
                  false,
                  once
                )
              );
              nested.add(through.mapper());
            }
            case ChainWord.Updating updating -> {
              // A null updater is the field being initialised, or one declared after it.
              final var mapper = updating.updater();
              if (mapper == null) {
                refusals.add(
                  ApplyWording.updaterStillNull(
                    name,
                    "set(" +
                      written +
                      ").from(" +
                      sent.getSimpleName() +
                      "::" +
                      ApplyChain.nameOf(updating.step()) +
                      ", " +
                      RefusalLayout.UNKNOWN +
                      ")",
                    propertyOf(updating.step(), sent),
                    sent.getSimpleName()
                  )
                );
                continue;
              }
              final var matched = mapper instanceof ApplyChain<?, ?> chain && chain.code().keyed();
              // An updater named after a step giving several changes each element, as an each of
              // the sent property's name does.
              if (updatesElements(updating, sent, held)) {
                ruleWords.add(
                  new ApplyRules.Word<>(
                    ApplyRules.Kind.EACH,
                    property,
                    written,
                    read(updating.step(), sent),
                    mapper.sourceClass(),
                    mapper.targetClass(),
                    matched,
                    nameOfMapper(mapper),
                    excepted(mapper),
                    false,
                    updating.orElse() != null,
                    once,
                    matched ? List.of() : incomplete((ApplyChain<?, ?>) mapper)
                  )
                );
                nested.add(mapper);
                break;
              }
              ruleWords.add(
                new ApplyRules.Word<>(
                  ApplyRules.Kind.UPDATER,
                  property,
                  written,
                  read(updating.step(), sent),
                  mapper.sourceClass(),
                  mapper.targetClass(),
                  matched,
                  nameOfMapper(mapper),
                  Set.of(),
                  false,
                  false,
                  once,
                  matched ? List.of() : incomplete((ApplyChain<?, ?>) mapper)
                )
              );
              nested.add(mapper);
            }
            case ChainWord.Using using -> {
              final var service = LambdaIntrospection.serviceOf(using.method());
              // A static method taking what a change sends is a step of from(...), not a service's.
              if (LambdaIntrospection.isStaticReference(using.method()) && service.service().isAssignableFrom(sent)) {
                refusals.add(
                  ApplyWording.serviceStatic(
                    name,
                    property,
                    LambdaIntrospection.implClassOf(using.method()).getSimpleName() +
                      "::" +
                      LambdaIntrospection.methodNameOf(using.method()),
                    sent.getSimpleName(),
                    (once ? ".setOnce(" : ".set(") + written + ")"
                  )
                );
                continue;
              }
              own.add(
                new ServiceNeeds.Need(
                  service.service(),
                  (once ? "setOnce(" : "set(") + written + ").fromService(" + service.name() + ")",
                  null,
                  held.getSimpleName() + "." + property + ": computed by " + service.name()
                )
              );
              ruleWords.add(
                new ApplyRules.Word<>(
                  ApplyRules.Kind.USING,
                  property,
                  written,
                  null,
                  null,
                  null,
                  false,
                  service.name(),
                  Set.of(),
                  false,
                  false,
                  once
                )
              );
            }
            case ChainWord.Fixed __ -> ruleWords.add(
              new ApplyRules.Word<>(
                ApplyRules.Kind.TO,
                property,
                written,
                null,
                null,
                null,
                false,
                null,
                Set.of(),
                false,
                false,
                once
              )
            );
            default -> throw new IllegalStateException("not a word of apply(...): " + word);
          }
          kept.add(word);
        }
      }
    }
    if (!refusals.isEmpty()) throw new IllegalStateException(String.join("\n\n", refusals));
    final var checked = RULES.check(
      new ApplyRules.Declared<>(name, sent, held, ruleWords, protects, keyHeld, keySent, excepts)
    );
    if (checked.refusal() != null) throw new IllegalStateException(checked.refusal());
    references(checked.plan(), own);
    for (final var pair : checked.plan().pairs().values()) references(pair, own);
    return new Plan(name, checked.plan(), List.copyOf(kept), ServiceNeeds.joined(own, nested));
  }

  /** Adds the need of each reference {@code plan} makes, at every depth, to {@code needs}. */
  private static void references(final ApplyRules.Plan<Type> plan, final List<ServiceNeeds.Need> needs) {
    for (final var each : plan.steps()) {
      final var step = each instanceof ApplyRules.Defaulted<Type> defaulted ? defaulted.step() : each;
      if (!(step instanceof ApplyRules.Refer<Type> refer)) continue;
      final var owner = (Class<?>) PROPS.erasure(plan.held());
      final var reference = ContainerCopy.reference(owner, refer.property());
      final var names = new ReferenceShapes.Names(
        owner.getSimpleName(),
        refer.property(),
        ((Class<?>) PROPS.erasure(plan.sent())).getSimpleName(),
        refer.sent(),
        reference.entity().getSimpleName()
      );
      needs.add(
        new ServiceNeeds.Need(
          reference.resolver(),
          ReferenceShapes.row(names, reference.identifier()),
          null,
          ReferenceShapes.explain(names, reference.identifier(), null),
          reference.entity()
        )
      );
    }
  }

  /** The refusal of a lambda given where {@code word} takes a method reference, or null. */
  private static String refusedLambda(final String name, final Class<?> held, final ChainWord word) {
    final var target = word.target();
    if (target != null && LambdaIntrospection.isLambda(target)) {
      final var verb = word instanceof ChainWord.EachEdit ? "each" : "set";
      return ChainWording.lambdaGiven(name, verb, held.getSimpleName(), verb + "(" + held.getSimpleName() + "::...)");
    }
    final var written = held.getSimpleName() + "::" + ApplyChain.nameOf(target);
    final List<? extends Serializable> functions = switch (word) {
      case ChainWord.FromSource from -> from.steps();
      case ChainWord.Through through -> List.of(through.step());
      case ChainWord.Updating updating -> List.of(updating.step());
      case ChainWord.Using using -> List.of(using.method());
      default -> List.of();
    };
    for (final var function : functions) {
      if (!LambdaIntrospection.isLambda(function)) continue;
      final var using = word instanceof ChainWord.Using;
      return ChainWording.lambdaGiven(
        name,
        using ? "fromService" : "from",
        written,
        "set(" + written + ")." + (using ? "fromService(…)" : "from(Sent::…, …)")
      );
    }
    final var given = orElseOf(word);
    if (given != null && given.supplier() != null && LambdaIntrospection.isLambda(given.supplier())) {
      return ChainWording.lambdaGiven(name, "orElse", written, "orElse(…), a method taking nothing");
    }
    return null;
  }

  /**
   * The refusal of {@code to(null)}, {@code orElse(null)} and a step calling a method of a {@link
   * Format}, which keeps state while it formats, or null.
   */
  private static String refusedValue(final String name, final Class<?> held, final ChainWord word, final boolean once) {
    final var written = held.getSimpleName() + "::" + ApplyChain.nameOf(word.target());
    // setOnce(x).to(null) leaves a new object's property empty on purpose; on every change it would
    // clear what is held.
    if (word instanceof ChainWord.Fixed fixed && fixed.value() == null && !once) {
      return ApplyWording.toNull(name, written, held.getSimpleName(), propertyOf(word.target(), held));
    }
    final var given = orElseOf(word);
    if (given != null && given.value() == null && given.supplier() == null) {
      return ChainWording.orElseNull(name, written);
    }
    final List<Accessor<?, ?>> steps = switch (word) {
      case ChainWord.FromSource from -> from.steps();
      case ChainWord.Through through -> List.of(through.step());
      case ChainWord.Updating updating -> List.of(updating.step());
      default -> List.of();
    };
    for (final var step : steps) {
      if (LambdaIntrospection.boundReceiverOf(step) instanceof Format format) return ChainWording.formatReceiver(
        name,
        LambdaIntrospection.methodNameOf(step),
        written,
        format.getClass().getSimpleName()
      );
    }
    return null;
  }

  private static ChainWord.Default orElseOf(final ChainWord word) {
    return switch (word) {
      case ChainWord.FromSource from -> from.orElse();
      case ChainWord.Using using -> using.orElse();
      case ChainWord.Through through -> through.orElse();
      case ChainWord.Updating updating -> updating.orElse();
      default -> null;
    };
  }

  /** The properties of what {@code mapper} is sent that its {@code ignoring} names. */
  private static Set<String> excepted(final Updater<?, ?> mapper) {
    final var names = new HashSet<String>();
    if (!(mapper instanceof ApplyChain<?, ?> chain)) return names;
    for (final var word : chain.words()) {
      if (!(word instanceof ChainWord.Except except)) continue;
      for (final var accessor : except.properties()) {
        if (LambdaIntrospection.isLambda(accessor)) continue;
        final Class<?> owner = LambdaIntrospection.receiverClassOf(accessor);
        if (owner == mapper.sourceClass()) names.add(propertyOf(accessor, owner));
      }
    }
    return names;
  }

  /**
   * The refusals of the properties a new object {@code chain} made would get nowhere, which it
   * makes where another updater names it for a nested object: read from its plan, or from its words
   * again where code was generated for it.
   */
  private static List<String> incomplete(final ApplyChain<?, ?> chain) {
    final var built = chain.built();
    final var plan =
      built.plan() != null ? built.plan() : plan(built.name(), chain.sourceClass(), chain.targetClass(), chain.words());
    return plan.rules().incomplete();
  }

  /**
   * {@code word} as the {@code each} it is: itself, or a {@code from(step, UPDATER)} changing each
   * element, which writes its held property as an {@code each} of the sent property's name does.
   */
  private static ChainWord.EachEdit eachOf(final ChainWord word) {
    return switch (word instanceof ChainWord.Once once ? once.word() : word) {
      case ChainWord.EachEdit each -> each;
      case ChainWord.Updating updating -> new ChainWord.EachEdit(updating.target(), updating.updater());
      default -> throw new IllegalStateException("an each step of a word that is no each: " + word);
    };
  }

  /** How a message names {@code mapper}: the field holding it, or its type. */
  private static String nameOfMapper(final Updater<?, ?> mapper) {
    return ((ApplyChain<?, ?>) mapper).built().name();
  }

  /**
   * Whether {@code updating}, a {@code from(step, UPDATER)}, changes each element its step gives
   * rather than one nested object, by the one rule both paths ask.
   */
  static boolean updatesElements(final ChainWord.Updating updating, final Class<?> sent, final Class<?> held) {
    if (updating.updater() == null || LambdaIntrospection.isLambda(updating.step())) return false;
    final var read = read(updating.step(), sent);
    if (read == null) return false;
    Type holds = null;
    final var written = propertyOf(updating.target(), held);
    for (final var each : PROPS.properties(held)) if (each.name().equals(written)) holds = each.member();
    for (final var each : PROPS.properties(sent)) {
      if (each.name().equals(read)) return RULES.updatesElements(
        each.member(),
        holds,
        updating.updater().sourceClass()
      );
    }
    return false;
  }

  /** The sent property {@code step}, a first step, reads, or null where it reads none. */
  private static String read(final Accessor<?, ?> step, final Class<?> sent) {
    if (!LambdaIntrospection.takesReceiver(step)) return null;
    final var property = propertyOf(step, sent);
    for (final var each : PROPS.properties(sent)) if (each.name().equals(property)) return property;
    return null;
  }

  /** The property {@code accessor} names on {@code owner}. */
  static String propertyOf(final Accessor<?, ?> accessor, final Class<?> owner) {
    final var method = LambdaIntrospection.methodNameOf(accessor);
    return owner.isRecord() ? method : PropertyNames.property(method);
  }

  /** The getter a message names {@code property} of {@code owner} by. */
  static String getter(final Class<?> owner, final String property) {
    if (owner.isRecord()) return property;
    final var cap = Character.toUpperCase(property.charAt(0)) + property.substring(1);
    for (final var method : owner.getMethods()) {
      if (method.getParameterCount() == 0 && method.getName().equals("is" + cap)) return method.getName();
    }
    return "get" + cap;
  }

  // ---------------------------------------------------------------- running

  /**
   * The code of {@code chain}, whose plan {@code built} holds, bound to {@code services} where it
   * is a bound copy: the mappers its words name bound to the same services.
   */
  static Applying of(final ApplyChain.Built built, final ApplyChain<?, ?> chain, final Map<Class<?>, Object> services) {
    final var plan = built.plan();
    return new Applying(plan, services, (Class<?>) plan.rules().sent(), (Class<?>) plan.rules().held());
  }

  private final Plan plan;
  private final Node root;
  private final Function<Object, Object> sentKey;
  private final Function<Object, Object> heldKey;

  private Applying(final Plan plan, final Map<Class<?>, Object> services, final Class<?> sent, final Class<?> held) {
    this.plan = plan;
    final var rules = plan.rules();
    this.root = new Nodes(plan, services).node(rules, held.getSimpleName(), sent.getSimpleName());
    final var zero = rules.zeroIsNone();
    final var readKey = rules.keyHeld() == null ? null : reader(sent, rules.keySent());
    // A sent key of another type is converted into the held key's, as map converts it.
    final var convertKey =
      rules.keyConverts() == null
        ? null
        : ChainValues.applying(rules.keyConverts(), propertyType(held, rules.keyHeld()), rules.keyHeld());
    final Function<Object, Object> readSent =
      readKey == null ? null : convertKey == null ? readKey : s -> convertKey.apply(readKey.apply(s));
    final var readHeld = rules.keyHeld() == null ? null : reader(held, rules.keyHeld());
    this.sentKey = readSent == null ? null : s -> Matching.named(readSent.apply(s), zero);
    this.heldKey = readHeld == null ? null : h -> Matching.named(readHeld.apply(h), zero);
  }

  @Override
  public String field() {
    return null;
  }

  @Override
  public List<String> words() {
    return List.of();
  }

  @Override
  public List<ServiceNeeds.Need> needs() {
    return plan.needs();
  }

  @Override
  public Object forward(final Object sent, final Object[] services) {
    if (sent == null) return null;
    return root.build(sent, new Writes());
  }

  @Override
  public void prepare(
    final Object held,
    final Object sent,
    final boolean update,
    final Object[] services,
    final Writes writes
  ) {
    // A change sent for another object answers alone: nothing below it is worked out.
    if (heldKey != null) {
      final Object key;
      try {
        key = sentKey.apply(sent);
      } catch (final RefusedValueException refused) {
        throw Changes.placed(refused, plan.rules().keySent());
      }
      final var holds = heldKey.apply(held);
      if (key != null && !key.equals(holds)) throw new RefusedValueException(
        plan.rules().keySent(),
        ApplyWording.keyDiffers(plan.rules().keySent())
      );
    }
    root.prepare(held, sent, update, writes);
  }

  @Override
  public boolean keyed() {
    return heldKey != null;
  }

  @Override
  public Object key(final Object sent) {
    return sentKey == null ? null : sentKey.apply(sent);
  }

  @Override
  public boolean nothing(final Object sent) {
    return root.nothing(sent, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  @Override
  public Object heldKey(final Object held) {
    return heldKey == null ? null : heldKey.apply(held);
  }

  /** One held property's write, at one pair. */
  private interface Op {
    /**
     * Works out the property's write from {@code sent}: reads it, asks the bean, runs the steps,
     * builds what is new and refuses, now, and adds the write itself to {@code writes}.
     */
    void prepare(Object held, Object sent, boolean update, Writes writes);

    /** Writes the property of {@code made}, a new object, from {@code sent}. */
    void build(Object made, Object sent, Writes writes);
  }

  /** The writes of one pair, and how a new held object of it is built. */
  private static final class Node {

    private List<Op> ops = List.of();
    // The place a refusal of each op names where it names none: the property it reads, else writes.
    private List<String> places = List.of();
    // The properties of the class sent, in the order a record declares them, which orders the
    // values refused; none for a bean, whose properties keep the order they are worked out in.
    private List<String> declared = List.of();
    private Supplier<Object> make;
    private String held;
    private List<Function<Object, Object>> sentReads = List.of();
    private List<Node> sentNodes = List.of();
    private List<ApplyChain<?, ?>> sentUpdaters = List.of();

    /**
     * Whether {@code sent} sends nothing: each of its properties null, or an object of a pair this
     * node reaches, or that an updater a word names changes, that sends nothing itself, at every
     * depth. An object met again is something.
     */
    @SuppressWarnings("unchecked")
    boolean nothing(final Object sent, final Set<Object> seen) {
      if (!seen.add(sent)) return false;
      for (var i = 0; i < sentReads.size(); i++) {
        final var value = sentReads.get(i).apply(sent);
        if (value == null) continue;
        final var node = sentNodes.get(i);
        final var updater = (ApplyChain<Object, Object>) sentUpdaters.get(i);
        if (node != null ? !node.nothing(value, seen) : updater == null || !updater.code().nothing(value)) return false;
      }
      return true;
    }

    /**
     * Works out every write of this pair, each property after a refused one too, so every bean is
     * asked; then throws every value refused together, in the order of the properties.
     */
    void prepare(final Object held, final Object sent, final boolean update, final Writes writes) {
      final var refused = Changes.refusals();
      for (var i = 0; i < ops.size(); i++) {
        try {
          ops.get(i).prepare(held, sent, update, writes);
        } catch (final RefusedValueException one) {
          refused.add(Changes.placed(one, places.get(i)));
        } catch (final RuntimeException failure) {
          throw Changes.failed(refused, failure);
        }
      }
      Changes.refuse(refused, declared);
    }

    /** A new object of this pair, every property given, or every value refused together. */
    Object build(final Object sent, final Writes writes) {
      if (make == null) throw new IllegalStateException(
        held + " has no constructor taking nothing, so no change builds one"
      );
      final var made = make.get();
      final var refused = Changes.refusals();
      for (var i = 0; i < ops.size(); i++) {
        try {
          ops.get(i).build(made, sent, writes);
        } catch (final RefusedValueException one) {
          refused.add(Changes.placed(one, places.get(i)));
        } catch (final RuntimeException failure) {
          throw Changes.failed(refused, failure);
        }
      }
      Changes.refuse(refused, declared);
      return made;
    }
  }

  /**
   * The nodes of one mapper, one per pair of nested objects, made the first time a pair is met, so
   * a recursive type reaches the node it is being made in.
   */
  private static final class Nodes {

    private final Plan plan;
    private final Map<Class<?>, Object> services;
    private final Map<String, Node> made = new HashMap<>();

    Nodes(final Plan plan, final Map<Class<?>, Object> services) {
      this.plan = plan;
      this.services = services;
    }

    /** The node of the mapper's own pair. */
    Node node(final ApplyRules.Plan<Type> rules, final String heldPath, final String sentPath) {
      return fill(new Node(), rules, heldPath, sentPath, true);
    }

    /**
     * {@code node} filled with the writes of {@code rules}' pair, {@code element} where it is the
     * mapper's own pair, whose new objects are elements a change makes, and complete.
     */
    private Node fill(
      final Node node,
      final ApplyRules.Plan<Type> rules,
      final String heldPath,
      final String sentPath,
      final boolean element
    ) {
      final var sent = (Class<?>) PROPS.erasure(rules.sent());
      final var held = (Class<?>) PROPS.erasure(rules.held());
      node.make = Beans.noArgConstructor(held);
      node.held = held.getSimpleName();
      final var ops = new ArrayList<Op>();
      final var places = new ArrayList<String>();
      final var nestedBySent = new HashMap<String, Node>();
      final var updatersBySent = new HashMap<String, ApplyChain<?, ?>>();
      for (final var step : rules.steps()) {
        final var path = heldPath + "." + step.property();
        final var seen = step instanceof ApplyRules.Defaulted<Type> defaulted ? defaulted.step() : step;
        if (seen instanceof ApplyRules.Nested<Type> nested) nestedBySent.put(
          nested.sent(),
          pairNode(nested.pair(), rules, path, sentPath + "." + nested.sent())
        );
        if (
          seen instanceof ApplyRules.Worded<Type> worded &&
          plan.words().get(worded.word()) instanceof ChainWord.Updating updating
        ) {
          final var reads = read(updating.step(), sent);
          if (reads != null) updatersBySent.put(reads, (ApplyChain<?, ?>) updating.updater());
        }
        ops.add(op(step, rules, sent, held, path, sentPath, element));
        places.add(placeOf(step, sent));
      }
      node.ops = List.copyOf(ops);
      // A fromService has no place, so a place may be null, which List.copyOf refuses.
      node.places = Collections.unmodifiableList(places);
      node.declared = declaredOrder(sent);
      final var reads = new ArrayList<Function<Object, Object>>();
      final var nodes = new ArrayList<Node>();
      final var updaters = new ArrayList<ApplyChain<?, ?>>();
      for (final var property : PROPS.properties(sent)) {
        reads.add(reader(sent, property.name()));
        nodes.add(nestedBySent.get(property.name()));
        updaters.add(updatersBySent.get(property.name()));
      }
      node.sentReads = List.copyOf(reads);
      node.sentNodes = Collections.unmodifiableList(nodes);
      node.sentUpdaters = Collections.unmodifiableList(updaters);
      return node;
    }

    /** The write of {@code step}, of held property {@code path} of {@code rules}' pair. */
    private Op op(
      final ApplyRules.Step<Type> step,
      final ApplyRules.Plan<Type> rules,
      final Class<?> sent,
      final Class<?> held,
      final String path,
      final String sentPath,
      final boolean element
    ) {
      return switch (step) {
        case ApplyRules.Copy<Type> copy -> copy(sent, held, copy, path, sentPath + "." + copy.sent(), element);
        case ApplyRules.Nested<Type> nested -> nested(
          sent,
          held,
          nested,
          pairNode(nested.pair(), rules, path, sentPath + "." + nested.sent()),
          sentPath + "." + nested.sent()
        );
        case ApplyRules.Values<Type> values -> values(
          plan.name(),
          sent,
          held,
          values,
          path,
          sentPath + "." + values.sent()
        );
        case ApplyRules.Entries<Type> entries -> entries(
          plan.name(),
          sent,
          held,
          entries,
          pairNode(entries.pair(), rules, path, sentPath + "." + entries.sent()),
          path,
          sentPath + "." + entries.sent()
        );
        case ApplyRules.Refer<Type> refer -> refer(sent, held, refer, services, sentPath + "." + refer.sent());
        case ApplyRules.Worded<Type> worded -> worded(
          plan.name(),
          sent,
          held,
          worded,
          plan.words().get(worded.word()),
          services,
          path,
          element
        );
        case ApplyRules.Defaulted<Type> defaulted -> defaulted(
          sent,
          defaulted,
          op(defaulted.step(), rules, sent, held, path, sentPath, element),
          op(defaulted.otherwise(), rules, sent, held, path, sentPath, element)
        );
        case ApplyRules.Each<Type> each -> each(
          plan.name(),
          sent,
          held,
          each,
          eachOf(plan.words().get(each.word())),
          plan.words().get(each.word()),
          path,
          sentPath + "." + each.sent(),
          services
        );
        case ApplyRules.EachValue<Type> each -> eachValue(
          plan.name(),
          sent,
          held,
          each,
          eachOf(plan.words().get(each.word())),
          path,
          sentPath + "." + each.sent(),
          services
        );
      };
    }

    /**
     * The place a refusal of {@code step} names where it names none: the sent property it reads,
     * else the held property it writes. A {@code fromService} reads no property: what its service
     * refuses with no field is the whole object, which the levels around name, so it has none.
     */
    private String placeOf(final ApplyRules.Step<Type> step, final Class<?> sent) {
      return switch (step) {
        case ApplyRules.Copy<Type> copy -> copy.sent();
        case ApplyRules.Nested<Type> nested -> nested.sent();
        case ApplyRules.Values<Type> values -> values.sent();
        case ApplyRules.Entries<Type> entries -> entries.sent();
        case ApplyRules.Refer<Type> refer -> refer.sent();
        case ApplyRules.Each<Type> each -> each.sent();
        case ApplyRules.EachValue<Type> each -> each.sent();
        case ApplyRules.Defaulted<Type> defaulted -> defaulted.sent();
        case ApplyRules.Worded<Type> worded -> {
          final var word = plan.words().get(worded.word());
          final var read = switch (word instanceof ChainWord.Once once ? once.word() : word) {
            case ChainWord.FromSource from -> read(from.steps().getFirst(), sent);
            case ChainWord.Through through -> read(through.step(), sent);
            case ChainWord.Updating updating -> read(updating.step(), sent);
            default -> null;
          };
          yield read != null || isService(word) ? read : worded.property();
        }
      };
    }

    /** Whether {@code word}, after any {@code setOnce}, is a {@code fromService}. */
    private static boolean isService(final ChainWord word) {
      return (word instanceof ChainWord.Once once ? once.word() : word) instanceof ChainWord.Using;
    }

    /** The node of {@code pair}, made now where no node of it is made or being made. */
    private Node pairNode(
      final String pair,
      final ApplyRules.Plan<Type> rules,
      final String heldPath,
      final String sentPath
    ) {
      final var known = made.get(pair);
      if (known != null) return known;
      final var node = new Node();
      made.put(pair, node);
      // A pair's refusals name its own classes and properties; the property reaching it prefixes
      // the
      // field a refused value names, so the field is that of the value sent at every depth.
      final var plan = rules.pairs().get(pair);
      return fill(
        node,
        plan,
        ((Class<?>) PROPS.erasure(plan.held())).getSimpleName(),
        ((Class<?>) PROPS.erasure(plan.sent())).getSimpleName(),
        false
      );
    }
  }

  private static Op copy(
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Copy<Type> copy,
    final String path,
    final String sentPath,
    final boolean element
  ) {
    final var read = reader(sent, copy.sent());
    final var write = Beans.capturedWriter(held, copy.property());
    final var holds = Beans.capturedReader(held, copy.property());
    final var type = ((Class<?>) PROPS.erasure(copy.type())).getSimpleName();
    final var applying =
      copy.converts() == null ? null : ChainValues.applying(copy.converts(), copy.type(), copy.property());
    final Function<Object, Object> convert =
      applying != null
        ? copy.primitive()
          ? v -> Changes.needed(applying.apply(v), field(sentPath), CheckWording.missing())
          : applying
        : copy.widen() == null
          ? v -> v
          : v -> widened((Number) v, copy.widen());
    // A null converted is the empty value of the held type: an empty Optional where it holds one.
    final var empty = copy.converts() == null ? null : MapChain.emptyOf(copy.type());
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        if (copy.key()) return;
        final var value = read.apply(s);
        if (value == null) {
          if (update) return;
          if (copy.primitive()) throw new RefusedValueException(field(sentPath), CheckWording.missing());
        }
        final var converted = value == null ? empty : convert.apply(value);
        writes.set(() -> holds.apply(h), v -> write.accept(h, v), converted);
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        final var value = read.apply(s);
        if (value == null && copy.primitive()) {
          // A new element is complete: a null sent for a primitive is refused, its key aside.
          if (element && !copy.key()) throw new RefusedValueException(field(sentPath), CheckWording.missing());
          return;
        }
        write.accept(made, value == null ? empty : convert.apply(value));
      }
    };
  }

  /**
   * {@code value} widened into the boxed number named {@code into}, as map(...).to(...) widens it.
   */
  private static Object widened(final Number value, final String into) {
    return switch (into) {
      case "Short" -> value.shortValue();
      case "Integer" -> value.intValue();
      case "Long" -> value.longValue();
      case "Float" -> value.floatValue();
      case "Double" -> value.doubleValue();
      default -> throw new IllegalStateException("no number widens into " + into);
    };
  }

  private static Op nested(
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Nested<Type> nested,
    final Node node,
    final String sentPath
  ) {
    final var read = reader(sent, nested.sent());
    final var holds = Beans.capturedReader(held, nested.property());
    final var write = Beans.capturedWriter(held, nested.property());
    final var field = field(sentPath);
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        final var value = read.apply(s);
        if (value == null) {
          if (!update) writes.set(() -> holds.apply(h), v -> write.accept(h, v), null);
          return;
        }
        writes.enter(value, field);
        try {
          final var at = holds.apply(h);
          if (at != null) {
            node.prepare(at, value, update, writes);
            // A getter giving a new object each time took the change into a copy: write it back.
            if (holds.apply(h) != at) writes.set(() -> holds.apply(h), v -> write.accept(h, v), at);
          } else if (!update || !node.nothing(value, Collections.newSetFromMap(new IdentityHashMap<>()))) {
            // An update sending an object of nulls only where none is held builds none.
            final var built = node.build(value, writes);
            writes.set(() -> holds.apply(h), v -> write.accept(h, v), built);
          }
        } catch (final RefusedValueException refused) {
          throw Changes.under(refused, nested.sent());
        } finally {
          writes.leave(value);
        }
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        final var value = read.apply(s);
        if (value == null) {
          write.accept(made, null);
          return;
        }
        writes.enter(value, field);
        try {
          write.accept(made, node.build(value, writes));
        } catch (final RefusedValueException refused) {
          throw Changes.under(refused, nested.sent());
        } finally {
          writes.leave(value);
        }
      }
    };
  }

  private static Op values(
    final String name,
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Values<Type> values,
    final String path,
    final String sentPath
  ) {
    final var reads = reader(sent, values.sent());
    // A container of values of other types is converted first, its values included, as map does.
    final var convert =
      values.converts() == null ? null : ChainValues.applying(values.converts(), values.type(), values.property());
    final Function<Object, Object> read = convert == null ? reads : s -> convert.apply(reads.apply(s));
    final var holds = Beans.capturedReader(held, values.property());
    final var write = Beans.capturedWriter(held, values.property());
    final var declared = (Class<?>) PROPS.erasure(values.type());
    final var setter = setterOf(values.property());
    final var field = field(sentPath);
    // A class that puts a rule in its adder or remover has its values change through them.
    final var members = Beans.collectionMembers(held, values.property());
    final var adder = members.adder();
    final var remover = members.remover();
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        Changes.values(
          h,
          holds,
          write,
          adder,
          remover,
          read.apply(s),
          update,
          declared,
          name,
          path,
          setter,
          field,
          writes
        );
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        Changes.valuesBuilt(made, holds, write, adder, read.apply(s), declared, name, path, setter, field);
      }
    };
  }

  @SuppressWarnings("unchecked")
  private static Op entries(
    final String name,
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Entries<Type> entries,
    final Node node,
    final String path,
    final String sentPath
  ) {
    final var read = reader(sent, entries.sent());
    final var holds = (Function<Object, Map<Object, Object>>) (Function<?, ?>) Beans.capturedReader(
      held,
      entries.property()
    );
    final var write = Beans.capturedWriter(held, entries.property());
    final var declared = (Class<?>) PROPS.erasure(entries.type());
    final var setter = setterOf(entries.property());
    final var field = field(sentPath);
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        Changes.entries(
          h,
          holds,
          write,
          (Map<Object, Object>) read.apply(s),
          update,
          declared,
          (at, value, into) -> node.prepare(at, value, update, into),
          value ->
            update && node.nothing(value, Collections.newSetFromMap(new IdentityHashMap<>()))
              ? null
              : node.build(value, writes),
          name,
          path,
          setter,
          field,
          writes
        );
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        Changes.entriesBuilt(
          made,
          holds,
          write,
          (Map<Object, Object>) read.apply(s),
          declared,
          value -> node.build(value, writes),
          name,
          path,
          setter,
          field
        );
      }
    };
  }

  /**
   * The write of an {@code each} over a map of objects: the object held under a key sent is changed
   * by the updater the word names, and one under a new key made by it, as a map of objects of one
   * name is written by its pair.
   */
  @SuppressWarnings("unchecked")
  private static Op eachValue(
    final String name,
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.EachValue<Type> each,
    final ChainWord.EachEdit word,
    final String path,
    final String sentPath,
    final Map<Class<?>, Object> services
  ) {
    final var read = reader(sent, each.sent());
    final var holds = (Function<Object, Map<Object, Object>>) (Function<?, ?>) Beans.capturedReader(
      held,
      each.property()
    );
    final var write = Beans.capturedWriter(held, each.property());
    final var declared = (Class<?>) PROPS.erasure(each.type());
    final var setter = setterOf(each.property());
    final var field = field(sentPath);
    final var chain = (ApplyChain<Object, Object>) (services == null
      ? word.mapper()
      : ServiceNeeds.bindFrom(word.mapper(), ServiceNeeds.of(word.mapper()), services));
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        Changes.entries(
          h,
          holds,
          write,
          (Map<Object, Object>) read.apply(s),
          update,
          declared,
          (at, value, into) -> chain.code().prepare(at, value, update, chain.values(), into),
          value -> update && chain.code().nothing(value) ? null : chain.make(value),
          name,
          path,
          setter,
          field,
          writes
        );
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        Changes.entriesBuilt(
          made,
          holds,
          write,
          (Map<Object, Object>) read.apply(s),
          declared,
          chain::make,
          name,
          path,
          setter,
          field
        );
      }
    };
  }

  private static String setterOf(final String property) {
    return "set" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
  }

  private static Op refer(
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Refer<Type> refer,
    final Map<Class<?>, Object> services,
    final String sentPath
  ) {
    final var read = reader(sent, refer.sent());
    final var write = Beans.capturedWriter(held, refer.property());
    final var holds = Beans.capturedReader(held, refer.property());
    final var reference = ContainerCopy.reference(held, refer.property());
    final var carried =
      refer.carried() == null
        ? null
        : reader(
            (Class<?>) PROPS.erasure(
              PROPS.properties(sent)
                .stream()
                .filter(p -> p.name().equals(refer.sent()))
                .findFirst()
                .orElseThrow()
                .member()
            ),
            refer.carried()
          );
    final Supplier<Object> resolver = () -> services == null ? null : services.get(reference.resolver());
    final var carriedField = refer.carried() == null ? null : field(sentPath) + "." + refer.carried();
    return new Op() {
      /** The identifier {@code value} names: itself, or the one it carries, refused where none. */
      private Object identifier(final Object value) {
        if (value == null || carried == null) return value;
        return ContainerCopy.carried(value, carried.apply(value), reference.entity(), carriedField);
      }

      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        final var value = read.apply(s);
        if (update && value == null) return;
        final var identifier = identifier(value);
        ContainerCopy.requireReference(resolver.get(), reference.entity(), identifier, field(sentPath));
        final var made = ContainerCopy.referenceTo(resolver.get(), reference.entity(), identifier);
        writes.set(() -> holds.apply(h), v -> write.accept(h, v), made);
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        final var identifier = identifier(read.apply(s));
        // A new object's reference is checked as a map's is: with the references of the call where
        // they are checked together, else at once, and refused naming the property it was sent as.
        write.accept(
          made,
          ContainerCopy.located(
            identifier,
            id -> ContainerCopy.resolve(resolver.get(), reference.entity(), id),
            field(sentPath)
          )
        );
      }
    };
  }

  /**
   * The write of a renamed property with an {@code orElse}: {@code changed} where the sent property
   * gives a value, {@code otherwise}, the word giving the default, where it gives none.
   */
  private static Op defaulted(
    final Class<?> sent,
    final ApplyRules.Defaulted<Type> defaulted,
    final Op changed,
    final Op otherwise
  ) {
    final var read = reader(sent, defaulted.sent());
    return new Op() {
      @Override
      public void prepare(final Object held, final Object sentValue, final boolean update, final Writes writes) {
        (read.apply(sentValue) == null ? otherwise : changed).prepare(held, sentValue, update, writes);
      }

      @Override
      public void build(final Object made, final Object sentValue, final Writes writes) {
        (read.apply(sentValue) == null ? otherwise : changed).build(made, sentValue, writes);
      }
    };
  }

  /**
   * The write of a word. Each reads a first value, {@code first} of what was sent, or the bean's
   * answer, or the value given, then makes {@code then} of it. A word reading a property of what
   * was sent ({@code sent}) writes on an update only where that property gives a value and so does
   * the rest; a {@code fromService} and a {@code to} write on every change. An update never writes
   * a null, whoever gives it: the held value stays, and an {@code orElse} gives the value written.
   * A replace and a new element refuse a null for a primitive they must write, which another new
   * object leaves at its default, and a word writing the key a {@code matching} names, or after
   * {@code setOnce}, writes a new object alone.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Op worded(
    final String name,
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Worded<Type> worded,
    final ChainWord word,
    final Map<Class<?>, Object> services,
    final String path,
    final boolean element
  ) {
    final var write = Beans.capturedWriter(held, worded.property());
    final var holds = Beans.capturedReader(held, worded.property());
    final var primitive = PROPS.isPrimitive(worded.type());
    final var type = ((Class<?>) PROPS.erasure(worded.type())).getSimpleName();
    return switch (word instanceof ChainWord.Once once ? once.word() : word) {
      case ChainWord.FromSource from -> {
        final var reads = read(from.steps().getFirst(), sent);
        final var first = (Function<Object, Object>) from.steps().getFirst();
        // A step after the sent property that cannot read what was sent refuses the change, named
        // by the property it reads. A lambda was refused when the updater was declared.
        final var rest = new ChainWord.Steps(
          from.steps().subList(1, from.steps().size()),
          fallback(from.orElse())
        ).refusing(
          k -> CheckPlaces.stepsRead(from.steps(), k + 1, sent, worded.property()),
          (Class<?>) PROPS.erasure(worded.type())
        );
        yield written(
          worded,
          write,
          holds,
          first,
          rest,
          true,
          primitive,
          () -> new RefusedValueException(reads == null ? worded.property() : reads, CheckWording.missing()),
          () ->
            new RefusedValueException(
              reads == null ? worded.property() : reads,
              ApplyWording.onlyNew(worded.property())
            ),
          element
        );
      }
      case ChainWord.Through through -> {
        final var step = (Function<Object, Object>) (Function) through.step();
        final var convert = (Mapper<Object, Object>) (services == null
          ? through.mapper()
          : ServiceNeeds.bindFrom(through.mapper(), ServiceNeeds.of(through.mapper()), services));
        final var fallback = fallback(through.orElse());
        final var reads = read(through.step(), sent);
        yield written(
          worded,
          write,
          holds,
          step,
          v -> {
            final var converted = v == null ? null : convert.map(v);
            return converted != null || fallback == null ? converted : fallback.get();
          },
          true,
          primitive,
          () -> new RefusedValueException(reads == null ? worded.property() : reads, CheckWording.missing()),
          null,
          element
        );
      }
      case ChainWord.Updating updating -> updating(sent, held, worded, updating, services);
      case ChainWord.Using using -> {
        final var serviceOf = LambdaIntrospection.serviceOf(using.method());
        final var service = serviceOf.service();
        final var fallback = fallback(using.orElse());
        final Function<Object, Object> call = using.supplier()
          ? s -> ((Function<Object, Object>) using.method()).apply(services.get(service))
          : s -> ((BiFunction<Object, Object, Object>) using.method()).apply(services.get(service), s);
        yield written(
          worded,
          write,
          holds,
          call,
          v -> v != null || fallback == null ? v : fallback.get(),
          false,
          primitive,
          () -> new IllegalStateException(ApplyWording.nullFromBean(name, serviceOf.name(), path, type)),
          null,
          element
        );
      }
      // to(null) writes the empty value: null, a primitive's default or an empty optional.
      case ChainWord.Fixed fixed when fixed.value() == null -> {
        final var empty = MapChain.emptyOf(worded.type());
        yield written(worded, write, holds, s -> empty, v -> v, false, primitive, null, null, element);
      }
      case ChainWord.Fixed fixed -> written(
        worded,
        write,
        holds,
        s -> fixed.value(),
        v -> v,
        false,
        primitive,
        null,
        null,
        element
      );
      default -> throw new IllegalStateException("not a set word: " + word);
    };
  }

  /**
   * The write of a {@code set(...).from(step, UPDATER)}: where the step gives null, an update
   * writes nothing and a replace writes the {@code orElse}, else null; otherwise the nested object
   * held takes the updater's change, or one it makes complete is written where none is held. A new
   * object of the owner is given one the updater makes. A refusal names the field sent.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static Op updating(
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Worded<Type> worded,
    final ChainWord.Updating word,
    final Map<Class<?>, Object> services
  ) {
    final var write = Beans.capturedWriter(held, worded.property());
    final var holds = Beans.capturedReader(held, worded.property());
    final var step = (Function<Object, Object>) (Function) word.step();
    final var chain = (ApplyChain<Object, Object>) (services == null
      ? word.updater()
      : ServiceNeeds.bindFrom(word.updater(), ServiceNeeds.of(word.updater()), services));
    final var fallback = fallback(word.orElse());
    final var reads = read(word.step(), sent);
    final var under = reads == null ? worded.property() : reads;
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        // A setOnce writes the property when the owner is made, never into a held one.
        if (worded.once()) return;
        final var value = step.apply(s);
        if (value == null) {
          if (!update) writes.set(
            () -> holds.apply(h),
            v -> write.accept(h, v),
            fallback == null ? null : fallback.get()
          );
          return;
        }
        writes.enter(value, under);
        try {
          final var at = holds.apply(h);
          if (at != null) {
            chain.code().prepare(at, value, update, chain.values(), writes);
            // A getter giving a new object each time took the change into a copy: write it back.
            if (holds.apply(h) != at) writes.set(() -> holds.apply(h), v -> write.accept(h, v), at);
          } else if (!update || !chain.code().nothing(value)) {
            // An update sending an object of nulls only where none is held makes none.
            final var made = chain.make(value);
            writes.set(() -> holds.apply(h), v -> write.accept(h, v), made);
          }
        } catch (final RefusedValueException refused) {
          throw Changes.under(refused, under);
        } finally {
          writes.leave(value);
        }
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        final var value = step.apply(s);
        if (value == null) {
          if (fallback != null) write.accept(made, fallback.get());
          return;
        }
        writes.enter(value, under);
        try {
          write.accept(made, chain.make(value));
        } catch (final RefusedValueException refused) {
          throw Changes.under(refused, under);
        } finally {
          writes.leave(value);
        }
      }
    };
  }

  private static Supplier<?> fallback(final ChainWord.Default given) {
    return given == null ? null : given.fallback();
  }

  /**
   * The write of a word, as {@link #worded} says, {@code refused} the refusal of a null on replace.
   */
  private static Op written(
    final ApplyRules.Worded<Type> worded,
    final BiConsumer<Object, Object> write,
    final Function<Object, Object> holds,
    final Function<Object, Object> read,
    final Function<Object, Object> then,
    final boolean sent,
    final boolean primitive,
    final Supplier<? extends RuntimeException> refused,
    final Supplier<? extends RuntimeException> onlyNew,
    final boolean element
  ) {
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        if (worded.key()) return;
        // A setOnce writes a property when the element is made. Sent again for a held one, the
        // same value is fine and another is refused, before anything is written.
        if (worded.once()) {
          if (onlyNew == null) return;
          final var first = read.apply(s);
          if (first == null) return;
          if (!Changes.same(then.apply(first), holds.apply(h))) throw onlyNew.get();
          return;
        }
        final var first = read.apply(s);
        if (update && sent && first == null) return;
        final var value = then.apply(first);
        if (value == null) {
          // An update never writes a null: a null is not sent, whoever gives it.
          if (update) return;
          if (primitive) throw refused.get();
        }
        writes.set(() -> holds.apply(h), v -> write.accept(h, v), value);
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        final var value = then.apply(read.apply(s));
        if (value == null && primitive) {
          // A new element is complete: a null for a primitive is refused, its key aside.
          if (element && !worded.key() && refused != null) throw refused.get();
          return;
        }
        write.accept(made, value);
      }
    };
  }

  /**
   * Whether {@code update} refuses whatever {@code step} sends: an {@code each} over a collection,
   * its elements changed through {@code element}, an updater with no key to find a held element by.
   * A map finds each element by its key, and a single nested object needs none, so neither refuses.
   * {@code explain()} asks the same, so what it says of the step is what {@code update} does.
   */
  static boolean updateRefuses(final ApplyRules.Step<Type> step, final Object element) {
    return step instanceof ApplyRules.Each<Type> && element instanceof ApplyChain<?, ?> chain && !chain.code().keyed();
  }

  @SuppressWarnings("unchecked")
  private static Op each(
    final String name,
    final Class<?> sent,
    final Class<?> held,
    final ApplyRules.Each<Type> each,
    final ChainWord.EachEdit word,
    final ChainWord asWritten,
    final String path,
    final String sentPath,
    final Map<Class<?>, Object> services
  ) {
    final var read = reader(sent, each.sent());
    final var holds = (Function<Object, Collection<Object>>) (Function<?, ?>) Beans.capturedReader(
      held,
      each.property()
    );
    final var write = Beans.capturedWriter(held, each.property());
    final var members = Beans.collectionMembers(held, each.property());
    final var chain = (ApplyChain<Object, Object>) (services == null
      ? word.mapper()
      : ServiceNeeds.bindFrom(word.mapper(), ServiceNeeds.of(word.mapper()), services));
    final var mapperName = nameOfMapper(word.mapper());
    final var accessor = held.getSimpleName() + "::" + ApplyChain.nameOf(word.target());
    // The word as written: an each, or a from(step, UPDATER) changing each element.
    final var written =
      (asWritten instanceof ChainWord.Once once ? once.word() : asWritten) instanceof ChainWord.Updating updating
        ? "set(" +
          accessor +
          ").from(" +
          sent.getSimpleName() +
          "::" +
          ApplyChain.nameOf(updating.step()) +
          ", " +
          mapperName +
          ")"
        : "each(" + accessor + ", " + mapperName + ")";
    final var elementClass = word.mapper().targetClass();
    final var sentElement = word.mapper().sourceClass().getSimpleName();
    final var backReference = each.backReference();
    final var pointBack = backReference == null ? null : Beans.capturedWriter(elementClass, backReference);
    // A getter only tells whether an element taken out still points at this owner.
    final var pointsAt =
      backReference == null || !Beans.hasProperty(elementClass, backReference)
        ? null
        : Beans.capturedReader(elementClass, backReference);
    final var declared = (Class<?>) PROPS.erasure(
      PROPS.properties(held)
        .stream()
        .filter(p -> p.name().equals(each.property()))
        .findFirst()
        .orElseThrow()
        .member()
    );
    final Matching.Key<Object, Object> key = !updateRefuses(each, chain)
      ? Matching.key(
          name,
          path,
          sentPath,
          sentElement,
          elementClass.getSimpleName(),
          keyName(chain, false),
          keyName(chain, true),
          h -> chain.code().heldKey(h),
          s -> chain.code().key(s),
          false
        )
      : Matching.unkeyed(
          name,
          path,
          sentPath,
          sentElement,
          elementClass.getSimpleName(),
          written,
          mapperName,
          RULES.matchingLine(elementClass)
        );
    final var setter = setterOf(each.property());
    final var adder = members.adder();
    final var remover = members.remover();
    return new Op() {
      @Override
      public void prepare(final Object h, final Object s, final boolean update, final Writes writes) {
        final var sending = (Collection<Object>) read.apply(s);
        // On update, a null or empty collection is not sent: it is left as it is and its getter not
        // called.
        if (update && (sending == null || sending.isEmpty())) return;
        final var heldElements = holds.apply(h);
        final var matched = update
          ? key.update(heldElements, sending, chain.code())
          : key.replace(heldElements, sending);
        matched.prepare(
          (heldElement, sentElement, into) ->
            chain.code().prepare(heldElement, sentElement, update, chain.values(), into),
          writes
        );
        final var made = matched.build(chain::make);
        Changes.elements(
          h,
          holds,
          write,
          adder,
          remover,
          pointBack,
          pointsAt,
          matched,
          made,
          declared,
          each.property(),
          name,
          path,
          setter,
          writes
        );
      }

      @Override
      public void build(final Object made, final Object s, final Writes writes) {
        final var sending = (Collection<Object>) read.apply(s);
        if (sending == null) return;
        final var built = key.all(sending).build(chain::make);
        Changes.elementsBuilt(
          made,
          holds,
          write,
          adder,
          pointBack,
          built,
          declared,
          each.property(),
          name,
          path,
          setter
        );
      }
    };
  }

  /**
   * The name of the key {@code chain} matches by, its held side or, where {@code sent}, its sent
   * side.
   */
  private static String keyName(final ApplyChain<?, ?> chain, final boolean sent) {
    for (final var word : chain.words()) {
      if (!(word instanceof ChainWord.Matching matching)) continue;
      if (sent && matching.sent() != null) return propertyOf(matching.sent(), chain.sourceClass());
      return propertyOf(matching.held(), chain.targetClass());
    }
    return "key";
  }

  /** The field a refused value names for {@code sentPath}, the path less the sent class's name. */
  private static String field(final String sentPath) {
    final var dot = sentPath.indexOf('.');
    return dot < 0 ? sentPath : sentPath.substring(dot + 1);
  }

  /**
   * The components of {@code sent} in the order it declares them where it is a record, else none.
   */
  private static List<String> declaredOrder(final Class<?> sent) {
    if (!sent.isRecord()) return List.of();
    final var names = new ArrayList<String>();
    for (final var component : sent.getRecordComponents()) names.add(component.getName());
    return List.copyOf(names);
  }

  /** The full type of {@code property} of {@code owner}. */
  private static Type propertyType(final Class<?> owner, final String property) {
    for (final var each : PROPS.properties(owner)) if (each.name().equals(property)) return each.member();
    throw new IllegalStateException(owner.getSimpleName() + " has no property " + property);
  }

  /** A reader of {@code property} of {@code owner}, a record or a bean. */
  static Function<Object, Object> reader(final Class<?> owner, final String property) {
    if (owner.isRecord()) return value -> value == null ? null : Records.read(value, property);
    return Beans.capturedReader(owner, property);
  }
}

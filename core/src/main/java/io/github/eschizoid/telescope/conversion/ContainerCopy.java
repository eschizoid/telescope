package io.github.eschizoid.telescope.conversion;

import io.github.eschizoid.telescope.internal.Beans;
import io.github.eschizoid.telescope.internal.pairing.Allocation;
import io.github.eschizoid.telescope.internal.pairing.ApplyWording;
import io.github.eschizoid.telescope.internal.pairing.CollectionLinks;
import io.github.eschizoid.telescope.internal.pairing.ContainerAllocation;
import io.github.eschizoid.telescope.internal.pairing.ContainerNotBuilt;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.ReflectionProps;
import io.github.eschizoid.telescope.internal.pairing.ValueRefused;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.Stack;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Vector;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The shallow copy a conversion makes of a container whose declared type is the same on both sides.
 * A chain's runtime mapper makes it for such a property, and the class the processor generates
 * calls it, so the two paths copy the same way.
 *
 * <p>The copy behaves like the source and never instantiates a class telescope does not know: a JDK
 * collection is copied into its own class, anything else into the nearest JDK class that keeps its
 * ordering, and failing that into the declared type's default. Unmodifiable inputs are returned as
 * they are. The elements, and a map's keys and values, are the source's own.
 *
 * <p>Every element a collection holds after a chain builds it points back at its owner, where its
 * {@link Links} name a back-reference and no adder sets it. The references a chain makes to other
 * entities are made and checked here too.
 *
 * <p>The copy and what a persistence module says of a property go through one {@link Policy}. The
 * standard policy is the behavior described above. A module that knows more about a container, such
 * as whether a persistence provider has loaded it, replaces the policy as a whole by registering
 * one implementation of {@link Policy} through {@link ServiceLoader}; every mapper and every
 * generated class then takes it.
 *
 * <p>Public so generated code in any package can call it; not meant to be called directly.
 */
public final class ContainerCopy {

  private ContainerCopy() {}

  /**
   * How containers are copied, and what a persistence module says of the properties a chain or an
   * updater writes. Every method has the standard behavior as its default, so an implementation
   * overrides only what it changes and can hand a copy back to {@link ContainerCopy#standardCopy}.
   *
   * <p>An implementation is registered through {@link ServiceLoader}: a {@code provides} clause in
   * a module, or a {@code META-INF/services} entry on the class path. At most one active policy may
   * be registered; it needs a public no-argument constructor, and is loaded once, the first time a
   * container is copied.
   */
  public interface Policy {
    /**
     * The copy of {@code source}, a container whose declared type is {@code declared} on both sides
     * of a conversion, or {@code source} itself to share it.
     *
     * @param source the container to copy, never null
     * @param declared the type the container is declared as on both sides
     * @return the container the converted value holds
     */
    default Object copy(final Object source, final Class<?> declared) {
      return standardCopy(source, declared);
    }

    /**
     * The property of each element of collection {@code property} of {@code owner} that points back
     * at the owner, as the owner's class declares it, or null where it declares none. A persistence
     * module answers with what {@code @OneToMany(mappedBy)} names. The standard behavior declares
     * none.
     *
     * @param owner the class holding the collection
     * @param property the name of the collection property
     * @return the element's property, or null
     */
    default String backReference(final Class<?> owner, final String property) {
      return null;
    }

    /**
     * Whether property {@code property} of {@code owner} holds a value its persistence mapping
     * generates, such as an identifier the database assigns or a version the provider increments. A
     * chain leaves such a property to the provider unless a word writes it. A persistence module
     * answers for an identifier with a generator and for a version. The standard behavior answers
     * false.
     *
     * @param owner the class holding the property
     * @param property the name of the property
     * @return whether it is generated
     */
    default boolean generated(final Class<?> owner, final String property) {
      return false;
    }

    /**
     * Whether property {@code property} of {@code owner} is the version its persistence provider
     * increments on every update, one of the properties {@link #generated} answers for. A chain
     * refuses a word that writes it. A persistence module answers for a version. The standard
     * behavior answers false.
     *
     * @param owner the class holding the property
     * @param property the name of the property
     * @return whether it is the version
     */
    default boolean version(final Class<?> owner, final String property) {
      return false;
    }

    /**
     * How property {@code property} of {@code owner} refers to another entity, where its
     * persistence mapping makes it a reference an edit resolves by the identifier its source sends
     * rather than an object it builds: a many-to-one, or a one-to-one that owns its association,
     * that cascades no persist. Null for every other property, which is the standard behavior.
     *
     * @param owner the class holding the property
     * @param property the name of the property
     * @return the reference, or null
     */
    default Reference reference(final Class<?> owner, final String property) {
      return null;
    }

    /**
     * Whether {@code resolver}, an instance of {@link Reference#resolver()} a mapper is bound to,
     * can make a reference to {@code entity}: whether the persistence unit it belongs to manages
     * that class. The standard behavior answers true.
     *
     * @param resolver the service a reference is made through
     * @param entity the class of an entity the mapper refers to
     * @return whether it can make the reference
     */
    default boolean manages(final Object resolver, final Class<?> entity) {
      return true;
    }

    /**
     * The entity of class {@code entity} whose identifier is {@code identifier}, made through
     * {@code resolver}, an instance of {@link Reference#resolver()}, without reading its state:
     * what a persistence provider hands out for a reference it has not loaded. The standard
     * behavior answers no reference, so it is never asked, and refuses.
     *
     * @param resolver the service a reference is made through
     * @param entity the class of the entity referred to
     * @param identifier its identifier, never null
     * @return the entity
     */
    default Object resolve(final Object resolver, final Class<?> entity, final Object identifier) {
      throw new IllegalStateException(
        "Nothing on the class path finds the " +
          entity.getSimpleName() +
          " an edit refers to by its id: add telescope-jpa"
      );
    }

    /**
     * The identifiers among those of {@code references} that name no entity of class {@code
     * entity}, asked through {@code resolver}, an instance of {@link Reference#resolver()}, once
     * for each class of entity an edit refers to, with every identifier it sends for one, after the
     * edit has converted its source and before it writes anything. A persistence module answers
     * with one query, for the identifiers whose entity it has not loaded. The standard behavior
     * answers none.
     *
     * @param resolver the service the references were made through
     * @param entity the class of the entities referred to
     * @param references each identifier the edit sends, none null, with the entity {@link #resolve}
     *     made for it
     * @return the identifiers naming no entity, empty where every one names one
     */
    default Set<Object> missing(final Object resolver, final Class<?> entity, final Map<Object, Object> references) {
      return Set.of();
    }

    /**
     * The property of an entity a unique constraint covers, where {@code failure}, or an exception
     * it was caused by, is the persistence provider's refusal of a write that breaks that
     * constraint, the provider names it, and its mapping places it on the columns of exactly one
     * property of one entity; null for every other failure. A persistence module answers from the
     * provider's own mapping. The standard behavior answers null.
     *
     * @param failure what a write threw
     * @return the property, or null
     */
    default Unique unique(final Throwable failure) {
      return null;
    }

    /**
     * Hears that a change wrote collection {@code property} of {@code owner}, which holds {@code
     * collection}: its members where {@code members}, and the state of each of {@code inPlace}. A
     * persistence module increments the owner's version where the collection is one its elements
     * map and the write changed something. The standard behavior does nothing.
     *
     * @param owner the object holding the collection
     * @param property the name of the collection property
     * @param collection the collection it holds
     * @param members whether elements were added or removed
     * @param inPlace the elements written into
     */
    default void changed(
      final Object owner,
      final String property,
      final Object collection,
      final boolean members,
      final List<Object> inPlace
    ) {}

    /**
     * Whether {@code container}, of a class outside the JDK, is one this policy knows takes every
     * write a change makes into it, as a persistence provider's managed collection does. A change
     * writes into a container where it is only where the JDK's own class or this answer says it
     * may, and gives the object a new one through its setter otherwise. The standard answer is no.
     *
     * @param container the container an object holds, not null
     * @return whether a change may write into it where it is
     */
    default boolean writable(final Object container) {
      return false;
    }

    /**
     * Whether the persistence mapping stores the order of list {@code property} of {@code owner},
     * as an {@code @OrderColumn} does, so a change putting it in another order changes the owner as
     * adding or removing a member does. The standard answer is no.
     *
     * @param owner the class holding the list
     * @param property the list's property
     * @return whether its order is stored
     */
    default boolean orderStored(final Class<?> owner, final String property) {
      return false;
    }

    /**
     * Whether list {@code property} of {@code owner} can be put in another order where it is, place
     * by place, as a {@code replace} puts a list in the order sent. A persistence module answers no
     * for a list its provider cannot reorder that way, which then keeps the order it has. The
     * standard answer is yes.
     *
     * @param owner the class holding the list
     * @param property the list's property
     * @return whether its order may be changed where it is
     */
    default boolean reorderable(final Class<?> owner, final String property) {
      return true;
    }

    /**
     * Whether collection {@code property} of {@code owner}, which a change cannot write where it
     * is, may be given a new collection through its setter. A persistence module answers no for an
     * entity, whose provider tracks the collection it holds by instance. The standard answer is
     * yes.
     *
     * @param owner the class holding the collection
     * @param property the collection's property
     * @return whether a new collection may replace it
     */
    default boolean replaceable(final Class<?> owner, final String property) {
      return true;
    }

    /**
     * Whether this policy applies in this runtime, such as whether the persistence API it consults
     * is on the class path. A policy that answers false is passed over as if it were not
     * registered, so a module carrying one costs nothing where what it knows about is absent.
     *
     * @return whether this policy replaces the standard one
     */
    default boolean active() {
      return true;
    }
  }

  /**
   * How the elements of one collection property are pointed back at the owner that holds it: the
   * owner's getter for the collection and the element's setter for its back-reference, null where
   * it has none. Once a conversion has built an owner, every element of the collection has its
   * back-reference set to the owner.
   *
   * <p>Codegen-support seam: a generated mapper declares one per collection whose elements it
   * points back, and the runtime mapper builds the same from the same decision; not meant to be
   * built by hand.
   */
  public static final class Links {

    private final Function<Object, Object> held;
    private final BiConsumer<Object, Object> backWrite;
    private final PointsBack check;

    private Links(
      final Function<Object, Object> held,
      final BiConsumer<Object, Object> backWrite,
      final PointsBack check
    ) {
      this.held = held;
      this.backWrite = backWrite;
      this.check = check;
    }

    /**
     * Points every element of {@code elements} at {@code owner}, where the elements have a
     * back-reference; then, where nothing answers the back-reference the collection's declaration
     * names, refuses an element that still points at no owner.
     */
    void pointBack(final Object owner, final Object elements) {
      if (!(elements instanceof Collection<?> all)) return;
      if (backWrite != null) for (final var element : all) if (element != null) backWrite.accept(element, owner);
      if (check != null) check.verify(all, null);
    }
  }

  /**
   * What a write of collection {@code property} of an owner checks of each element it makes, where
   * the collection's {@code @OneToMany} names {@code mappedBy} and no {@link Policy} answers it:
   * the element's back-reference, read after the collection is written, is not null. A write that
   * leaves it null would store the element with no owner, so it is refused, naming the element's
   * place.
   */
  private record PointsBack(
    String owner,
    String property,
    String element,
    String mappedBy,
    Function<Object, Object> read
  ) {
    /**
     * Refuses the first element of {@code all}, made by the write where {@code made} is not null,
     * pointing at nothing.
     */
    void verify(final Collection<?> all, final Map<Object, Boolean> made) {
      var at = 0;
      for (final var value : all) {
        if (value != null && (made == null || made.containsKey(value)) && read.apply(value) == null) {
          throw new IllegalStateException(
            CollectionLinks.pointsAtNoOwner(owner, property + "[" + at + "]", element, mappedBy)
          );
        }
        at++;
      }
    }
  }

  /** What {@link PointsBack} has nothing to check for. */
  private static final Object NOTHING_TO_CHECK = new Object();

  /** The check of each collection of each owner class, or {@link #NOTHING_TO_CHECK}, found once. */
  private static final ClassValue<Map<String, Object>> CHECKS = new ClassValue<>() {
    @Override
    protected Map<String, Object> computeValue(final Class<?> type) {
      return new ConcurrentHashMap<>();
    }
  };

  /**
   * The check of collection {@code property} of {@code owner}, or null where nothing is checked.
   */
  private static PointsBack checkOf(final Class<?> owner, final String property) {
    final var found = CHECKS.get(owner).computeIfAbsent(property, name -> {
      if (backReference(owner, name) != null) return NOTHING_TO_CHECK;
      final var mappedBy = declaredMappedBy(owner, name);
      if (mappedBy == null) return NOTHING_TO_CHECK;
      final var element = Beans.collectionElement(owner, name);
      if (element == null || !Beans.hasProperty(element, mappedBy)) return NOTHING_TO_CHECK;
      return new PointsBack(
        owner.getSimpleName(),
        name,
        element.getSimpleName(),
        mappedBy,
        Beans.capturedReader(element, mappedBy)
      );
    });
    return found instanceof PointsBack check ? check : null;
  }

  /**
   * Whether collection {@code property} of {@code owner} declares a back-reference no policy
   * answers, which the element class can be asked for, so that each element a write makes is
   * checked to point at an owner.
   *
   * @param owner the owner's class
   * @param property the name of the collection property
   * @return whether it does
   */
  public static boolean checksPointingBack(final Class<?> owner, final String property) {
    return checkOf(owner, property) != null;
  }

  /**
   * The {@link Links} of collection {@code property} of {@code owner} whose declaration names a
   * back-reference nothing else answers: through them a built owner refuses an element that points
   * at no owner. Links that do nothing where no declaration needs the check.
   *
   * @param owner the owner's class
   * @param property the name of the collection property
   * @param held the owner's getter for the collection
   * @param <O> the owner's type
   * @return the links
   */
  @SuppressWarnings("unchecked")
  public static <O> Links checkedLinks(final Class<O> owner, final String property, final Function<? super O, ?> held) {
    return new Links((Function<Object, Object>) held, null, checkOf(owner, property));
  }

  /**
   * Refuses an element of {@code made} that collection {@code property} of {@code owner} holds and
   * that points at no owner, where the collection's declaration names a back-reference no policy
   * answers; nothing where it names none. The check is one more of {@code writes}, made after every
   * write added before it, or made now where {@code writes} is null.
   */
  static void checkMade(final Object owner, final String property, final List<?> made, final Writes writes) {
    if (made.isEmpty()) return;
    final var type = Beans.persistentClassOf(owner);
    final var check = checkOf(type, property);
    if (check == null) return;
    final var held = Beans.capturedReader(type, property);
    final Runnable verify = () -> {
      final var mine = new IdentityHashMap<Object, Boolean>();
      for (final var element : made) mine.put(element, Boolean.TRUE);
      if (held.apply(owner) instanceof Collection<?> all) check.verify(all, mine);
    };
    if (writes == null) {
      verify.run();
      return;
    }
    writes.add(() -> {
      verify.run();
      return () -> {};
    });
  }

  /**
   * The {@link Links} of one collection property: {@code held} reads the collection the owner
   * holds, and {@code backWrite} writes the element's back-reference, null where it has none.
   *
   * @param held the owner's getter for the collection
   * @param backWrite the element's setter for its back-reference, or null
   * @param <O> the owner's type
   * @param <E> the element type
   * @return the links
   */
  @SuppressWarnings("unchecked")
  public static <O, E> Links links(
    final Function<? super O, ?> held,
    final BiConsumer<? super E, ? super O> backWrite
  ) {
    return new Links((Function<Object, Object>) held, (BiConsumer<Object, Object>) backWrite, null);
  }

  /**
   * The {@link Links} of collection {@code property} of {@code owner} where its declaration names
   * {@code mappedBy} as the element's back-reference: through {@code mappedByWrite} where the
   * registered {@link Policy} answers {@code mappedBy} for it, and otherwise through {@code
   * backWrite}, which may be null. This is how a generated mapper takes the back-reference the
   * runtime mapper would take in the same runtime.
   *
   * @param owner the owner's class
   * @param property the name of the collection property
   * @param mappedBy the element property the declaration names
   * @param held the owner's getter for the collection
   * @param mappedByWrite the element's setter for {@code mappedBy}
   * @param backWrite the element's setter for the back-reference taken otherwise, or null
   * @param <O> the owner's type
   * @param <E> the element type
   * @return the links
   */
  public static <O, E> Links links(
    final Class<O> owner,
    final String property,
    final String mappedBy,
    final Function<? super O, ?> held,
    final BiConsumer<? super E, ? super O> mappedByWrite,
    final BiConsumer<? super E, ? super O> backWrite
  ) {
    if (mappedBy.equals(backReference(owner, property))) return links(held, mappedByWrite);
    return backWrite != null ? links(held, backWrite) : checkedLinks(owner, property, held);
  }

  /** The name the persistence API gives the annotation of a collection of entities. */
  private static final String ONE_TO_MANY = "jakarta.persistence.OneToMany";

  /**
   * The element property {@code @OneToMany(mappedBy)} names on collection {@code property} of
   * {@code owner}, whether or not a {@link Policy} answers it: on the field of that name, the
   * class's own first and then each superclass's, or on its getter. The annotation is read by its
   * name, so core links no persistence API; null where none names one, or where the annotation
   * cannot be read, as in a native image that registers none of its methods.
   *
   * @param owner the owner's class
   * @param property the name of the collection property
   * @return the element's property, or null
   */
  public static String declaredMappedBy(final Class<?> owner, final String property) {
    final var getter = "get" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
    for (var type = owner; type != null && type != Object.class; type = type.getSuperclass()) {
      try {
        for (final var field : type.getDeclaredFields()) {
          if (!field.getName().equals(property)) continue;
          final var named = mappedByOn(field.getAnnotations());
          if (named != null) return named;
        }
        for (final var method : type.getDeclaredMethods()) {
          if (!method.getName().equals(getter) || method.getParameterCount() != 0) continue;
          final var named = mappedByOn(method.getAnnotations());
          if (named != null) return named;
        }
      } catch (final RuntimeException | LinkageError unreadable) {
        return null;
      }
    }
    return null;
  }

  /** What the {@code mappedBy} of a {@code @OneToMany} among {@code annotations} names, or null. */
  private static String mappedByOn(final Annotation[] annotations) {
    for (final var annotation : annotations) {
      if (!annotation.annotationType().getName().equals(ONE_TO_MANY)) continue;
      try {
        // The persistence API is not linked, so its one attribute this reads is reached by name,
        // and a named module calls it only once it reads the API's module.
        ContainerCopy.class.getModule().addReads(annotation.annotationType().getModule());
        final var named = annotation.annotationType().getMethod("mappedBy").invoke(annotation);
        return named instanceof String text && !text.isEmpty() ? text : null;
      } catch (final ReflectiveOperationException unread) {
        return null;
      }
    }
    return null;
  }

  /**
   * The element property the registered {@link Policy} answers as the back-reference of collection
   * {@code property} of {@code owner}, or null.
   *
   * @param owner the owner's class
   * @param property the name of the collection property
   * @return the element's property, or null
   */
  public static String backReference(final Class<?> owner, final String property) {
    return POLICY.backReference(owner, property);
  }

  /**
   * Whether the registered {@link Policy} answers that property {@code property} of {@code owner}
   * holds a value its persistence mapping generates.
   *
   * @param owner the class holding the property
   * @param property the name of the property
   * @return whether it is generated
   */
  public static boolean generated(final Class<?> owner, final String property) {
    return POLICY.generated(owner, property);
  }

  /**
   * Whether the registered {@link Policy} answers that property {@code property} of {@code owner}
   * is the version its persistence provider increments.
   *
   * @param owner the class holding the property
   * @param property the name of the property
   * @return whether it is the version
   */
  public static boolean version(final Class<?> owner, final String property) {
    return POLICY.version(owner, property);
  }

  /**
   * A property of an entity that refers to another entity, as {@link Policy#reference} answers it:
   * an edit writes it as the entity its source names by identifier, made without reading it.
   *
   * @param entity the class of the entity referred to
   * @param identifier the name of that entity's identifier property, or null where its identifier
   *     has several properties
   * @param identifierType the class of that identifier, boxed where it is primitive, or null where
   *     {@code identifier} is
   * @param resolver the class of the service a reference is made through
   */
  public record Reference(Class<?> entity, String identifier, Class<?> identifierType, Class<?> resolver) {
    public Reference {
      Objects.requireNonNull(entity, "entity");
      Objects.requireNonNull(resolver, "resolver");
    }
  }

  /**
   * The one property of an entity a unique constraint covers, as {@link Policy#unique} answers it.
   *
   * @param entity the class of the entity
   * @param property the name of its property
   */
  public record Unique(Class<?> entity, String property) {
    public Unique {
      Objects.requireNonNull(entity, "entity");
      Objects.requireNonNull(property, "property");
    }
  }

  /**
   * The property the registered {@link Policy} answers a refused write breaks a unique constraint
   * of, or null where it places the refusal on none. Both starters answer such a refusal with
   * {@code 409 Conflict} naming the property.
   *
   * @param failure what a write threw
   * @return the property, or null
   */
  public static Unique unique(final Throwable failure) {
    return failure == null ? null : POLICY.unique(failure);
  }

  /**
   * How the registered {@link Policy} answers that property {@code property} of {@code owner}
   * refers to another entity, or null where it does not.
   *
   * @param owner the class holding the property
   * @param property the name of the property
   * @return the reference, or null
   */
  public static Reference reference(final Class<?> owner, final String property) {
    return POLICY.reference(owner, property);
  }

  /**
   * Whether the registered {@link Policy} answers that {@code resolver} can make a reference to
   * {@code entity}, which a mapper checks when it is bound.
   *
   * @param resolver the service a reference is made through
   * @param entity the class of an entity the mapper refers to
   * @return whether it can make the reference
   */
  public static boolean manages(final Object resolver, final Class<?> entity) {
    return POLICY.manages(resolver, entity);
  }

  /**
   * The entity of class {@code entity} whose identifier is {@code identifier}, made by the
   * registered {@link Policy} through {@code resolver} without reading it; null for a null
   * identifier, which clears the reference.
   *
   * <p>Codegen-support seam: a generated class writes a reference sent by identifier through it, as
   * the runtime mapper does.
   *
   * @param resolver the service a reference is made through, as {@link Reference#resolver()} names
   * @param entity the class of the entity referred to
   * @param identifier its identifier, or null
   * @return the entity, or null
   */
  public static Object resolve(final Object resolver, final Class<?> entity, final Object identifier) {
    if (identifier == null) return null;
    Objects.requireNonNull(resolver, "resolver");
    final var made = REFERENCES.get();
    final var reference = POLICY.resolve(resolver, entity, identifier);
    if (made != null) made.add(resolver, entity, identifier, reference);
    else if (!POLICY.missing(resolver, entity, Map.of(identifier, reference)).isEmpty()) {
      throw missingReference(entity);
    }
    return reference;
  }

  /**
   * Refuses {@code identifier} where it names no entity of class {@code entity}, asked through
   * {@code resolver} as {@link #resolve} asks, naming {@code field}, the sent property holding it.
   * Nothing for a null identifier.
   *
   * <p>Codegen-support seam: a mapper of {@code apply(...).to(...)} checks each reference it will
   * make through it before it writes anything, and then makes it with {@link #referenceTo}.
   *
   * @throws RefusedValueException where the identifier names no entity
   */
  public static void requireReference(
    final Object resolver,
    final Class<?> entity,
    final Object identifier,
    final String field
  ) {
    if (identifier == null) return;
    Objects.requireNonNull(resolver, "resolver");
    final var reference = POLICY.resolve(resolver, entity, identifier);
    // Within a change's references, the identifier is looked up with the others once it is worked
    // out, and refused from where it was sent.
    final var made = REFERENCES.get();
    if (made != null) {
      made.under(field);
      made.add(resolver, entity, identifier, reference);
      made.leave();
      return;
    }
    if (!POLICY.missing(resolver, entity, Map.of(identifier, reference)).isEmpty()) {
      throw missingReference(entity).under(field);
    }
  }

  /**
   * {@code identifier}, which {@code sent}, a value carrying the identifier of an entity of class
   * {@code entity}, carries, refused where {@code sent} is a value carrying none: a reference names
   * an entity that exists, and a value sent with no identifier names none.
   *
   * <p>Codegen-support seam: a mapper of {@code apply(...).to(...)} reads the identifier of each
   * value carrying one through it, on both paths.
   *
   * @param sent the value sent for the reference, or null
   * @param identifier the identifier it carries, read once, or null
   * @param entity the class of the entity referred to
   * @param field where the identifier was sent, as {@code product.id}
   * @return {@code identifier}
   * @throws RefusedValueException where {@code sent} carries no identifier
   */
  public static Object carried(final Object sent, final Object identifier, final Class<?> entity, final String field) {
    if (sent != null && identifier == null) throw new RefusedValueException(
      field,
      ApplyWording.carriedNoIdentifier(field.substring(field.lastIndexOf('.') + 1))
    );
    return identifier;
  }

  /**
   * The entity of class {@code entity} whose identifier is {@code identifier}, made through {@code
   * resolver} as {@link #resolve} makes it, with no check that it exists: one {@link
   * #requireReference} made before. Null for a null identifier.
   *
   * <p>Codegen-support seam, as {@link #requireReference} is.
   */
  public static Object referenceTo(final Object resolver, final Class<?> entity, final Object identifier) {
    if (identifier == null) return null;
    return POLICY.resolve(Objects.requireNonNull(resolver, "resolver"), entity, identifier);
  }

  /**
   * Whether the persistence mapping stores the order of list {@code property} of {@code owner}, as
   * the container policy answers.
   */
  static boolean orderStored(final Object owner, final String property) {
    return POLICY.orderStored(Beans.persistentClassOf(owner), property);
  }

  /**
   * Whether a container policy is registered that a change of a collection's elements is told to.
   */
  static boolean tracksChanges() {
    return POLICY != STANDARD;
  }

  /**
   * Tells the container policy that a change wrote collection {@code property} of {@code owner},
   * which holds {@code collection}: its members where {@code members}, and the state of each of
   * {@code inPlace}, elements it wrote into. A persistence module increments the owner's version
   * where the collection is one its elements map and something changed.
   *
   * <p>Codegen-support seam: a mapper of {@code apply(...).to(...)} reports each {@code each} it
   * wrote through it.
   */
  public static void changed(
    final Object owner,
    final String property,
    final Object collection,
    final boolean members,
    final List<Object> inPlace
  ) {
    if (collection == null || (!members && inPlace.isEmpty())) return;
    POLICY.changed(owner, property, collection, members, inPlace);
  }

  /**
   * The refusal of a reference to {@code entity} by an identifier that names none, never repeating
   * it.
   */
  private static RefusedValueException missingReference(final Class<?> entity) {
    return new RefusedValueException(PairingMessages.referenceMissing());
  }

  /** The references the edit converting on this thread has made, or null outside one. */
  private static final ThreadLocal<References> REFERENCES = new ThreadLocal<>();

  /** One identifier an edit sends for one class of entity, through one service. */
  private record Sent(Object resolver, Class<?> entity, Object identifier) {}

  /**
   * The references to other entities one edit makes, checked together once it has converted its
   * source and before it writes anything: the registered {@link Policy} is asked {@link
   * Policy#missing} once for each service and class of entity, with every identifier the edit sends
   * for it. While it is open, each property and element a conversion enters is recorded, so each
   * reference is recorded with where the edit sent it, and one naming no entity is refused from
   * there with a {@link RefusedValueException}, as a value refused during the conversion is named,
   * with nothing converted again.
   *
   * <p>Codegen-support seam: a generated class whose conversion makes a reference, itself or
   * through a generated class it calls, opens one around its {@code forward}, as the runtime path
   * does, and its element loops enter each element's position:
   *
   * <pre>{@code
   * final var made = ContainerCopy.references();
   * if (made == null) return converted(source);
   * try {
   *   final var out = converted(source);
   *   if (made.exist()) return out;
   *   throw made.refusal();
   * } finally {
   *   made.close();
   * }
   * }</pre>
   */
  public static final class References {

    // Each identifier sent, with the entity made for it, by the class of entity it names, by the
    // service it is made through.
    private final Map<Object, Map<Class<?>, Map<Object, Object>>> made = new IdentityHashMap<>();
    // Where the conversion is: a property's name, or an element's position, outermost first.
    private final ArrayDeque<Object> path = new ArrayDeque<>();
    // Each place an identifier was sent, in the order sent.
    private final List<Map.Entry<Sent, Object[]>> where = new ArrayList<>();
    // Those naming no entity, once the check has found any.
    private Set<Sent> missing;
    // The references open on this thread when these opened, which closing these opens again.
    private final References previous;

    private References(final References previous) {
      this.previous = previous;
    }

    private void add(final Object resolver, final Class<?> entity, final Object identifier, final Object reference) {
      made
        .computeIfAbsent(resolver, unused -> new LinkedHashMap<>())
        .computeIfAbsent(entity, unused -> new LinkedHashMap<>())
        .putIfAbsent(identifier, reference);
      final var sent = new Sent(resolver, entity, identifier);
      final var at = path.toArray();
      for (final var place : where) if (place.getKey().equals(sent) && Arrays.equals(place.getValue(), at)) return;
      where.add(Map.entry(sent, at));
    }

    /** The conversion enters the property {@code property} of the source. */
    private void under(final String property) {
      path.addLast(new Property(property));
    }

    /**
     * The conversion enters the element at {@code position} of a list, or the value at key {@code
     * position} of a map.
     *
     * @param position the element's index, or the value's key
     */
    public void enter(final Object position) {
      path.addLast(position);
    }

    /** The conversion leaves the property or element it last entered. */
    public void leave() {
      path.removeLast();
    }

    /**
     * A change enters the property {@code property} of what it was sent, a nested object.
     *
     * @param property the sent property's name
     */
    public void enterProperty(final String property) {
      under(property);
    }

    /** A change leaves the property it last entered with {@link #enterProperty}. */
    public void leaveProperty() {
      path.removeLast();
    }

    /**
     * A change enters the element at {@code position} of the collection sent as {@code property},
     * or the value at key {@code position} of the map sent as it.
     *
     * @param property the sent collection's or map's name
     * @param position the element's index, or the value's key; null for an element of a set, which
     *     a refusal names by the set alone
     */
    public void enterElement(final String property, final Object position) {
      under(property);
      path.addLast(position == null ? NO_POSITION : position);
    }

    /** A change leaves the element it last entered with {@link #enterElement}. */
    public void leaveElement() {
      path.removeLast();
      path.removeLast();
    }

    /**
     * Whether every reference made since this opened names an entity, asking the policy once for
     * each service and class of entity.
     *
     * @return true where every reference names an entity
     */
    public boolean exist() {
      for (final var byResolver : made.entrySet()) {
        for (final var byEntity : byResolver.getValue().entrySet()) {
          final var absent = POLICY.missing(byResolver.getKey(), byEntity.getKey(), byEntity.getValue());
          if (absent.isEmpty()) continue;
          if (missing == null) missing = new HashSet<>();
          for (final var identifier : absent) missing.add(new Sent(byResolver.getKey(), byEntity.getKey(), identifier));
        }
      }
      return missing == null;
    }

    /**
     * The refusal of the reference sent first that names no entity, named by where it was sent.
     *
     * @return the refusal
     */
    public RefusedValueException refusal() {
      final var all = refusals();
      if (all.isEmpty()) throw new IllegalStateException("No reference was found missing");
      return all.getFirst();
    }

    /**
     * The refusal of each reference that names no entity, in the order sent, each named by where it
     * was sent; an identifier sent in two places is refused in each.
     *
     * @return the refusals, none where every reference names an entity
     */
    public List<RefusedValueException> refusals() {
      final var all = new ArrayList<RefusedValueException>();
      for (final var sent : where) {
        if (missing == null || !missing.contains(sent.getKey())) continue;
        var refusal = missingReference(sent.getKey().entity());
        final var segments = sent.getValue();
        for (var i = segments.length - 1; i >= 0; i--) {
          if (segments[i] == NO_POSITION) continue;
          refusal = segments[i] instanceof Property(final var name) ? refusal.under(name) : refusal.at(segments[i]);
        }
        all.add(refusal);
      }
      return all;
    }

    /** Ends the edit's references on this thread, opening again those open when these opened. */
    public void close() {
      if (previous == null) REFERENCES.remove();
      else REFERENCES.set(previous);
    }
  }

  /** A property of the source a conversion entered, told from the position of an element. */
  private record Property(String name) {}

  /** Where an element of a set was sent, which names no position. */
  private static final Object NO_POSITION = new Object();

  /**
   * The references of an edit opened on this thread, or null where one is open already, as it is
   * while an outer conversion converts a nested one, or where the registered {@link Policy} makes
   * no reference.
   *
   * <p>Codegen-support seam, as {@link References} is.
   *
   * @return the references opened, or null
   */
  public static References references() {
    if (POLICY == STANDARD || REFERENCES.get() != null) return null;
    final var opened = new References(null);
    REFERENCES.set(opened);
    return opened;
  }

  /**
   * The references of a change into a held object, opened on this thread whether or not others are
   * open, as they are where a bean of an outer change or conversion makes the change: the change
   * looks its own up before it writes, and closing them opens the outer ones again. Null where the
   * registered {@link Policy} makes no reference.
   *
   * @return the references opened, or null
   */
  static References changeReferences() {
    if (POLICY == STANDARD) return null;
    final var opened = new References(REFERENCES.get());
    REFERENCES.set(opened);
    return opened;
  }

  /**
   * The references of the edit converting on this thread, which an element loop enters each
   * element's position in, or null outside one.
   *
   * <p>Codegen-support seam, as {@link References} is.
   *
   * @return the references open, or null
   */
  public static References referencesOpen() {
    return REFERENCES.get();
  }

  /**
   * What {@code conversion} answers, with the references it makes checked together, as {@link
   * References} describes.
   *
   * @param conversion the conversion of an edit's source
   * @param <T> what it converts into
   * @return what it answers
   */
  public static <T> T referencing(final Supplier<T> conversion) {
    final var made = references();
    if (made == null) return conversion.get();
    try {
      final var out = conversion.get();
      if (made.exist()) return out;
      throw made.refusal();
    } finally {
      made.close();
    }
  }

  /**
   * The failure a generated mapper throws where the constructor of a container class it builds as
   * itself threw {@code thrown}: one naming the class, with {@code thrown} as its cause, which the
   * conversion of the property holding the container names by the property as it travels out. It is
   * the application's failure, never a refused value, so {@code check} throws it as it throws any
   * other. The runtime path calls the constructor when it builds the mapper, and refuses the mapper
   * with what it threw instead.
   *
   * <p>Codegen-support seam: a generated mapper calls it in the handler around the constructor.
   *
   * @param thrown what the constructor threw
   * @param container the container class
   * @return the failure, to be thrown
   */
  public static RuntimeException notBuilt(final RuntimeException thrown, final Class<?> container) {
    return new ContainerNotBuilt(container.getCanonicalName(), thrown);
  }

  /**
   * {@code value}, source property {@code property} of a pair an edit writes, converted by {@code
   * convert}, with a value it refuses thrown on named by the property, as it travels out. Nothing
   * is converted again: the position of an element refused is added by the loop converting it, as
   * {@link #refusedAt} adds it. While the references of an edit are open, the property is where a
   * reference made inside the conversion was sent, as {@link References} records it.
   *
   * <p>Codegen-support seam: a generated class converts each nested property through it, as the
   * runtime path does.
   *
   * @param value the source's property value
   * @param convert its conversion
   * @param property the name of the source's property
   * @param <S> the property's type
   * @param <T> what it converts into
   * @return the converted value
   * @throws RefusedValueException naming where the refused value was sent
   */
  public static <S, T> T located(final S value, final Function<S, T> convert, final String property) {
    return located(value, convert, property, false);
  }

  /**
   * {@link #located}, for a property holding nested objects, or a container of them, whose own
   * properties are converted with no place of their own: a value refused as text is named by the
   * property the text names, after this one.
   *
   * <p>Codegen-support seam, as {@link #located} is.
   *
   * @param value the source's property value
   * @param convert its conversion
   * @param property the name of the source's property
   * @param <S> the property's type
   * @param <T> what it converts into
   * @return the converted value
   * @throws RefusedValueException naming where the refused value was sent
   */
  public static <S, T> T locatedInside(final S value, final Function<S, T> convert, final String property) {
    return located(value, convert, property, true);
  }

  /** {@link #located}, or {@link #locatedInside} where {@code inside}. */
  private static <S, T> T located(
    final S value,
    final Function<S, T> convert,
    final String property,
    final boolean inside
  ) {
    final var made = REFERENCES.get();
    if (made == null) {
      try {
        return convert.apply(value);
      } catch (final RuntimeException failure) {
        throw inside ? inside(failure, property) : under(failure, property);
      }
    }
    made.under(property);
    try {
      return convert.apply(value);
    } catch (final RuntimeException failure) {
      throw inside ? inside(failure, property) : under(failure, property);
    } finally {
      made.leave();
    }
  }

  /**
   * {@code value}, source property {@code property} of a pair a chain writes, converted by {@code
   * convert}, with the property recorded on the way in while the references of an edit are open, as
   * {@link #located} records it, and a refusal thrown on as it is: the conversion {@code check}
   * runs names it where it records it.
   *
   * <p>Module-internal seam: the runtime path's check converts each property of a chain that makes
   * references through it.
   *
   * @param value the source's property value
   * @param convert its conversion
   * @param property the name of the source's property
   * @param <S> the property's type
   * @param <T> what it converts into
   * @return the converted value
   */
  public static <S, T> T entered(final S value, final Function<S, T> convert, final String property) {
    final var made = REFERENCES.get();
    if (made == null) return convert.apply(value);
    made.under(property);
    try {
      return convert.apply(value);
    } finally {
      made.leave();
    }
  }

  /**
   * {@code value}, source property {@code property}, converted by {@code convert}, with a value it
   * refuses thrown on named by the property, as it travels out; nothing is recorded on the way in,
   * so a conversion that refuses nothing costs nothing for it.
   *
   * <p>Codegen-support seam: a generated mapper whose references are never checked together
   * converts each nested property through it, as the runtime mapper does.
   *
   * @param value the source's property value
   * @param convert its conversion
   * @param property the name of the source's property
   * @param <S> the property's type
   * @param <T> what it converts into
   * @return the converted value
   * @throws RefusedValueException naming where the refused value was sent
   */
  public static <S, T> T placed(final S value, final Function<S, T> convert, final String property) {
    try {
      return convert.apply(value);
    } catch (final RuntimeException failure) {
      throw under(failure, property);
    }
  }

  /**
   * {@code failure} named by the source property {@code property} it was thrown under, where it is
   * a refused value, and {@code failure} itself otherwise: what a conversion naming refusals throws
   * as a failure travels out of a property. A value refused as text by the property's own
   * conversion names the property already, an element's position included, and is given no more.
   *
   * @param failure the failure travelling out
   * @param property the name of the source's property
   * @return the failure to throw on
   */
  public static RuntimeException under(final RuntimeException failure, final String property) {
    if (failure instanceof ValueRefused needed) return needed.under(property);
    if (failure instanceof ContainerNotBuilt unbuilt) return unbuilt.under(property);
    if (failure instanceof RefusedValueException refused) return refused.under(property);
    final var text = ValueRefused.text(failure);
    return text == null ? failure : text;
  }

  /**
   * {@code failure} led by {@code lead}, what the mapper or updater it travelled out of could not
   * do, as {@code OrderMappers.ORDER could not make an Order}, where it is a refused value an
   * application or telescope threw as a {@link RefusedValueException}; {@code failure} itself
   * otherwise.
   *
   * <p>Module-internal seam: a chain's {@code map} and an updater's {@code update} and {@code
   * replace} lead the refusals they throw through it.
   *
   * @param failure the failure travelling out
   * @param lead what could not be done
   * @return the failure to throw on
   */
  public static RuntimeException led(final RuntimeException failure, final String lead) {
    return failure instanceof RefusedValueException refused ? refused.led(lead) : failure;
  }

  /**
   * {@link #under}, for a property holding a nested object, or a container of them, whose own
   * properties are converted with no place of their own: a value refused as text is named by the
   * property the text names, after {@code property}.
   *
   * <p>Codegen-support seam: a generated class names a refusal travelling out of a nested object
   * through it.
   *
   * @param failure the failure travelling out
   * @param property the name of the source's property
   * @return the failure to throw on
   */
  public static RuntimeException inside(final RuntimeException failure, final String property) {
    final var text = ValueRefused.text(failure);
    return text == null ? under(failure, property) : text.under(property);
  }

  /**
   * {@code failure} named by the {@code position} of the element it was thrown in, an index in a
   * list or a key in a map, where it is a refused value, and {@code failure} itself otherwise. A
   * value refused as text inside the element is named by the property the text names, after the
   * position.
   *
   * @param failure the failure travelling out
   * @param position the element's index, or the value's key
   * @return the failure to throw on
   */
  public static RuntimeException at(final RuntimeException failure, final Object position) {
    if (failure instanceof ValueRefused needed) return needed.at(position);
    if (failure instanceof RefusedValueException refused) return refused.at(position);
    final var text = ValueRefused.text(failure);
    return text == null ? failure : text.at(position);
  }

  /**
   * A refusal of the value {@code refused} refuses, inside the element at {@code position} of a
   * list, or the value at key {@code position} of a map, to throw on in its place.
   *
   * <p>Codegen-support seam: the element loop of a generated class names the element whose
   * conversion refused a value through it, as the runtime path does.
   *
   * @param refused the refusal travelling out
   * @param position the element's index, or the value's key
   * @return the refusal naming the position, with {@code refused} as its cause
   */
  public static RefusedValueException refusedAt(final RefusedValueException refused, final Object position) {
    return refused.at(position);
  }

  /**
   * The entity of class {@code entity} that {@code sent}, a value carrying its identifier, names:
   * null where {@code sent} is null, and refused with {@code refusal} where it carries no
   * identifier, since a reference names an entity that exists.
   *
   * <p>Codegen-support seam, as {@link #resolve} is.
   *
   * @param resolver the service a reference is made through
   * @param entity the class of the entity referred to
   * @param sent the value sent for the property, or null
   * @param identifier the identifier {@code sent} carries, read once, or null
   * @param refusal what the refusal of a value carrying no identifier says
   * @return the entity, or null
   * @throws IllegalArgumentException where {@code sent} carries no identifier
   */
  public static Object resolveCarried(
    final Object resolver,
    final Class<?> entity,
    final Object sent,
    final Object identifier,
    final String refusal
  ) {
    if (sent == null) return null;
    if (identifier == null) throw new IllegalArgumentException(refusal);
    return resolve(resolver, entity, identifier);
  }

  /**
   * Points the elements of each collection {@code links} reads from {@code owner}, a value just
   * built, back at {@code owner}, for the collections no adder filled: what a conversion does once
   * it has built an owner.
   *
   * @param owner the value built
   * @param links the links of each collection to point back
   * @param <O> the owner's type
   * @return {@code owner}
   */
  public static <O> O pointedBack(final O owner, final Links[] links) {
    if (owner == null) return null;
    for (final var link : links) link.pointBack(owner, link.held.apply(owner));
    return owner;
  }

  /** A refusal a {@link Policy} makes of a write, which reaches the caller as it is. */
  private static final class Refused extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    Refused(final String message) {
      super(message);
    }
  }

  /** The policy that is the standard behavior, and the one taken when none is registered. */
  private static final Policy STANDARD = new Policy() {};

  /** The policy every copy goes through. */
  private static final Policy POLICY = registeredPolicy();

  private static Policy registeredPolicy() {
    final var registered = new ArrayList<Policy>();
    for (final var policy : ServiceLoader.load(Policy.class, ContainerCopy.class.getClassLoader())) {
      if (policy.active()) registered.add(policy);
    }
    if (registered.size() > 1) throw new IllegalStateException(
      "Two modules on the class path both say how JPA collections are copied (" +
        String.join(
          " and ",
          registered
            .stream()
            .map(policy -> policy.getClass().getName())
            .toList()
        ) +
        "). Keep one."
    );
    return registered.isEmpty() ? STANDARD : registered.getFirst();
  }

  /**
   * A shallow copy of {@code source}, or {@code source} itself when it is null or unmodifiable, as
   * the registered {@link Policy} decides.
   *
   * @param source the container to copy
   * @param declared the type the container is declared as on both sides
   * @param <C> the container's type
   * @return the copy
   */
  @SuppressWarnings("unchecked")
  public static <C> C of(final C source, final Class<?> declared) {
    if (source == null) return null;
    return POLICY == STANDARD ? standardCopy(source, declared) : (C) POLICY.copy(source, declared);
  }

  /** Whether collection {@code property} of {@code owner} may be replaced through its setter. */
  static boolean replaceable(final Object owner, final String property) {
    return POLICY.replaceable(Beans.persistentClassOf(owner), property);
  }

  /** Whether list {@code property} of {@code owner} may be put in another order where it is. */
  static boolean reorderable(final Object owner, final String property) {
    return POLICY.reorderable(Beans.persistentClassOf(owner), property);
  }

  /**
   * Whether a change may write into {@code held} where it is: a JDK container whose class telescope
   * copies into itself, and so knows to take every element its kind takes, or one the registered
   * {@link Policy} knows takes them, as a persistence provider's managed collection. A JDK view or
   * wrapper, as {@code Arrays.asList} or {@code Collections.checkedList} give, a subclass of a JDK
   * container and a container of any other library are not.
   */
  static boolean writableInPlace(final Object held) {
    if (held == null || UNMODIFIABLE.contains(held.getClass())) return false;
    if (held.getClass().getModule() != Object.class.getModule()) return POLICY.writable(held);
    return OWN_CLASS_COPIES.get(held.getClass()) != NO_COPY;
  }

  /**
   * An empty container of the kind of {@code held}: its own class where telescope copies it into
   * itself, a sorted one keeping its comparator, else the class the shared allocation rules rebuild
   * {@code declared} as, which is also what a null {@code held} gives.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  static Object emptyLike(final Object held, final Class<?> declared) {
    if (held != null && OWN_CLASS_COPIES.get(held.getClass()) != NO_COPY) {
      final var copy = OWN_CLASS_COPIES.get(held.getClass()).apply(held);
      if (copy instanceof Map map) map.clear();
      else ((Collection) copy).clear();
      return copy;
    }
    if (held instanceof SortedSet sorted && declared.isAssignableFrom(TreeSet.class)) {
      return new TreeSet<>(sorted.comparator());
    }
    if (held instanceof SortedMap sorted && declared.isAssignableFrom(TreeMap.class)) {
      return new TreeMap<>(sorted.comparator());
    }
    final var map = Map.class.isAssignableFrom(declared);
    return DECLARED_COPIES.get(declared).apply(map ? Collections.emptySortedMap() : Collections.emptySortedSet());
  }

  /**
   * Passes each of {@code elements} to {@code adder} on {@code owner}, which a setters build does
   * for each collection property of a bean that has an adder. A null {@code elements} adds nothing.
   *
   * @param owner the bean being built
   * @param property the name of the property
   * @param elements the converted collection, or null
   * @param adder the bean's adder for the property
   * @param <O> the bean's type
   * @param <E> the element type
   */
  @SuppressWarnings("unchecked")
  public static <O, E> void add(
    final O owner,
    final String property,
    final Iterable<? extends E> elements,
    final BiConsumer<? super O, ? super E> adder
  ) {
    if (elements == null) return;
    final var call = (BiConsumer<Object, Object>) adder;
    for (final var element : elements) call.accept(owner, element);
  }

  /**
   * The standard copy: a shallow copy of {@code source} into its own class where it is a JDK
   * container, else into the nearest JDK class that keeps its ordering, else into the declared
   * type's default; {@code source} itself when it is unmodifiable. For a {@link Policy} to hand a
   * container back to.
   *
   * @param source the container to copy, not null
   * @param declared the type the container is declared as on both sides
   * @param <C> the container's type
   * @return the copy
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  public static <C> C standardCopy(final C source, final Class<?> declared) {
    if (UNMODIFIABLE.contains(source.getClass())) return source;
    final var own = OWN_CLASS_COPIES.get(source.getClass());
    if (own != NO_COPY) return (C) own.apply(source);
    // An ordering the class cannot be rebuilt with is kept by the JDK class that carries one, where
    // the declared type can hold it.
    if (source instanceof SortedSet sorted && declared.isAssignableFrom(TreeSet.class)) {
      return (C) new TreeSet<>(sorted);
    }
    if (source instanceof SortedMap sorted && declared.isAssignableFrom(TreeMap.class)) {
      return (C) new TreeMap<>(sorted);
    }
    if (source instanceof PriorityQueue queue && declared.isAssignableFrom(PriorityQueue.class)) {
      return (C) new PriorityQueue<>(queue);
    }
    return (C) DECLARED_COPIES.get(declared).apply(source);
  }

  /** Marks a runtime class with no copy into itself. */
  private static final Function<Object, Object> NO_COPY = input -> {
    throw new IllegalStateException("no copy for " + input.getClass().getName());
  };

  /**
   * The JDK containers whose copy constructor builds an equal container of the same class, keeping
   * the comparator of a sorted one. They are named rather than probed, so no constructor is looked
   * up at run time, and a copy constructor takes the source's elements in one step. Every class the
   * shared allocation table rebuilds a declared type as is among them, which is what the fallback
   * for a declared type relies on.
   */
  @SuppressWarnings({ "unchecked", "rawtypes" })
  private static final Map<Class<?>, Function<Object, Object>> COPY_CONSTRUCTORS = Map.ofEntries(
    Map.entry(ArrayList.class, input -> new ArrayList<>((Collection) input)),
    Map.entry(LinkedList.class, input -> new LinkedList<>((Collection) input)),
    Map.entry(ArrayDeque.class, input -> new ArrayDeque<>((Collection) input)),
    Map.entry(Vector.class, input -> new Vector<>((Collection) input)),
    Map.entry(Stack.class, input -> {
      final var stack = new Stack<>();
      stack.addAll((Collection) input);
      return stack;
    }),
    Map.entry(CopyOnWriteArrayList.class, input -> new CopyOnWriteArrayList<>((Collection) input)),
    Map.entry(CopyOnWriteArraySet.class, input -> new CopyOnWriteArraySet<>((Collection) input)),
    Map.entry(PriorityQueue.class, input -> new PriorityQueue<>((PriorityQueue) input)),
    Map.entry(PriorityBlockingQueue.class, input -> new PriorityBlockingQueue<>((PriorityBlockingQueue) input)),
    Map.entry(HashSet.class, input -> new HashSet<>((Collection) input)),
    Map.entry(LinkedHashSet.class, input -> new LinkedHashSet<>((Collection) input)),
    Map.entry(TreeSet.class, input -> new TreeSet<>((SortedSet) input)),
    Map.entry(ConcurrentSkipListSet.class, input -> new ConcurrentSkipListSet<>((SortedSet) input)),
    Map.entry(HashMap.class, input -> new HashMap<>((Map) input)),
    Map.entry(LinkedHashMap.class, input -> new LinkedHashMap<>((Map) input)),
    Map.entry(TreeMap.class, input -> new TreeMap<>((SortedMap) input)),
    Map.entry(ConcurrentSkipListMap.class, input -> new ConcurrentSkipListMap<>((SortedMap) input)),
    Map.entry(ConcurrentHashMap.class, input -> new ConcurrentHashMap<>((Map) input)),
    Map.entry(IdentityHashMap.class, input -> new IdentityHashMap<>((Map) input)),
    Map.entry(WeakHashMap.class, input -> new WeakHashMap<>((Map) input)),
    Map.entry(EnumMap.class, input -> new EnumMap<>((EnumMap) input))
  );

  /** How a container of each runtime class is copied into its own class, or {@link #NO_COPY}. */
  private static final ClassValue<Function<Object, Object>> OWN_CLASS_COPIES = new ClassValue<>() {
    @Override
    @SuppressWarnings({ "unchecked", "rawtypes" })
    protected Function<Object, Object> computeValue(final Class<?> type) {
      final var named = COPY_CONSTRUCTORS.get(type);
      if (named != null) return named;
      // EnumSet's implementations are private to java.util; clone is how the JDK copies one.
      if (EnumSet.class.isAssignableFrom(type)) return input -> ((EnumSet) input).clone();
      return NO_COPY;
    }
  };

  /**
   * The shared allocation rules, over reflection handles, which say what a declared type is rebuilt
   * as: the class the table names, or the family default standing in for an interface or abstract
   * type it does not.
   */
  private static final ContainerAllocation<Type> ALLOCATION = new ContainerAllocation<>(new ReflectionProps());

  /**
   * How a container is copied into the class the shared allocation rules rebuild a declared type
   * as.
   */
  private static final ClassValue<Function<Object, Object>> DECLARED_COPIES = new ClassValue<>() {
    @Override
    protected Function<Object, Object> computeValue(final Class<?> declared) {
      final var kind = ALLOCATION.familyOf(declared);
      if (ALLOCATION.implementationFor(declared, kind) instanceof Allocation.Build build) {
        for (final var entry : COPY_CONSTRUCTORS.entrySet()) {
          if (entry.getKey().getName().equals(build.implName())) return entry.getValue();
        }
      }
      throw new IllegalStateException("telescope rebuilds no copy of " + declared.getName());
    }
  };

  /**
   * The classes of the JDK's unmodifiable containers, read off instances of each: the {@code
   * List.of}, {@code Set.of} and {@code Map.of} families, and the {@code Collections} singletons,
   * empties and unmodifiable views. They are private classes, so an instance is the only way to
   * name one.
   */
  private static final Set<Class<?>> UNMODIFIABLE = Set.copyOf(
    List.of(
      List.of().getClass(),
      List.of(1).getClass(),
      List.of(1, 2, 3).getClass(),
      List.of(1, 2, 3).subList(0, 1).getClass(),
      Set.of().getClass(),
      Set.of(1).getClass(),
      Set.of(1, 2, 3).getClass(),
      Map.of().getClass(),
      Map.of(1, 1).getClass(),
      Map.of(1, 1, 2, 2).getClass(),
      Collections.emptyList().getClass(),
      Collections.emptySet().getClass(),
      Collections.emptySortedSet().getClass(),
      Collections.emptyNavigableSet().getClass(),
      Collections.emptyMap().getClass(),
      Collections.emptySortedMap().getClass(),
      Collections.emptyNavigableMap().getClass(),
      Collections.singletonList(1).getClass(),
      Collections.singleton(1).getClass(),
      Collections.singletonMap(1, 1).getClass(),
      Collections.unmodifiableCollection(new ArrayList<>()).getClass(),
      Collections.unmodifiableSequencedCollection(new ArrayList<>()).getClass(),
      Collections.unmodifiableList(new ArrayList<>()).getClass(),
      Collections.unmodifiableList(new LinkedList<>()).getClass(),
      Collections.unmodifiableSet(new HashSet<>()).getClass(),
      Collections.unmodifiableSequencedSet(new LinkedHashSet<>()).getClass(),
      Collections.unmodifiableSortedSet(new TreeSet<>()).getClass(),
      Collections.unmodifiableNavigableSet(new TreeSet<>()).getClass(),
      Collections.unmodifiableMap(new HashMap<>()).getClass(),
      Collections.unmodifiableSequencedMap(new LinkedHashMap<>()).getClass(),
      Collections.unmodifiableSortedMap(new TreeMap<>()).getClass(),
      Collections.unmodifiableNavigableMap(new TreeMap<>()).getClass()
    )
  );
}

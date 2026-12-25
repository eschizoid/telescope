package io.github.eschizoid.telescope.codegen;

import io.github.eschizoid.telescope.internal.pairing.CollectionLinks;
import io.github.eschizoid.telescope.internal.pairing.CollectionWrites;
import io.github.eschizoid.telescope.internal.pairing.EntityFacts;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import io.github.eschizoid.telescope.internal.pairing.PropertyNames;
import io.github.eschizoid.telescope.internal.pairing.ReferenceShapes;
import io.github.eschizoid.telescope.internal.pairing.VersionChecks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * How the elements of each collection a generated bridge writes are tied to their owner, as the
 * {@code javax.lang.model} world sees the classes: the owner's adder and remover and the element's
 * back-reference, decided by {@link CollectionLinks} for both worlds, so the bridge ties each
 * element as the runtime mapper over the same classes ties it.
 *
 * <p>The back-reference {@code @OneToMany(mappedBy)} names is read from the owner's field of the
 * collection's name or its getter, by the annotation's name, so the processor needs no persistence
 * API. Where it is the property the element would take without it, the bridge names it; where it is
 * not, the bridge takes it only where the runtime answers it, as the runtime mapper does.
 */
final class MirrorLinks {

  private static final String ONE_TO_MANY = "jakarta.persistence.OneToMany";

  private final Elements elements;
  private final Types types;
  private final MirrorProps props;
  private final CollectionWrites<TypeMirror> writes;

  MirrorLinks(final Elements elements, final Types types, final MirrorProps props) {
    this.elements = elements;
    this.types = types;
    this.props = props;
    this.writes = new CollectionWrites<>(props);
  }

  /**
   * How one collection property is tied to its owner.
   *
   * @param property the collection property
   * @param element the element class
   * @param sent the element class of the other side's collection, or null where it names none
   * @param converted whether the conversion builds each element, rather than handing the source's
   *     across; mutable beans handed across go through no adder and no remover, values do
   * @param adder the owner's adder, or null
   * @param remover the owner's remover, or null
   * @param adderSignature the adder's signature as a member of the owner, as {@code
   *     addLine(OrderLine)}, or null
   * @param removerSignature the remover's, as the adder's, or null
   * @param refusal why a write into the collection is refused: its adder is undecided and the owner
   *     has no setter for it; null otherwise
   * @param warnings what the processor warns of, one line per undecided kind it leaves unused
   * @param unused what {@code explain()} adds to the collection's line for the methods an undecided
   *     choice left unused, or null
   * @param backReference the back-reference as decided where the runtime reads {@code mappedBy}
   * @param mappedBy the property {@code @OneToMany(mappedBy)} names, where the decision took it,
   *     which the runtime takes only where its policy answers it; null otherwise
   */
  record Link(
    String property,
    TypeElement element,
    TypeElement sent,
    boolean converted,
    ExecutableElement adder,
    ExecutableElement remover,
    String adderSignature,
    String removerSignature,
    String refusal,
    List<String> warnings,
    String unused,
    CollectionLinks.BackReference backReference,
    String mappedBy
  ) {
    /** Whether a write has anything to tie beyond adding the elements. */
    boolean ties() {
      return adder != null || remover != null || backReference.property() != null;
    }

    /** The line {@code explain()} prints for this collection of {@code owner}. */
    String described(final TypeElement owner) {
      return PairingMessages.collectionWritten(
        owner.getSimpleName().toString(),
        property,
        element.getSimpleName().toString(),
        adderSignature,
        removerSignature,
        backReference.property(),
        backReference.source() == null ? null : backReference.source().name(),
        unused
      );
    }
  }

  /**
   * The link of each collection of {@code owner} a direction writes from the other side: {@code
   * written} gives, by owner property, the type of the other side's property it is converted from;
   * {@code viaRows} the owner properties a {@code via} row converts; {@code rows} the property a
   * {@code backReference} row names and {@code rowTypes} the class its getter returns, both by the
   * element class's qualified name. A row whose getter returns another class than the owner is not
   * taken.
   */
  Map<String, Link> of(
    final TypeElement owner,
    final Map<String, TypeMirror> written,
    final Set<String> viaRows,
    final Map<String, String> rows,
    final Map<String, String> rowTypes
  ) {
    return of(owner, written, viaRows, rows, rowTypes, false);
  }

  /**
   * As {@link #of(TypeElement, Map, Set, Map, Map)}, where {@code ownerFills} holds for a chain's
   * pair: a collection's {@code mappedBy} back-reference is the owner's to fill.
   */
  Map<String, Link> of(
    final TypeElement owner,
    final Map<String, TypeMirror> written,
    final Set<String> viaRows,
    final Map<String, String> rows,
    final Map<String, String> rowTypes,
    final boolean ownerFills
  ) {
    final var found = new LinkedHashMap<String, Link>();
    if (owner.getKind() == ElementKind.RECORD || owner.getKind().isInterface()) return found;
    final var members = members(owner);
    for (final var entry : written.entrySet()) {
      final var name = entry.getKey();
      final var declared = propertyType(owner, name);
      if (declared == null || !writes.linked(declared)) continue;
      final var element = classOf(writes.elementOf(declared));
      if (element == null) continue;
      final var sent = entry.getValue() == null ? null : classOf(writes.elementOf(entry.getValue()));
      final var converted = viaRows.contains(name) || (sent != null && !sent.equals(element));
      final var value = CollectionLinks.isValue(
        element.getQualifiedName().toString(),
        element.getKind() == ElementKind.RECORD,
        element.getKind() == ElementKind.ENUM
      );
      final var chosen =
        converted || value
          ? members.getOrDefault(name, CollectionLinks.Members.<ExecutableElement>empty())
          : CollectionLinks.Members.<ExecutableElement>empty();
      final var key = element.getQualifiedName().toString();
      final var row = owner.getQualifiedName().contentEquals(rowTypes.getOrDefault(key, "")) ? rows.get(key) : null;
      final var mappedBy = mappedBy(owner, name);
      final Predicate<String> filled = property -> converted && fills(sent, property);
      final var decided = CollectionLinks.backReference(
        row,
        mappedBy,
        mappedBy != null && setterTakes(element, mappedBy, owner),
        converted,
        filled,
        ownerFills
      );
      found.put(
        name,
        new Link(
          name,
          element,
          sent,
          converted,
          chosen.adder(),
          chosen.remover(),
          signature(owner, chosen.adder()),
          signature(owner, chosen.remover()),
          chosen.refusal(),
          chosen.warnings(),
          chosen.unused(),
          decided,
          decided.source() == CollectionLinks.Source.MAPPED_BY ? mappedBy : null
        )
      );
    }
    return found;
  }

  /**
   * {@code method}'s name and the simple name of the class it takes as a member of {@code owner},
   * as {@code addLine(OrderLine)}, or null for no method.
   */
  private String signature(final TypeElement owner, final ExecutableElement method) {
    if (method == null) return null;
    final var member = (ExecutableType) types.asMemberOf((DeclaredType) owner.asType(), method);
    final var parameter = types.asElement(types.erasure(member.getParameterTypes().getFirst()));
    return method.getSimpleName() + "(" + parameter.getSimpleName() + ")";
  }

  /** Whether the conversion of each element writes {@code property} from {@code sent} by name. */
  boolean fills(final TypeElement sent, final String property) {
    if (sent == null) return false;
    for (final var p : props.properties(sent.asType())) if (p.name().equals(property)) return true;
    return false;
  }

  /**
   * The adder and remover of collection {@code property} of {@code owner}, as the runtime finds
   * them; none for a property that is no collection.
   */
  CollectionLinks.Members<ExecutableElement> membersOf(final TypeElement owner, final String property) {
    final var found = members(owner).get(property);
    return found == null ? CollectionLinks.Members.empty() : found;
  }

  /**
   * The qualified name of the element class collection {@code property} of {@code owner} declares,
   * or null where it names none.
   */
  String elementOf(final TypeElement owner, final String property) {
    for (final var candidate : props.properties(owner.asType())) {
      if (!candidate.name().equals(property) || !writes.linked(candidate.member())) continue;
      final var element = classOf(writes.elementOf(candidate.member()));
      return element == null ? null : element.getQualifiedName().toString();
    }
    return null;
  }

  /**
   * The adder and remover of each collection of {@code owner}, as {@link CollectionLinks} picks.
   */
  private Map<String, CollectionLinks.Members<ExecutableElement>> members(final TypeElement owner) {
    final var collections = new ArrayList<CollectionLinks.Collection<TypeMirror>>();
    for (final var property : props.properties(owner.asType())) {
      if (!writes.linked(property.member())) continue;
      final var element = classOf(writes.elementOf(property.member()));
      collections.add(
        new CollectionLinks.Collection<>(
          property.name(),
          element == null ? null : element.asType(),
          hasSetter(owner, property.name())
        )
      );
    }
    if (collections.isEmpty()) return Map.of();
    final var methods = new ArrayList<CollectionLinks.Method<ExecutableElement, TypeMirror>>();
    final var ownerType = (DeclaredType) owner.asType();
    for (final var m : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
      if (
        !m.getModifiers().contains(Modifier.PUBLIC) ||
        m.getModifiers().contains(Modifier.STATIC) ||
        m.getParameters().size() != 1
      ) {
        continue;
      }
      final var member = (ExecutableType) types.asMemberOf(ownerType, m);
      final var parameter = types.erasure(member.getParameterTypes().getFirst());
      if (parameter.getKind().isPrimitive() || parameter.getKind() != TypeKind.DECLARED) continue;
      methods.add(
        new CollectionLinks.Method<>(m, m.getSimpleName().toString(), parameter, returnsOf(owner, m.getReturnType()))
      );
    }
    return CollectionLinks.members(owner.getSimpleName().toString(), collections, methods, classes);
  }

  /** Whether {@code owner} has a public instance setter of one parameter for {@code property}. */
  private boolean hasSetter(final TypeElement owner, final String property) {
    final var setter = "set" + AbstractTelescopeProcessor.capitalize(property);
    for (final var m : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
      if (
        m.getModifiers().contains(Modifier.PUBLIC) &&
        !m.getModifiers().contains(Modifier.STATIC) &&
        m.getParameters().size() == 1 &&
        m.getSimpleName().contentEquals(setter)
      ) {
        return true;
      }
    }
    return false;
  }

  private CollectionLinks.Returns returnsOf(final TypeElement owner, final TypeMirror returned) {
    if (returned.getKind() == TypeKind.VOID) return CollectionLinks.Returns.VOID;
    if (returned.getKind() == TypeKind.BOOLEAN) return CollectionLinks.Returns.BOOLEAN;
    if (returned.getKind() != TypeKind.DECLARED) return CollectionLinks.Returns.OTHER;
    final var erased = types.erasure(returned);
    final var returnedClass = (TypeElement) types.asElement(erased);
    if (returnedClass.getQualifiedName().contentEquals("java.lang.Object")) return CollectionLinks.Returns.OTHER;
    return types.isSubtype(types.erasure(owner.asType()), erased)
      ? CollectionLinks.Returns.OWNER
      : CollectionLinks.Returns.OTHER;
  }

  /** What the {@code javax.lang.model} world answers about classes for {@link CollectionLinks}. */
  private final CollectionLinks.Classes<TypeMirror> classes = new CollectionLinks.Classes<>() {
    @Override
    public boolean assignable(final TypeMirror from, final TypeMirror to) {
      return types.isAssignable(types.erasure(from), types.erasure(to));
    }

    @Override
    public boolean isObject(final TypeMirror type) {
      return (
        classOf(type) instanceof TypeElement element && element.getQualifiedName().contentEquals("java.lang.Object")
      );
    }

    @Override
    public String simpleName(final TypeMirror type) {
      final var element = classOf(type);
      return element == null ? type.toString() : element.getSimpleName().toString();
    }
  };

  /**
   * Whether {@code element} has a public setter for {@code property} that takes an {@code owner}.
   */
  boolean setterTakes(final TypeElement element, final String property, final TypeElement owner) {
    if (element.getKind() == ElementKind.RECORD) return false;
    final var setter = "set" + AbstractTelescopeProcessor.capitalize(property);
    final var ownerErasure = types.erasure(owner.asType());
    for (final var m : ElementFilter.methodsIn(elements.getAllMembers(element))) {
      if (
        m.getModifiers().contains(Modifier.PUBLIC) &&
        !m.getModifiers().contains(Modifier.STATIC) &&
        m.getParameters().size() == 1 &&
        m.getSimpleName().contentEquals(setter) &&
        types.isAssignable(ownerErasure, types.erasure(m.getParameters().getFirst().asType()))
      ) {
        return true;
      }
    }
    return false;
  }

  private static final String ID = "jakarta.persistence.Id";
  private static final String EMBEDDED_ID = "jakarta.persistence.EmbeddedId";
  private static final String GENERATED_VALUE = "jakarta.persistence.GeneratedValue";
  private static final String VERSION = "jakarta.persistence.Version";
  private static final String ID_GENERATOR_TYPE = "org.hibernate.annotations.IdGeneratorType";
  // The container policy telescope-jpa registers, which answers the same question at run time.
  private static final String JPA_POLICY = "io.github.eschizoid.telescope.jpa.LoadedContainers";

  /** Whether {@code telescope-jpa} is on the class path, so that a mapper may make references. */
  boolean persistencePresent() {
    return elements.getTypeElement(JPA_POLICY) != null;
  }

  /**
   * What the persistence mapping says of each class, as these links read it: the facts {@code
   * map(...).to(...)} and {@code apply(...).to(...)} take their shared decisions from.
   */
  EntityFacts<TypeMirror> entities() {
    return new EntityFacts<>() {
      @Override
      public boolean generated(final TypeMirror owner, final String property) {
        return (
          types.asElement(owner) instanceof TypeElement type && MirrorLinks.this.generated(type).contains(property)
        );
      }

      @Override
      public boolean version(final TypeMirror owner, final String property) {
        return types.asElement(owner) instanceof TypeElement type && versionNamed(type, property);
      }

      @Override
      public EntityFacts.Reference<TypeMirror> reference(final TypeMirror owner, final String property) {
        if (!(types.asElement(owner) instanceof TypeElement type)) return null;
        final var reference = MirrorLinks.this.reference(type, property);
        return reference == null
          ? null
          : new EntityFacts.Reference<>(
              reference.entity().asType(),
              reference.identifier(),
              reference.identifierType()
            );
      }

      @Override
      public String mappedBy(final TypeMirror owner, final String collection) {
        return types.asElement(owner) instanceof TypeElement type ? backReference(type, collection) : null;
      }
    };
  }

  /**
   * The properties of {@code owner} whose value its persistence mapping generates, as {@code
   * telescope-jpa} answers at run time: an identifier, {@code @Id} or {@code @EmbeddedId}, that
   * carries {@code @GeneratedValue} or an annotation Hibernate's {@code IdGeneratorType} marks, and
   * a {@code @Version}, each read from the field of the property's name or its getter by the
   * annotations' names. Empty where {@code telescope-jpa} is not on the class path.
   */
  List<String> generated(final TypeElement owner) {
    if (elements.getTypeElement(JPA_POLICY) == null) return List.of();
    final var names = new ArrayList<String>();
    for (final var property : props.properties(owner.asType())) {
      final var annotated = annotationsOf(owner, property.name());
      final var identifier = annotated.contains(ID) || annotated.contains(EMBEDDED_ID);
      if (annotated.contains(VERSION) || (identifier && generatorNamed(owner, property.name()))) names.add(
        property.name()
      );
    }
    return names;
  }

  /**
   * The properties of {@code owner} its persistence mapping declares an {@code @Id} or
   * {@code @EmbeddedId}, generated or assigned, as {@code telescope-jpa} reads them at run time.
   * Empty where {@code telescope-jpa} is not on the class path.
   */
  List<String> identifiers(final TypeElement owner) {
    if (elements.getTypeElement(JPA_POLICY) == null) return List.of();
    final var names = new ArrayList<String>();
    for (final var property : props.properties(owner.asType())) {
      final var annotated = annotationsOf(owner, property.name());
      if (annotated.contains(ID) || annotated.contains(EMBEDDED_ID)) names.add(property.name());
    }
    return names;
  }

  /**
   * Whether {@code owner} declares a {@code @Version} named {@code name} on a field or a getter,
   * readable or not, as {@code telescope-jpa} answers at run time. False where {@code
   * telescope-jpa} is not on the class path.
   */
  boolean versionNamed(final TypeElement owner, final String name) {
    return elements.getTypeElement(JPA_POLICY) != null && annotationsOf(owner, name).contains(VERSION);
  }

  /**
   * The properties of {@code owner} its persistence mapping declares a {@code @Version}, as {@code
   * telescope-jpa} answers at run time, read from the field of the property's name or its getter by
   * the annotation's name. Empty where {@code telescope-jpa} is not on the class path.
   */
  List<String> versions(final TypeElement owner) {
    if (elements.getTypeElement(JPA_POLICY) == null) return List.of();
    final var names = new ArrayList<String>();
    for (final var property : props.properties(owner.asType())) {
      if (annotationsOf(owner, property.name()).contains(VERSION)) names.add(property.name());
    }
    return names;
  }

  /**
   * The refusal of {@code source}'s property {@code sourceProperty}, of type {@code sourceType}, as
   * the value an edit checks against {@code owner}'s version {@code property}, as {@link
   * VersionChecks} decides it; null where it is checked.
   */
  String versionRefusal(
    final TypeElement owner,
    final String property,
    final TypeElement source,
    final String sourceProperty,
    final TypeMirror sourceType
  ) {
    final var version = propertyType(owner, property);
    if (version == null) return null;
    final var unresolved = version.getKind() == TypeKind.TYPEVAR;
    return VersionChecks.refusal(
      new VersionChecks.Names(
        owner.getSimpleName().toString(),
        property,
        source.getSimpleName().toString(),
        sourceProperty
      ),
      boxedName(sourceType),
      sourceType.getKind().isPrimitive(),
      unresolved ? null : boxedName(version)
    );
  }

  private static final String ENTITY = "jakarta.persistence.Entity";
  private static final String MANY_TO_ONE = "jakarta.persistence.ManyToOne";
  private static final String ONE_TO_ONE = "jakarta.persistence.OneToOne";
  private static final String ENTITY_MANAGER = "jakarta.persistence.EntityManager";
  private static final String HIBERNATE_CASCADE = "org.hibernate.annotations.Cascade";
  private static final Set<String> CREATING = Set.of("PERSIST", "ALL", "SAVE_UPDATE");

  /**
   * A property that refers to another entity, as {@code telescope-jpa} answers at run time: the
   * entity, its identifier property and that property's type, null where it has several, and the
   * service a reference is made through.
   */
  record Reference(TypeElement entity, String identifier, TypeMirror identifierType, TypeElement resolver) {}

  /**
   * How property {@code property} of {@code owner} refers to another entity, as {@code
   * telescope-jpa} answers at run time: a {@code @ManyToOne}, or a {@code @OneToOne} naming no
   * {@code mappedBy}, that cascades no persist, on the field of the property's name, the class's
   * own first and then each superclass's, or else on its getter, read by the annotations' names. A
   * cascade of {@code PERSIST}, {@code ALL} or {@code SAVE_UPDATE}, on the association or in
   * Hibernate's {@code @Cascade} beside it, makes it no reference. The entity is the annotation's
   * {@code targetEntity}, else the property's class, and must be an {@code @Entity}; its
   * identifier's type is the one the entity gives it, a variable of a generic superclass included.
   * Null where it is no reference, or where {@code telescope-jpa} is not on the class path.
   */
  Reference reference(final TypeElement owner, final String property) {
    if (elements.getTypeElement(JPA_POLICY) == null) return null;
    final var resolver = elements.getTypeElement(ENTITY_MANAGER);
    if (resolver == null) return null;
    Element annotated = null;
    for (var type = owner; type != null && annotated == null; type = superclassOf(type)) {
      for (final var field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (!field.getSimpleName().contentEquals(property) || field.getModifiers().contains(Modifier.STATIC)) continue;
        annotated = field;
        break;
      }
    }
    var association = annotated == null ? null : associationOn(annotated);
    if (association == null) {
      final var getterNames = List.of(
        "get" + AbstractTelescopeProcessor.capitalize(property),
        "is" + AbstractTelescopeProcessor.capitalize(property)
      );
      for (final var m : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
        if (!m.getParameters().isEmpty() || !getterNames.contains(m.getSimpleName().toString())) continue;
        association = associationOn(m);
        annotated = m;
        if (association != null) break;
      }
    }
    if (association == null) return null;
    TypeMirror targetEntity = null;
    for (final var value : association.getElementValues().entrySet()) {
      final var name = value.getKey().getSimpleName().toString();
      if (name.equals("mappedBy") && !value.getValue().getValue().toString().isEmpty()) return null;
      if (name.equals("cascade") && creates(value.getValue())) return null;
      if (name.equals("targetEntity") && value.getValue().getValue() instanceof TypeMirror named) {
        if (named.getKind() != TypeKind.VOID) targetEntity = named;
      }
    }
    for (final AnnotationMirror annotation : annotated.getAnnotationMirrors()) {
      final var type = (TypeElement) annotation.getAnnotationType().asElement();
      if (!type.getQualifiedName().contentEquals(HIBERNATE_CASCADE)) continue;
      for (final var value : annotation.getElementValues().entrySet())
        if (value.getKey().getSimpleName().contentEquals("value") && creates(value.getValue())) return null;
    }
    final var entity = classOf(targetEntity != null ? targetEntity : propertyType(owner, property));
    if (entity == null || !annotationsNamed(entity).contains(ENTITY)) return null;
    // An identifier declared on a generic superclass has the type the entity gives its variable.
    final var viewed = (DeclaredType) entity.asType();
    final var identifiers = new LinkedHashMap<String, TypeMirror>();
    for (var type = entity; type != null; type = superclassOf(type)) {
      for (final var field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (field.getModifiers().contains(Modifier.STATIC) || !identifies(field)) continue;
        identifiers.putIfAbsent(field.getSimpleName().toString(), types.asMemberOf(viewed, field));
      }
      for (final var method : ElementFilter.methodsIn(type.getEnclosedElements())) {
        if (method.getModifiers().contains(Modifier.STATIC) || !method.getParameters().isEmpty()) continue;
        if (!identifies(method)) continue;
        identifiers.putIfAbsent(
          PropertyNames.property(method.getSimpleName().toString()),
          ((ExecutableType) types.asMemberOf(viewed, method)).getReturnType()
        );
      }
    }
    if (identifiers.size() != 1) return new Reference(entity, null, null, resolver);
    final var identifier = identifiers.entrySet().iterator().next();
    return new Reference(entity, identifier.getKey(), identifier.getValue(), resolver);
  }

  /**
   * A reference an edit writes, decided: the reference, the names its refusals and {@code
   * explain()} give the two properties, the shape of its source, and the class carrying the
   * identifier where the source carries it.
   */
  record Decided(Reference reference, ReferenceShapes.Names names, ReferenceShapes.Shape shape, TypeElement carrier) {}

  /**
   * How an edit writes property {@code property} of {@code owner} from property {@code
   * sourceProperty} of {@code source}, of type {@code sourceType}, as the shared rule decides it:
   * null where the property is no reference, or where the source is a value of the entity's own
   * class.
   */
  Decided referenceFrom(
    final TypeElement owner,
    final String property,
    final TypeElement source,
    final String sourceProperty,
    final TypeMirror sourceType,
    final String pinned,
    final boolean ownPair
  ) {
    final var reference = reference(owner, property);
    if (reference == null) return null;
    final var names = new ReferenceShapes.Names(
      owner.getSimpleName().toString(),
      property,
      source.getSimpleName().toString(),
      sourceProperty,
      reference.entity().getSimpleName().toString()
    );
    final var sourceClass = sourceType.getKind() == TypeKind.DECLARED ? classOf(sourceType) : null;
    final var carrier =
      sourceClass != null &&
      sourceClass.getKind() != ElementKind.ENUM &&
      !sourceClass.getQualifiedName().toString().startsWith("java.")
        ? sourceClass
        : null;
    final var shape = ReferenceShapes.decide(
      names,
      types.isAssignable(types.erasure(sourceType), types.erasure(reference.entity().asType())),
      reference.identifier(),
      reference.identifierType() == null ? null : boxedName(reference.identifierType()),
      new ReferenceShapes.Source(
        boxedName(sourceType),
        sourceClass == null ? sourceType.toString() : sourceClass.getSimpleName().toString(),
        sourceType.getKind().isPrimitive(),
        name -> {
          if (carrier == null) return null;
          final var held = propertyType(carrier, name);
          return held == null ? null : boxedName(held);
        }
      ),
      ownPair ? null : backReferenceOf(owner, property, pinned)
    );
    return shape == null ? null : new Decided(reference, names, shape, carrier);
  }

  /** The qualified name of {@code type}'s class, boxed where it is primitive. */
  private String boxedName(final TypeMirror type) {
    if (type.getKind().isPrimitive()) return types.boxedClass((PrimitiveType) type).getQualifiedName().toString();
    final var erased = types.erasure(type);
    return erased.getKind() == TypeKind.DECLARED
      ? ((TypeElement) types.asElement(erased)).getQualifiedName().toString()
      : erased.toString();
  }

  /** The {@code @ManyToOne} or {@code @OneToOne} on {@code annotated}, or null. */
  private static AnnotationMirror associationOn(final Element annotated) {
    for (final AnnotationMirror annotation : annotated.getAnnotationMirrors()) {
      final var type = (TypeElement) annotation.getAnnotationType().asElement();
      if (type.getQualifiedName().contentEquals(MANY_TO_ONE) || type.getQualifiedName().contentEquals(ONE_TO_ONE)) {
        return annotation;
      }
    }
    return null;
  }

  private static boolean identifies(final Element member) {
    final var names = annotationsNamed(member);
    return names.contains(ID) || names.contains(EMBEDDED_ID);
  }

  private static Set<String> annotationsNamed(final Element element) {
    final var names = new HashSet<String>();
    for (final AnnotationMirror annotation : element.getAnnotationMirrors())
      names.add(((TypeElement) annotation.getAnnotationType().asElement()).getQualifiedName().toString());
    return names;
  }

  /**
   * Whether {@code cascades}, the cascades of a persistence or Hibernate annotation, name one under
   * which an association creates what it is handed: {@code PERSIST}, {@code ALL} or {@code
   * SAVE_UPDATE}, read by the constants' names.
   */
  private static boolean creates(final AnnotationValue cascades) {
    if (!(cascades.getValue() instanceof List<?> values)) return false;
    for (final var value : values) {
      if (
        value instanceof AnnotationValue constant &&
        constant.getValue() instanceof VariableElement named &&
        CREATING.contains(named.getSimpleName().toString())
      ) return true;
    }
    return false;
  }

  /** The qualified names of the annotations on property {@code name}'s field and getter. */
  private Set<String> annotationsOf(final TypeElement owner, final String name) {
    final var names = new HashSet<String>();
    for (final var annotated : annotatedMembers(owner, name))
      for (final AnnotationMirror annotation : annotated.getAnnotationMirrors())
        names.add(((TypeElement) annotation.getAnnotationType().asElement()).getQualifiedName().toString());
    return names;
  }

  /** Whether property {@code name}'s field or getter carries a generator annotation. */
  private boolean generatorNamed(final TypeElement owner, final String name) {
    for (final var annotated : annotatedMembers(owner, name)) {
      for (final AnnotationMirror annotation : annotated.getAnnotationMirrors()) {
        final var type = (TypeElement) annotation.getAnnotationType().asElement();
        if (type.getQualifiedName().contentEquals(GENERATED_VALUE)) return true;
        for (final AnnotationMirror meta : type.getAnnotationMirrors())
          if (
            ((TypeElement) meta.getAnnotationType().asElement()).getQualifiedName().contentEquals(ID_GENERATOR_TYPE)
          ) return true;
      }
    }
    return false;
  }

  /**
   * The field of name {@code name} on {@code owner} or a superclass, and its getter, where found.
   */
  private List<Element> annotatedMembers(final TypeElement owner, final String name) {
    final var found = new ArrayList<Element>();
    for (var type = owner; type != null; type = superclassOf(type)) {
      for (final var field : ElementFilter.fieldsIn(type.getEnclosedElements()))
        if (field.getSimpleName().contentEquals(name) && !field.getModifiers().contains(Modifier.STATIC)) found.add(
          field
        );
    }
    final var getterNames = List.of(
      "get" + AbstractTelescopeProcessor.capitalize(name),
      "is" + AbstractTelescopeProcessor.capitalize(name)
    );
    for (final var m : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
      if (m.getParameters().isEmpty() && getterNames.contains(m.getSimpleName().toString())) found.add(m);
    }
    return found;
  }

  /**
   * The properties of {@code element} that point back at an owner holding a collection of it, as
   * {@code @OneToMany(mappedBy)} on that owner's collection names them: what the write of the
   * collection sets, so an edit mapper of {@code element} counts them as accounted for. Empty where
   * {@code telescope-jpa} is not on the class path, since at run time {@code mappedBy} is answered
   * by its policy, as {@link #generated} is.
   */
  List<String> backReferences(final TypeElement element) {
    final var names = new ArrayList<String>();
    for (final var property : props.properties(element.asType())) {
      if (backReferenceOf(element, property.name(), null) != null) names.add(property.name());
    }
    return names;
  }

  /**
   * The back-reference property {@code name} of {@code element} is: the owner's collection whose
   * {@code @OneToMany(mappedBy)} names it, as {@link #backReferences} finds them, or one with no
   * collection where it is {@code pinned}, the property a {@code backReference} row names; null
   * where it is neither, or where {@code telescope-jpa} is not on the class path and no row names
   * it.
   */
  ReferenceShapes.BackReference backReferenceOf(final TypeElement element, final String name, final String pinned) {
    if (name.equals(pinned)) return new ReferenceShapes.BackReference(null);
    if (elements.getTypeElement(JPA_POLICY) == null) return null;
    final var owner = classOf(propertyType(element, name));
    if (owner == null || owner.getKind() != ElementKind.CLASS) return null;
    if (owner.getQualifiedName().toString().startsWith("java.")) return null;
    for (final var collection : props.properties(owner.asType())) {
      final var held = writes.elementOf(collection.member());
      final var heldClass = held == null ? null : classOf(held);
      if (
        heldClass == null || !types.isAssignable(types.erasure(element.asType()), types.erasure(heldClass.asType()))
      ) {
        continue;
      }
      if (name.equals(mappedBy(owner, collection.name()))) return new ReferenceShapes.BackReference(
        owner.getSimpleName() + "." + collection.name()
      );
    }
    return null;
  }

  /**
   * The element's property {@code @OneToMany(mappedBy)} names on collection {@code property} of
   * {@code owner}, as {@code telescope-jpa} answers at run time; null where it names none or {@code
   * telescope-jpa} is not on the class path.
   */
  String backReference(final TypeElement owner, final String property) {
    return elements.getTypeElement(JPA_POLICY) == null ? null : mappedBy(owner, property);
  }

  /**
   * The property {@code @OneToMany(mappedBy)} names on collection {@code property} of {@code
   * owner}: on the field of that name, the class's own first and then each superclass's, or on its
   * getter; null where neither names one.
   */
  private String mappedBy(final TypeElement owner, final String property) {
    for (var type = owner; type != null; type = superclassOf(type)) {
      for (final var field : ElementFilter.fieldsIn(type.getEnclosedElements())) {
        if (!field.getSimpleName().contentEquals(property) || field.getModifiers().contains(Modifier.STATIC)) continue;
        return mappedByOn(field);
      }
    }
    final var getterNames = List.of(
      "get" + AbstractTelescopeProcessor.capitalize(property),
      "is" + AbstractTelescopeProcessor.capitalize(property)
    );
    for (final var m : ElementFilter.methodsIn(elements.getAllMembers(owner))) {
      if (m.getParameters().isEmpty() && getterNames.contains(m.getSimpleName().toString())) {
        final var named = mappedByOn(m);
        if (named != null) return named;
      }
    }
    return null;
  }

  private String mappedByOn(final Element annotated) {
    for (final AnnotationMirror annotation : annotated.getAnnotationMirrors()) {
      final var type = (TypeElement) annotation.getAnnotationType().asElement();
      if (!type.getQualifiedName().contentEquals(ONE_TO_MANY)) continue;
      for (final var value : annotation.getElementValues().entrySet()) {
        if (!value.getKey().getSimpleName().contentEquals("mappedBy")) continue;
        final var named = value.getValue().getValue().toString();
        return named.isEmpty() ? null : named;
      }
    }
    return null;
  }

  private TypeElement superclassOf(final TypeElement type) {
    final var parent = type.getSuperclass();
    if (parent.getKind() != TypeKind.DECLARED) return null;
    final var element = (TypeElement) types.asElement(parent);
    return element.getQualifiedName().contentEquals("java.lang.Object") ? null : element;
  }

  private TypeMirror propertyType(final TypeElement owner, final String name) {
    for (final var property : props.properties(owner.asType()))
      if (property.name().equals(name)) return property.member();
    return null;
  }

  private TypeElement classOf(final TypeMirror type) {
    if (type == null) return null;
    final var erased = types.erasure(type);
    return erased.getKind() == TypeKind.DECLARED ? (TypeElement) types.asElement(erased) : null;
  }
}

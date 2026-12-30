package io.github.eschizoid.telescope.internal.pairing;

import java.util.List;

/**
 * The words a refusal of a mapper declared by {@code apply(Sent.class).to(Held.class)} reads in,
 * laid out by {@link RefusalLayout}: the first line names the field holding the mapper, as {@code
 * OrderMappers.CHANGES}, what it cannot do and why, and the lines after it the sides and what to
 * write. A value refused while a change runs is named by its place, in one line. The runtime path
 * and the processor refuse in these words. A word both chains share, {@code set}, {@code from},
 * {@code fromService}, {@code to} or {@code orElse}, is refused in {@link ChainWording}'s words.
 */
public final class ApplyWording {

  private ApplyWording() {}

  /**
   * A sent property nothing reads. {@code path} names it from the mapper's sent class, {@code read}
   * is the {@code from} that reads it at the mapper's own pair, or null below it, {@code ignoring}
   * the accessor an {@code ignoring} names it by, and {@code sent} the class sending it. {@code
   * type} is its declared type, {@code held} the class it is sent for, and {@code heldHas} whether
   * that class has a property of its name.
   */
  public static String unread(
    final String field,
    final String path,
    final String read,
    final String except,
    final String sent,
    final String type,
    final String held,
    final boolean heldHas
  ) {
    final var name = path.substring(path.lastIndexOf('.') + 1);
    final var layout = heldHas
      ? RefusalLayout.of(field + " does not use " + path + ": no word reads it").side(path, "not used")
      : RefusalLayout.of(field + " cannot use " + path + ": " + held + " has no " + name).side(path, type);
    if (!heldHas) layout.side(held, "has no " + name).write(type + " " + name, "in " + held + ", with its setter");
    else if (read != null) layout.write(
      ".set(" + held + "::" + RefusalLayout.UNKNOWN + ").from(" + read + ")",
      "the property it changes"
    );
    return layout
      .write(".ignoring(" + except + ")", "read in your service")
      .write("take " + name + " out of " + sent, "")
      .text();
  }

  /**
   * A sent property nothing reads, {@code path}, named as {@code version}, the version the
   * persistence provider writes, which the service compares.
   */
  public static String versionSent(final String field, final String path, final String except, final String version) {
    return RefusalLayout.of(field + " cannot use " + path + ": the persistence provider writes " + version)
      .write(".ignoring(" + except + ")", "compared with " + version + " in your service")
      .text();
  }

  /** A held property a change writes, whose class, {@code owner}, has no setter for it. */
  public static String noSetter(
    final String field,
    final String path,
    final String owner,
    final String setter,
    final String other
  ) {
    final var property = path.substring(path.lastIndexOf('.') + 1);
    final var layout = RefusalLayout.of(field + " cannot write " + path + ": " + owner + " has no " + setter).write(
      "public void " + setter + "(" + RefusalLayout.UNKNOWN + " " + property + ")",
      "in " + owner
    );
    if (other != null) layout.write(other, "");
    return layout.text();
  }

  /**
   * A word of {@code field} writing {@code property}, the version the persistence provider
   * increments.
   */
  public static String versionWritten(final String field, final String written, final String property) {
    return RefusalLayout.of(field + " cannot write " + property + ": the persistence provider writes the version")
      .write(
        "take .set(" + written + ") out",
        "compare the version the client read with " + property + " in your service"
      )
      .text();
  }

  /**
   * Why a value carrying the identifier of an {@code entity}, sent for a reference, is refused
   * where its {@code identifier} is null.
   */
  public static String carriedNoIdentifier(final String entity, final String identifier) {
    return "a " + entity + " is named by its " + identifier + ", and none was sent";
  }

  /** An updater with a {@code matching}, which makes new objects, of an abstract held class. */
  public static String abstractHeld(final String field, final String held, final String key) {
    return RefusalLayout.of(field + " cannot make a new " + held + ": it is abstract")
      .write(RefusalLayout.UNKNOWN, "an updater for each class that extends " + held)
      .write("take .matching(" + key + ") out", "the updater then only changes what is held")
      .text();
  }

  /** A held class that is sealed, whose objects are of the classes it permits. */
  public static String sealed(final String field, final String held) {
    return RefusalLayout.of(
      field + " cannot change " + article(held) + ": it is sealed, and an updater changes one class"
    )
      .write(
        RefusalLayout.UNKNOWN,
        "an updater for each class " + held + " permits, picked in your service by the class held"
      )
      .text();
  }

  /** A held class that is a record, which a change cannot write into. */
  public static String record(final String field, final String held, final String sent) {
    return RefusalLayout.of(field + " cannot change " + article(held) + ": it is a record")
      .write(RefusalLayout.UNKNOWN, "a class with a setter for each property it changes, in place of " + held)
      .write("map(" + sent + ".class).to(" + held + ".class)", "a new one")
      .text();
  }

  /** A held record reached through a property, which a change cannot write into. */
  public static String nestedRecord(final String field, final String path, final String held, final String other) {
    final var layout = RefusalLayout.of(field + " cannot change " + path + ": " + held + " is a record");
    return (
      other != null
        ? offered(layout, other)
        : layout.write(RefusalLayout.UNKNOWN, "a class with a setter for each property, in place of " + held)
    ).text();
  }

  /** A held class a change builds new, with no constructor taking nothing. */
  public static String notBuildable(
    final String field,
    final String path,
    final String held,
    final boolean isAbstract,
    final String other
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot make a new " +
        held +
        " for " +
        path +
        ": " +
        (isAbstract ? "it is abstract" : "it has no constructor taking nothing")
    );
    if (!isAbstract) layout.write("public " + held + "()", "in " + held);
    else if (other == null) layout.write(
      RefusalLayout.UNKNOWN,
      "a class with a public constructor taking nothing, for " + path
    );
    if (other != null) offered(layout, other);
    return layout.text();
  }

  /**
   * An {@code each} handed null for its element updater: the field it initialises, or one declared
   * after it, which holds null while the initializer runs.
   */
  public static String eachOfItself(
    final String field,
    final String accessor,
    final String property,
    final String sent
  ) {
    return RefusalLayout.of(field + " cannot use the updater each(" + accessor + ", ...) names: it is still null")
      .side("each(" + accessor + ", ...)", "names " + field + " itself, or an updater declared after it")
      .write(RefusalLayout.UNKNOWN, "the updater it names, declared above " + field)
      .write(
        "take " + property + " out of " + sent,
        "where it is " + field + " itself; change that collection in your service"
      )
      .text();
  }

  /**
   * A {@code set(accessor).from(step, ...)} handed null for its updater, as {@link #eachOfItself}
   * says of an {@code each}.
   */
  public static String nestedOfItself(
    final String field,
    final String accessor,
    final String property,
    final String sent
  ) {
    return RefusalLayout.of(
      field + " cannot use the updater set(" + accessor + ").from(..., ...) names: it is still null"
    )
      .side("set(" + accessor + ").from(..., ...)", "names " + field + " itself, or an updater declared after it")
      .write("take " + property + " out of " + sent, "and change that object in your service")
      .text();
  }

  /**
   * A set that tells its elements apart by the elements themselves, two of which this change makes
   * one; the writes into them are put back.
   */
  public static String merged(final String path, final String kind) {
    return (
      path +
      " is " +
      article(kind) +
      ", and this change makes two of the elements it holds one to it, which it would keep as one; nothing was" +
      " written"
    );
  }

  /**
   * A getter giving copies of the elements it holds, so a change written into one would be lost.
   */
  public static String elementCopies(final String field, final String path) {
    return RefusalLayout.of(
      field + " cannot write into " + path + ": its getter gives copies of the elements; nothing was written"
    )
      .write(RefusalLayout.UNKNOWN, "a getter that gives the elements themselves")
      .text();
  }

  /**
   * A sorted collection that holds an element equal, by its order, to a new one, and would drop it.
   */
  public static String dropped(final String path, final String kind) {
    return (
      path +
      " is " +
      article(kind) +
      ", which holds an element equal to a new one and would drop it; nothing was written"
    );
  }

  /** A container telescope builds none of where none is held, as an {@code EnumSet}. */
  public static String noneOfKind(final String field, final String path, final String kind) {
    return RefusalLayout.of(field + " cannot make " + path + ": it is " + article(kind) + ", and none is held")
      .write(RefusalLayout.UNKNOWN, "one given to " + path + " where the object is made")
      .text();
  }

  /** A held property and the sent property of its name, whose types no change converts. */
  public static String typesDiffer(
    final String field,
    final String path,
    final String heldType,
    final String sentPath,
    final String sentType,
    final String other
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot write " +
        path +
        ": " +
        sentPath +
        " is " +
        article(sentType) +
        ", and " +
        path +
        " is " +
        article(heldType)
    )
      .side(sentPath, sentType)
      .side(path, heldType);
    return (other == null ? layout.write(RefusalLayout.UNKNOWN, "the two of one type") : offered(layout, other)).text();
  }

  /** Two collections of different elements, which a change does not convert. */
  public static String elementsDiffer(
    final String field,
    final String path,
    final String heldElement,
    final String sentPath,
    final String sentElement,
    final String other
  ) {
    return offered(
      RefusalLayout.of(
        field +
          " cannot write " +
          path +
          ": " +
          sentPath +
          " holds " +
          sentElement +
          ", and " +
          path +
          " holds " +
          heldElement
      )
        .side(sentPath, "holds " + sentElement)
        .side(path, "holds " + heldElement),
      other
    ).text();
  }

  /** A {@code protect} naming a method that is no property of its class. */
  public static String protectNotProperty(final String field, final String written, final String owner) {
    return RefusalLayout.of(field + " cannot protect " + written + ": it is no property of " + owner)
      .write(
        ".protect(" + owner + "::" + RefusalLayout.UNKNOWN + ")",
        "a record component, or a getX() or isX() method"
      )
      .text();
  }

  /**
   * A held property, {@code property}, that a word, quoted as {@code word}, writes with {@code
   * verb} and that {@code protect}, quoted as {@code protect}, says no change writes.
   */
  public static String protectedAndWritten(
    final String field,
    final String verb,
    final String property,
    final String word,
    final String protect
  ) {
    return RefusalLayout.of(field + " cannot both " + verb + " and protect " + property)
      .side(word)
      .side(protect)
      .write("one of the two", "")
      .text();
  }

  /**
   * A sent property, {@code path}, whose held namesake {@code protect} names: a protect guards its
   * property, which what is sent never names.
   */
  public static String protectedSent(final String field, final String path, final String protect, final String sent) {
    final var property = path.substring(path.lastIndexOf('.') + 1);
    return RefusalLayout.of(field + " cannot use " + path + ": protect(" + protect + ") says no change writes it")
      .write("take " + property + " out of " + sent, "")
      .write("take it out of protect", "")
      .text();
  }

  /**
   * The note on a {@code setOnce} writing {@code written} in an updater with no {@code matching}:
   * such an updater makes an object only where another updater names it, for a nested object or the
   * value of a map, or where a {@code map}'s {@code each} builds an element through it.
   */
  public static String onceUnmatched(final String field, final String written) {
    return field + ": setOnce(" + written + ") runs only where another updater names this one, or beside matching";
  }

  /**
   * The properties of {@code held}, by name in {@code properties} and by accessor in {@code
   * accessors}, that a change making a {@code held} from a {@code sent} for {@code place}, below the
   * mapper's own pair, gives nowhere: no updater of the pair is named there. {@code type} is the
   * declared type of the one property, null where there are several. {@code naming} is the word
   * naming an updater of the pair in its place, written in an updater of {@code owner}, the class
   * holding {@code place}; {@code constructed} where a change builds a {@code held} by a
   * constructor taking nothing, whose values {@code protect} can keep.
   */
  public static String nestedGetsNone(
    final String field,
    final String held,
    final String place,
    final List<String> properties,
    final List<String> accessors,
    final String sent,
    final String type,
    final boolean constructed,
    final String naming,
    final String owner
  ) {
    final var name = naming.substring(naming.lastIndexOf(", ") + 2, naming.lastIndexOf(')'));
    final var self = field.contains("(") ? "this updater" : field.substring(field.lastIndexOf('.') + 1);
    final var top = !place.contains(".");
    final var one = properties.size() == 1;
    final var layout = RefusalLayout.of(
      field + " cannot make a new " + held + " for " + place + ": nothing sets its " + listed(properties)
    );
    if (one) layout.side(sent, "has no " + properties.getFirst()).side(held + "." + properties.getFirst(), type);
    final var declared =
      "static final Updater<" + sent + ", " + held + "> " + name + " = apply(" + sent + ".class).to(" + held + ".class)";
    final var once =
      ".setOnce(" +
      (one ? accessors.getFirst() : held + "::" + RefusalLayout.UNKNOWN) +
      ").fromService(" +
      RefusalLayout.UNKNOWN +
      ")";
    final var into = top ? "in " + self : "in an updater of " + owner;
    if (constructed) return layout
      .write(
        declared + ".protect(" + String.join(", ", accessors) + ")",
        "above " + self + "; protect leaves " + (one ? properties.getFirst() : "each") + " as new " + held + "() makes it"
      )
      .and("." + naming, into)
      .write(once, "in " + name + ", in place of protect" + (one ? "" : ", for each one") + ": a method of a service of yours")
      .text();
    return layout
      .write(declared + once, "above " + self + (one ? "" : ", one setOnce for each") + ": a method of a service of yours")
      .and("." + naming, into)
      .text();
  }

  /**
   * The properties of {@code held}, the mapper's own class, by name in {@code properties} and by
   * accessor in {@code accessors}, that an object of the mapper's own pair made below it, for
   * {@code below}, gets nowhere: the chain's words, which write that pair at every depth, give it
   * none. {@code type} is the declared type of the one property, null where there are several.
   */
  public static String ownGetsNone(
    final String field,
    final String held,
    final String below,
    final List<String> properties,
    final List<String> accessors,
    final String sent,
    final String type,
    final boolean constructed
  ) {
    return gets(
      RefusalLayout.of(
        field + " cannot make a new " + held + " for " + below + ": nothing sets its " + listed(properties)
      ),
      held,
      properties,
      accessors,
      sent,
      type,
      constructed,
      null
    ).text();
  }

  /**
   * The updater {@code mapper}, named by {@code word} for a nested object or the values of a map,
   * which has a {@code matching}: such an object is found by its place, never by a key.
   */
  public static String nestedKeyed(final String field, final String word, final String mapper) {
    return RefusalLayout.of(field + " cannot change a nested object through " + mapper + ": it has a matching")
      .side("." + word)
      .write("take .matching(...) out", "in " + mapper + "; a nested object is found by its place")
      .text();
  }

  /**
   * {@code word} naming {@code mapper}, an updater of {@code changes}, a generic class named raw,
   * for {@code place}, of {@code held}, which gives that class type arguments the updater says
   * nothing of.
   */
  public static String rawUpdater(
    final String field,
    final String word,
    final String mapper,
    final String changes,
    final String place,
    final String held
  ) {
    return RefusalLayout.of(
      field + " cannot check " + mapper + " against " + place + ": it changes " + changes + " with no type arguments"
    )
      .side(place, held)
      .side("." + word, "names " + mapper)
      .write(RefusalLayout.UNKNOWN, "an updater of a class that is not generic, or the property with no type arguments")
      .text();
  }

  /**
   * {@code word}, an {@code each} or a {@code from(step, UPDATER)}, changing each element of the
   * held collection or map {@code held} from {@code sent}, a {@code type} that holds no elements an
   * each can match or key, as an {@code Optional}: an each changes the elements of a collection or
   * the values of a map, sent as one.
   */
  public static String eachSentNoContainer(
    final String field,
    final String word,
    final String held,
    final String sent,
    final String type,
    final String element
  ) {
    return RefusalLayout.of(
      field +
        " cannot change each element of " +
        held +
        ": " +
        sent +
        " is " +
        article(type) +
        ", which holds no elements"
    )
      .side(sent, type)
      .write(RefusalLayout.UNKNOWN, "a list, a set or a map of " + element + ", sent in place of " + sent)
      .text();
  }

  /**
   * A {@code set(written).from(step, mapper)} whose updater changes each element of a collection or
   * a map, given an {@code orElse}: a collection sent null changes nothing on an update and empties
   * the held one on a replace, as an {@code each} does, so nothing is left for a default to fill.
   */
  public static String eachOrElse(final String field, final String written, final String mapper) {
    return RefusalLayout.of(
      field +
        " cannot use orElse for " +
        written +
        ": " +
        mapper +
        " changes each element, and a collection sent null is no value"
    )
      .write("take .orElse(...) out", "")
      .text();
  }

  /**
   * The updater {@code mapper}, named by {@code word} for a nested object, which changes {@code
   * mapperHeld} from {@code mapperSent} where the property holds {@code held} and is sent as {@code
   * sent}, or null where the step reads no sent property.
   */
  public static String nestedMisfit(
    final String field,
    final String word,
    final String mapper,
    final String mapperSent,
    final String mapperHeld,
    final String sent,
    final String held
  ) {
    final var from = sent == null ? mapperSent : sent;
    return RefusalLayout.of(
      field + " cannot change " + held + " through " + mapper + ": it changes " + mapperHeld + " from " + mapperSent
    )
      .side("." + word, "names " + mapper)
      .write(RefusalLayout.UNKNOWN, "an updater of " + from + " to " + held)
      .text();
  }

  /**
   * A {@code setOnce(written).from(step, mapper)} whose updater changes each element of a
   * collection or a map: the elements are matched, added and kept as an {@code each} says, and a
   * {@code setOnce} of the updater's own says what only a new element takes.
   */
  public static String eachOnce(final String field, final String written, final String mapper) {
    return RefusalLayout.of(
      field +
        " cannot setOnce " +
        written +
        " through " +
        mapper +
        ": it changes each element, and setOnce writes only an object a change makes"
    )
      .write(".set(" + written + ").from(...)", "")
      .and(".setOnce(" + RefusalLayout.UNKNOWN + ")", "in " + mapper + ", for what only a new element takes")
      .text();
  }

  /**
   * The name a refusal proposes for the constant holding an updater of the objects {@code property}
   * holds: the property's name in capitals, its words joined by underscores.
   */
  public static String constant(final String property) {
    final var out = new StringBuilder();
    for (var i = 0; i < property.length(); i++) {
      final var c = property.charAt(i);
      if (Character.isUpperCase(c) && i > 0) out.append('_');
      out.append(Character.toUpperCase(c));
    }
    return out.toString();
  }

  /**
   * The reason a change sending a held element another value of {@code property}, which a {@code
   * setOnce} writes only when the element is made, is refused: it reaches a client, so it names no
   * class.
   */
  public static String onlyNew(final String property) {
    return "only a new element takes a " + property;
  }

  /**
   * The refusal of {@code setOnce(written).from(...)} where the property's class, {@code type}, has
   * no {@code equals} of its own, so a value sent again for a held element cannot be told the same
   * as the one held.
   */
  public static String noOwnEquals(final String field, final String written, final String property, final String type) {
    return RefusalLayout.of(
      field + " cannot compare a " + property + " sent again: " + type + " has no equals of its own"
    )
      .write("public boolean equals(Object other)", "in " + type)
      .write(".setOnce(" + written + ").fromService(" + RefusalLayout.UNKNOWN + ")", "")
      .text();
  }

  /**
   * The properties of {@code held}, by name in {@code properties} and by accessor in {@code
   * accessors}, that an updater able to make an element, one with a {@code matching}, gives a new
   * one nowhere: {@code sent} names them not, no word writes them, and no {@code protect} names
   * them. {@code type} is the declared type of the one property, null where there are several;
   * {@code constructed} where a new {@code held} is built by a constructor taking nothing. {@code
   * matching} is the key of a {@code matching} whose key is not sent either, so that the updater
   * makes a new {@code held} for every change, else null.
   */
  public static String newGetsNone(
    final String field,
    final String held,
    final List<String> properties,
    final List<String> accessors,
    final boolean constructed,
    final String sent,
    final String type,
    final String matching
  ) {
    return gets(
      RefusalLayout.of(field + " cannot make a new " + held + ": nothing sets its " + listed(properties)),
      held,
      properties,
      accessors,
      sent,
      type,
      constructed,
      matching
    ).text();
  }

  /**
   * The lines giving a new {@code held} the properties {@code accessors} read, added to {@code
   * layout}: the sides where there is one property, {@code setOnce} and, where {@code
   * constructed}, {@code protect}, which keeps what its constructor gives; first, where {@code
   * matching} names a key, taking the {@code matching} out.
   */
  private static RefusalLayout gets(
    final RefusalLayout layout,
    final String held,
    final List<String> properties,
    final List<String> accessors,
    final String sent,
    final String type,
    final boolean constructed,
    final String matching
  ) {
    final var one = properties.size() == 1;
    if (one) layout.side(sent, "has no " + properties.getFirst()).side(held + "." + properties.getFirst(), type);
    if (matching != null) layout.write(
      "take .matching(" + matching + ") out",
      "the updater then only changes " + article(held) + " you hold"
    );
    if (one) {
      layout
        .write(
          ".setOnce(" + accessors.getFirst() + ").fromService(" + RefusalLayout.UNKNOWN + ")",
          "a method of a service of yours"
        )
        .write(".setOnce(" + accessors.getFirst() + ").to(" + RefusalLayout.UNKNOWN + ")", "a fixed value");
      if (constructed) layout.write(".protect(" + accessors.getFirst() + ")", "leaves it as new " + held + "() makes it");
      return layout;
    }
    if (constructed) layout.write(
      ".protect(" + String.join(", ", accessors) + ")",
      "leaves each as new " + held + "() makes it"
    );
    return layout.write(
      ".setOnce(" + held + "::" + RefusalLayout.UNKNOWN + ").fromService(" + RefusalLayout.UNKNOWN + ")",
      "for each one a new " + held + " needs"
    );
  }

  /** {@code names} as a sentence lists them: {@code a}, {@code a or b}, {@code a, b or c}. */
  private static String listed(final List<String> names) {
    if (names.size() == 1) return names.getFirst();
    return String.join(", ", names.subList(0, names.size() - 1)) + " or " + names.getLast();
  }

  /**
   * A {@code set(written).to(null)} in an updater: what nothing names is not written, so the word
   * would only clear the property on every change.
   */
  public static String toNull(final String field, final String written) {
    return RefusalLayout.of(
      field + " cannot write .set(" + written + ").to(null): it would clear the property on every change"
    )
      .write("take .set(" + written + ").to(null) out", "what nothing names is left as it is")
      .then("Clear it in your service, where a change should.")
      .text();
  }

  /**
   * A primitive property of a sent class, which arrives with its default where it was left out, so
   * a change cannot tell it from one sent.
   */
  public static String primitiveSent(final String field, final String path, final String type) {
    final var property = path.substring(path.lastIndexOf('.') + 1);
    return RefusalLayout.of(
      field + " cannot tell whether " + path + " was sent: " + article(type) + " left out arrives as " + zero(type)
    )
      .write(boxed(type) + " " + property, "in place of " + type + " " + property)
      .text();
  }

  /** The value a {@code primitive} left out arrives with: {@code 0}, {@code false} or a char. */
  private static String zero(final String primitive) {
    return switch (primitive) {
      case "boolean" -> "false";
      case "char" -> "'\\u0000'";
      case "float", "double" -> "0.0";
      default -> "0";
    };
  }

  private static String boxed(final String primitive) {
    return switch (primitive) {
      case "int" -> "Integer";
      case "char" -> "Character";
      default -> Character.toUpperCase(primitive.charAt(0)) + primitive.substring(1);
    };
  }

  /**
   * The refusal of a collection {@code collection} whose elements' back-reference {@code back}, the
   * property {@code @OneToMany(mappedBy)} names, has no setter, and whose owner has no adder and
   * remover to set and clear it: nothing can point an element at its owner.
   */
  public static String backReferenceUnwritable(
    final String field,
    final String collection,
    final String back,
    final String accessors,
    final String members
  ) {
    return RefusalLayout.of(
      field + " cannot point an element at its owner: " + back + ", which " + collection + " names, has no setter"
    )
      .write(accessors, "")
      .write(members, "")
      .text();
  }

  /**
   * A bean a {@code replace} asks, {@code called}, giving null for {@code path}, a primitive of
   * type {@code type}, which a replace must write.
   */
  public static String nullFromBean(final String field, final String called, final String path, final String type) {
    return RefusalLayout.of(
      field + " cannot write " + path + ": " + called + " gave null for " + article(type) + "; nothing was written"
    ).text();
  }

  /** A sent object that contains itself, which a change would follow without end. */
  public static String sentContainsItself() {
    return "what was sent contains itself; nothing was written";
  }

  /** A sent collection a held one of its kind cannot hold, as a null in a sorted set. */
  public static String cannotHold(final String path, final String kind) {
    return path + " is " + article(kind) + ", which cannot hold what was sent; nothing was written";
  }

  /**
   * A field whose generated class, {@code simple}, has the name the class of another field took,
   * {@code taken}, to a file system that ignores case, as {@code line} and {@code LINE} of one
   * class give.
   */
  public static String generatedTwice(final String field, final String simple, final String other, final String taken) {
    return RefusalLayout.of(
      field + " cannot have its code generated: it would be " + simple + ", and " + other + "'s is " + taken
    )
      .write("rename one of the two fields", "a file system that ignores case takes the two for one name")
      .text();
  }

  /** A held property two words write. */
  public static String writtenTwice(final String field, final String accessor) {
    return RefusalLayout.of(field + " writes " + accessor + " twice").write("one of the two", "").text();
  }

  /** A second {@code matching}. */
  public static String matchingTwice(final String field) {
    return RefusalLayout.of(field + " has matching(...) twice").write("one of the two", "").text();
  }

  /** A {@code matching} whose held key and sent key can never be equal. */
  public static String keysNeverEqual(
    final String field,
    final String held,
    final String heldType,
    final String sent,
    final String sentType
  ) {
    return RefusalLayout.of(
      field +
        " cannot match by " +
        held +
        ": it compares " +
        article(heldType) +
        " with " +
        sent +
        ", " +
        article(sentType)
    )
      .side(held, heldType)
      .side(sent, sentType)
      .write(".matching(" + held + ").from(" + RefusalLayout.UNKNOWN + ")", "a sent key of one type with it")
      .text();
  }

  /** A {@code matching} whose sent side names no property of the sent class. */
  public static String keyNotSent(final String field, final String held, final String property, final String sent) {
    return RefusalLayout.of(field + " cannot match by " + held + ": " + sent + " has no " + property)
      .write(".matching(" + held + ").from(" + sent + "::" + RefusalLayout.UNKNOWN + ")", "the sent key")
      .text();
  }

  /** An {@code each} whose sent class has no property of the collection's name. */
  public static String eachUnsent(final String field, final String word, final String property, final String sent) {
    return RefusalLayout.of(field + " cannot read " + property + ": " + sent + " has no " + property)
      .side("." + word, "reads " + property)
      .write(RefusalLayout.UNKNOWN + " " + property, "in " + sent)
      .text();
  }

  /** An {@code each} naming a property that holds no collection. */
  public static String eachNoCollection(final String field, final String word, final String path) {
    return RefusalLayout.of(field + " cannot change each element of " + path + ": it holds no collection")
      .side("." + word)
      .write(RefusalLayout.UNKNOWN, "a List or a Set, for " + path)
      .text();
  }

  /** An {@code each} whose mapper changes other classes than the collections hold. */
  public static String eachMisfit(
    final String field,
    final String word,
    final String mapper,
    final String mapperSent,
    final String mapperHeld,
    final String sentElement,
    final String heldElement
  ) {
    return RefusalLayout.of(
      field + " cannot change each element through " + mapper + ": it changes " + mapperHeld + " from " + mapperSent
    )
      .side("." + word, "the collections hold " + heldElement + " and " + sentElement)
      .write(RefusalLayout.UNKNOWN, "an updater of " + sentElement + " to " + heldElement)
      .text();
  }

  /**
   * An {@code update} reaching an {@code each}, writing {@code path}, whose updater {@code mapper}
   * has no {@code matching}, so a sent {@code sentElement} cannot be told for a held {@code
   * element}; {@code line} is the {@code matching} to add, or null where none is known.
   */
  public static String eachUnmatched(
    final String field,
    final String path,
    final String mapper,
    final String element,
    final String sentElement,
    final String line
  ) {
    return unmatched(
      RefusalLayout.of(
        field +
          " cannot update " +
          (path == null ? "the elements " + mapper + " changes" : path) +
          ": " +
          unmatchedReason(mapper, element, sentElement)
      ),
      mapper,
      line
    );
  }

  /**
   * The note on an {@code each} writing collection {@code path} through {@code mapper}, an updater
   * with no {@code matching}: {@code update} refuses it whenever an element is sent, as {@link
   * #eachUnmatched} says, and {@code replace} writes every element anew, which an updater used for
   * {@code replace} alone is right to rely on.
   */
  public static String eachUnmatchedNote(
    final String field,
    final String path,
    final String mapper,
    final String element,
    final String sentElement,
    final String line
  ) {
    return unmatched(
      RefusalLayout.of(
        field +
          ": update will refuse " +
          path +
          " whenever an element is sent: " +
          unmatchedReason(mapper, element, sentElement)
      ),
      mapper,
      line
    );
  }

  private static String unmatchedReason(final String mapper, final String element, final String sentElement) {
    return (
      mapper +
      " has no matching(...), so nothing says which held " +
      (element == null ? "element" : element) +
      " a sent " +
      (sentElement == null ? "element" : sentElement) +
      " means"
    );
  }

  /** The lines of a refusal or a note of an updater with no {@code matching}, {@code mapper}. */
  private static String unmatched(final RefusalLayout layout, final String mapper, final String line) {
    return (
      line != null
        ? layout.write(line.startsWith(".") ? line : "." + line, "in " + mapper)
        : layout.write(
            ".matching(" + RefusalLayout.UNKNOWN + ")",
            "in " + mapper + ", the property that tells two of them apart"
          )
    ).write("replace in place of update", "it writes every element anew").text();
  }

  /**
   * An {@code each} over a collection of values, as strings or enums, which have no properties a
   * change writes one by one. {@code fits} where the two collections write by name as values.
   */
  public static String eachOfValues(
    final String field,
    final String word,
    final String element,
    final String path,
    final String sentPath,
    final boolean fits
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot change each element of " +
        path +
        ": " +
        element +
        " has no properties a change writes one by one"
    ).side("." + word, "names a mapper of " + element);
    return (
      fits
        ? layout.write("take the each out", path + " is then written from " + sentPath + " as values")
        : layout.write(RefusalLayout.UNKNOWN, path + " and " + sentPath + " of one class, and the each taken out")
    ).text();
  }

  /**
   * The reason a sent key the owner holds no element of is refused, as a refused value carries it,
   * saying nothing of whether such an element exists elsewhere, and never repeating the key sent.
   */
  public static String keyUnknown(final String path, final String element, final String key) {
    return path + " holds no " + element + " of this " + key + "; nothing was written";
  }

  /** The reason a null element of a sent collection is refused, as a refused value carries it. */
  public static String nullElement(final String element) {
    return "null was sent where an element is expected; nothing was written";
  }

  /**
   * The reason a key sent twice in one collection is refused, as a refused value carries it, never
   * repeating the key sent.
   */
  public static String keySentTwice(final String key) {
    return "this " + key + " is sent for an element before it; nothing was written";
  }

  /** Two held elements of one key. */
  public static String keyHeldTwice(
    final String field,
    final String path,
    final String element,
    final String key,
    final Object value
  ) {
    return RefusalLayout.of(
      field +
        " cannot match in " +
        path +
        ": it holds two " +
        element +
        " whose " +
        key +
        " is " +
        value +
        "; nothing was written"
    ).text();
  }

  /** A sent key that differs from the one of the object changed, never repeating either. */
  public static String keyDiffers(final String sentPath, final String held) {
    return sentPath + " names another " + held + " than the one changed; nothing was written";
  }

  /**
   * The reason a {@code replace} sending null for a primitive is refused, as a refused value
   * carries it: the words {@code map} refuses a null into a primitive with.
   */
  public static String nullIntoPrimitive(final String path, final String type) {
    return PairingMessages.valueNeeded(path, type) + "; nothing was written";
  }

  /** A held collection that is null, with no setter to give the object one. */
  public static String noCollection(final String field, final String path, final String setter) {
    final var property = path.substring(path.lastIndexOf('.') + 1);
    return RefusalLayout.of(field + " cannot write into " + path + ": it holds no collection; nothing was written")
      .write("public void " + setter + "(" + RefusalLayout.UNKNOWN + " " + property + ")", "a setter to give it one")
      .text();
  }

  /**
   * A held collection a change cannot write where it is, which no new collection may replace, with
   * no {@code method} to add or take out an element.
   */
  public static String notReplaceable(final String field, final String path, final String method) {
    final var element = method.startsWith("remove") ? method.substring(6) : method.substring(3);
    return RefusalLayout.of(
      field +
        " cannot " +
        (method.startsWith("remove") ? "take out " : "add ") +
        article(element) +
        " in " +
        path +
        ": the persistence provider tracks it, and it has no " +
        method +
        "; nothing was written"
    )
      .write(
        "public void " +
          method +
          "(" +
          element +
          " " +
          Character.toLowerCase(element.charAt(0)) +
          element.substring(1) +
          ")",
        "in its owner"
      )
      .text();
  }

  /**
   * A held property that refers to another entity, whose sent namesake neither is its identifier
   * nor carries it; {@code identifier} is null where the identifier has several properties.
   */
  public static String referenceRefused(
    final String field,
    final String path,
    final String entity,
    final String sentPath,
    final String sentType,
    final String identifier,
    final String identifierType,
    final String protect
  ) {
    final var layout = RefusalLayout.of(
      field +
        " cannot refer to " +
        article(entity) +
        " for " +
        path +
        ": " +
        (identifier == null
          ? "its identifier has several properties, and a change refers to one by a single value"
          : sentPath + " is " + article(sentType) + ", and its " + identifier + " is " + article(identifierType))
    );
    if (identifier != null) layout.side(sentPath, sentType);
    layout.write(
      RefusalLayout.UNKNOWN,
      "the " + (identifier == null ? "identifier" : identifier) + " of the " + entity + ", sent"
    );
    if (protect != null) layout.write(protect, "");
    return layout.text();
  }

  /**
   * {@code layout} with {@code other}: a line to write where it reads {@code Write <line>, <note>},
   * and a sentence of advice otherwise; a last {@code , or ...} of a line's note is a line of its
   * own.
   */
  private static RefusalLayout offered(final RefusalLayout layout, final String other) {
    if (!other.startsWith("Write ")) return layout.then(advice(other));
    final var text = other.substring("Write ".length());
    var depth = 0;
    var end = -1;
    for (var i = 0; i < text.length() && end < 0; i++) {
      final var c = text.charAt(i);
      if (c == '(') depth++;
      else if (c == ')') depth--;
      else if (depth == 0 && text.startsWith(", ", i)) end = i;
    }
    if (end < 0) return layout.write(dotted(text), "");
    final var rest = text.endsWith(".") ? text.substring(end + 2, text.length() - 1) : text.substring(end + 2);
    final var or = rest.lastIndexOf(", or ");
    final var line = dotted(text.substring(0, end));
    if (or < 0) return layout.write(line, rest);
    return layout.write(line, rest.substring(0, or)).write(rest.substring(or + ", or ".length()), "");
  }

  /** {@code line}, a word of a chain written alone, led by the dot that chains it. */
  private static String dotted(final String line) {
    return line.matches("(?:set|setOnce|each|from|matching|protect)\\(.*") ? "." + line : line;
  }

  /** {@code other}, advice written as a clause or a sentence, as a sentence. */
  private static String advice(final String other) {
    final var sentence = Character.toUpperCase(other.charAt(0)) + other.substring(1);
    return sentence.endsWith(".") ? sentence : sentence + ".";
  }

  /** A type name with its article, as a refusal reads it: {@code an Integer}, {@code a String}. */
  static String article(final String type) {
    if (type.isEmpty()) return type;
    final var first = Character.toLowerCase(type.charAt(0));
    return ("aeiou".indexOf(first) >= 0 ? "an " : "a ") + type;
  }
}

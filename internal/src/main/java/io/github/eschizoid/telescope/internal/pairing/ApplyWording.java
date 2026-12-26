package io.github.eschizoid.telescope.internal.pairing;

/**
 * The words a refusal of a mapper declared by {@code apply(Sent.class).to(Held.class)} reads in:
 * the first line names the field holding the mapper, as {@code OrderMappers.CHANGES}, and says what
 * is wrong, and the second, indented, says what to write. The runtime path and the processor refuse
 * in these words. A word both chains share, {@code set}, {@code from}, {@code using}, {@code to} or
 * {@code orElse}, is refused in {@link ChainWording}'s words.
 */
public final class ApplyWording {

  private ApplyWording() {}

  /**
   * A sent property nothing reads. {@code path} names it from the mapper's sent class, {@code read}
   * is the {@code from} that reads it at the mapper's own pair, or null below it, {@code except}
   * the accessor an {@code except} names it by, and {@code sent} the class sending it. {@code type}
   * is its declared type, {@code held} the class it is sent for, and {@code heldHas} whether that
   * class has a property of its name.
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
    final var layout = RefusalLayout.of(
      field + " cannot use " + path + ": " + (heldHas ? "nothing reads it" : held + " has no " + name)
    ).side(path, type);
    if (!heldHas) layout.side(held, "has no " + name).write(type + " " + name, "in " + held + ", with its setter");
    else if (read != null) layout.write(
      ".set(" + held + "::" + RefusalLayout.UNKNOWN + ").from(" + read + ")",
      "the property it changes"
    );
    return layout
      .write(".except(" + except + ")", "read in your service")
      .write("take " + name + " out of " + sent, "")
      .text();
  }

  /**
   * A sent property nothing reads, {@code path}, named as {@code version}, the version the
   * persistence provider writes, which the service compares.
   */
  public static String versionSent(final String field, final String path, final String except, final String version) {
    return (
      field +
      ": " +
      path +
      " is sent, and the persistence provider writes " +
      version +
      "\n  Name it in except(" +
      except +
      "), and compare it with " +
      version +
      " in your service"
    );
  }

  /** A held property a change writes, whose class, {@code owner}, has no setter for it. */
  public static String noSetter(
    final String field,
    final String path,
    final String owner,
    final String setter,
    final String other
  ) {
    return (
      field +
      ": a change writes " +
      path +
      ", and " +
      owner +
      " has no setter for it" +
      "\n  Add " +
      setter +
      "(...) to " +
      owner +
      (other == null ? "" : ", or " + other)
    );
  }

  /**
   * A word of {@code field} writing {@code property}, the version the persistence provider
   * increments.
   */
  public static String versionWritten(final String field, final String written, final String property) {
    return (
      field +
      ": set(" +
      written +
      ") writes " +
      property +
      ", the version the persistence provider writes" +
      "\n  Take the word out, and compare the version the client read with " +
      property +
      " in your service"
    );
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
    return (
      field +
      ": " +
      held +
      " is abstract, so no new one can be made" +
      "\n  Write an updater for each class that extends " +
      held +
      ", or take out matching(" +
      key +
      ") so the updater only changes what is held"
    );
  }

  /** A held class that is sealed, whose objects are of the classes it permits. */
  public static String sealed(final String field, final String held) {
    return (
      field +
      ": " +
      held +
      " is sealed, and an updater changes an object of one class" +
      "\n  Write an updater for each class " +
      held +
      " permits, and pick one in your service by the class of the object held"
    );
  }

  /** A held class that is a record, which a change cannot write into. */
  public static String record(final String field, final String held, final String sent) {
    return (
      field +
      ": " +
      held +
      " is a record, and apply(...) changes the object it is given" +
      "\n  Make " +
      held +
      " a class with a setter for each property it changes, or build a new one with map(" +
      sent +
      ".class).to(" +
      held +
      ".class)"
    );
  }

  /** A held record reached through a property, which a change cannot write into. */
  public static String nestedRecord(final String field, final String path, final String held, final String other) {
    return (
      field +
      ": " +
      path +
      " is " +
      article(held) +
      ", a record, and a change writes into the object it holds" +
      "\n  " +
      (other != null ? other : "Make " + held + " a class with a setter for each property")
    );
  }

  /** A held class a change builds new, with no constructor taking nothing. */
  public static String notBuildable(
    final String field,
    final String path,
    final String held,
    final boolean isAbstract,
    final String other
  ) {
    return (
      field +
      ": a change builds a new " +
      held +
      " for " +
      path +
      " where it holds none, and " +
      held +
      (isAbstract ? " is abstract" : " has no constructor taking nothing") +
      (isAbstract
        ? other == null
          ? "\n  Make " + path + " a class a change can build, with a public constructor taking nothing"
          : "\n  " + Character.toUpperCase(other.charAt(0)) + other.substring(1)
        : "\n  Add a public constructor taking nothing to " + held + (other == null ? "" : ", or " + other))
    );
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
    return (
      field +
      ": each(" +
      accessor +
      ", ...) is handed null, as " +
      field +
      " itself, or a field declared after it, is while " +
      field +
      " is initialised\n  Declare the updater it names above " +
      field +
      "; where it is " +
      field +
      " itself, an updater cannot change a collection of its own kind, so take " +
      property +
      " out of " +
      sent +
      " and change that collection in your service"
    );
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
    return (
      field +
      ": set(" +
      accessor +
      ").from(..., ...) is handed null, as " +
      field +
      " itself, or a field declared after it, is while " +
      field +
      " is initialised, so an updater cannot change a nested object of its own kind\n  Take " +
      property +
      " out of " +
      sent +
      ", and change that object in your service"
    );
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
    return (
      field +
      ": the getter of " +
      path +
      " gives copies of the elements it holds, so a change written into one would be lost; nothing was written" +
      "\n  Make the getter give the elements themselves"
    );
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
    return (
      field +
      ": " +
      path +
      " is " +
      article(kind) +
      ", and with none held telescope cannot tell which to build\n  Give it one where the object is made"
    );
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
    return (
      field +
      ": " +
      path +
      " is " +
      article(heldType) +
      " and " +
      sentPath +
      " " +
      article(sentType) +
      "\n  " +
      (other == null ? "Make the two of one type" : other)
    );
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
    return (
      field + ": " + path + " holds " + heldElement + " and " + sentPath + " holds " + sentElement + "\n  " + other
    );
  }

  /** A {@code protect} naming a method that is no property of its class. */
  public static String protectNotProperty(final String field, final String written, final String owner) {
    return (
      field +
      ": protect(" +
      written +
      ") names a method that is no property of " +
      owner +
      "\n  Name a record component of " +
      owner +
      ", or a getX() or isX() method"
    );
  }

  /** A held property a word writes that {@code protect} also names. */
  public static String protectedAndWritten(final String field, final String word, final String accessor) {
    return (
      field +
      ": " +
      word +
      " writes " +
      accessor +
      ", which protect(" +
      accessor +
      ") says no change writes" +
      "\n  Keep one of the two"
    );
  }

  /**
   * A sent property, {@code path}, whose held namesake {@code protect} names: a protect guards its
   * property, which what is sent never names.
   */
  public static String protectedSent(final String field, final String path, final String protect, final String sent) {
    final var property = path.substring(path.lastIndexOf('.') + 1);
    return (
      field +
      ": " +
      path +
      " is sent, and protect(" +
      protect +
      ") says no change writes it" +
      "\n  Take " +
      property +
      " out of " +
      sent +
      ", or out of protect"
    );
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
   * A property {@code property} of {@code held}, whose accessor is {@code accessor}, that a change
   * making a {@code held} from a {@code sent} gives nowhere, since no updater of the pair is named
   * where the mapper reaches it below the mapper's own pair. {@code naming} is the word naming an
   * updater of the pair in its place, which says where the property comes from; {@code constructed}
   * where a change builds a {@code held} by a constructor taking nothing, whose value it can keep.
   */
  public static String nestedGetsNone(
    final String field,
    final String held,
    final String property,
    final String sent,
    final String accessor,
    final boolean constructed,
    final String naming
  ) {
    final var name = naming.substring(naming.lastIndexOf(", ") + 2, naming.lastIndexOf(')'));
    final var layout = RefusalLayout.of(
      field + " cannot make a new " + held + ": nothing gives it " + ChainWording.withArticle(property)
    )
      .side(sent, "has no " + property)
      .write(
        ".setOnce(" + accessor + ").using(" + RefusalLayout.UNKNOWN + ")",
        "in " + name + ", an updater of " + sent + " into " + held + ", or .from(…), or .to(null)"
      );
    if (constructed) layout.write(".protect(" + accessor + ")", "in " + name + ", what new " + held + "() gives it");
    return layout.and("." + naming, "naming " + name + " here").text();
  }

  /**
   * A property {@code property} of {@code held}, the mapper's own class, that an object of the
   * mapper's own pair made below it, through {@code below}, gets nowhere: the chain's words, which
   * write that pair at every depth, give it none.
   */
  public static String ownGetsNone(
    final String field,
    final String held,
    final String property,
    final String below,
    final String accessor,
    final boolean constructed
  ) {
    return gets(
      RefusalLayout.of(
        field +
          " cannot make a new " +
          held +
          " where " +
          below +
          " is made: nothing gives it " +
          ChainWording.withArticle(property)
      ),
      held,
      accessor,
      constructed,
      "in this updater, "
    ).text();
  }

  /**
   * The updater {@code mapper}, named by {@code word} for a nested object or the values of a map,
   * which has a {@code matching}: such an object is found by its place, never by a key.
   */
  public static String nestedKeyed(final String field, final String word, final String mapper) {
    return (
      field +
      ": " +
      word +
      " names " +
      mapper +
      ", which has a matching, and a nested object has no key" +
      "\n  Take the matching out of " +
      mapper
    );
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
    return (
      field +
      ": " +
      word +
      " names " +
      mapper +
      ", which changes " +
      changes +
      " with no type arguments, and " +
      place +
      " holds " +
      held +
      ", whose arguments it says nothing of" +
      "\n  Name an updater of a class that is not generic, or give the property no type arguments"
    );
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
    return (
      field +
      ": " +
      word +
      " changes each element of " +
      held +
      " from " +
      sent +
      ", " +
      article(type) +
      ", and an each takes the elements of a collection or the values of a map alone" +
      "\n  Send a list, a set or a map of " +
      element
    );
  }

  /**
   * A {@code set(written).from(step, mapper)} whose updater changes each element of a collection or
   * a map, given an {@code orElse}: a collection sent null changes nothing on an update and empties
   * the held one on a replace, as an {@code each} does, so nothing is left for a default to fill.
   */
  public static String eachOrElse(final String field, final String written, final String mapper) {
    return (
      field +
      ": set(" +
      written +
      ").from(..., " +
      mapper +
      ").orElse(...) changes each element through " +
      mapper +
      ", and a collection sent null is no value an orElse fills" +
      "\n  Take the orElse out"
    );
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
    return (
      field +
      ": " +
      word +
      " names " +
      mapper +
      ", which changes " +
      mapperHeld +
      " from " +
      mapperSent +
      ", and the property holds " +
      held +
      (sent == null ? "" : " and is sent as " + sent) +
      "\n  Name an updater of " +
      (sent == null ? mapperSent : sent) +
      " to " +
      held
    );
  }

  /**
   * A {@code setOnce(written).from(step, mapper)} whose updater changes each element of a
   * collection or a map: the elements are matched, added and kept as an {@code each} says, and a
   * {@code setOnce} of the updater's own says what only a new element takes.
   */
  public static String eachOnce(final String field, final String written, final String mapper) {
    return (
      field +
      ": setOnce(" +
      written +
      ").from(..., " +
      mapper +
      ") changes each element through " +
      mapper +
      ", and setOnce writes only an object a change makes" +
      "\n  Write set(" +
      written +
      ").from(...), and setOnce in " +
      mapper +
      " for what only a new element takes"
    );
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
    return (
      field +
      ": setOnce(" +
      written +
      ").from(...) refuses a held element another " +
      property +
      ", and " +
      type +
      " has no equals of its own to tell whether one sent is the same\n  Give " +
      type +
      " an equals, or write setOnce(" +
      written +
      ").using(...)"
    );
  }

  /**
   * A property {@code property} of {@code held}, whose accessor is {@code accessor} and declared
   * type {@code type}, that an updater able to make an element, one with a {@code matching}, gives
   * a new one nowhere: {@code sent} names it not, no word writes it, and no {@code protect} names
   * it. {@code constructed} where a new {@code held} is built by a constructor taking nothing.
   */
  public static String newGetsNone(
    final String field,
    final String held,
    final String property,
    final String accessor,
    final boolean constructed,
    final String sent,
    final String type
  ) {
    return gets(
      RefusalLayout.of(
        field + " cannot make a new " + held + ": nothing gives it " + ChainWording.withArticle(property)
      )
        .side(sent, "has no " + property)
        .side(held + "." + property, type),
      held,
      accessor,
      constructed,
      ""
    ).text();
  }

  /**
   * The lines giving a new {@code held} the property {@code accessor} reads, added to {@code
   * layout}: {@code setOnce} where a change makes one, {@code where} saying where that is, and,
   * where {@code constructed}, {@code protect} keeping what its constructor gives it.
   */
  private static RefusalLayout gets(
    final RefusalLayout layout,
    final String held,
    final String accessor,
    final boolean constructed,
    final String where
  ) {
    layout.write(
      ".setOnce(" + accessor + ").using(" + RefusalLayout.UNKNOWN + ")",
      where + "a method of an object of yours, or .from(" + RefusalLayout.UNKNOWN + "), or .to(null)"
    );
    if (constructed) layout.write(".protect(" + accessor + ")", "what new " + held + "() gives it");
    return layout;
  }

  /**
   * A {@code set(written).to(null)} in an updater: what nothing names is not written, so the word
   * would only clear the property on every change.
   */
  public static String toNull(final String field, final String written) {
    return (
      field +
      ": set(" +
      written +
      ").to(null) would clear the property on every change, and a property nothing names is left as it is" +
      "\n  Leave it out to keep what it holds, or clear it in your service"
    );
  }

  /** A primitive property of a sent class, which a change cannot leave out. */
  public static String primitiveSent(final String field, final String path, final String type) {
    return (
      field +
      ": " +
      path +
      " is " +
      article(type) +
      ", so a change cannot leave it out\n  Make it " +
      article(boxed(type))
    );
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
    return (
      field +
      ": " +
      back +
      ", the back-reference " +
      collection +
      " names, has no setter, and nothing else can point an element at its owner or untie one taken out\n  Add " +
      accessors +
      ", or " +
      members
    );
  }

  /**
   * A bean a {@code replace} asks, {@code called}, giving null for {@code path}, a primitive of
   * type {@code type}, which a replace must write.
   */
  public static String nullFromBean(final String field, final String called, final String path, final String type) {
    return (
      field +
      ": " +
      called +
      " gave null for " +
      path +
      ", " +
      article(type) +
      ", which a change must write; nothing was written"
    );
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
    return (
      field +
      ": its code would be " +
      simple +
      ", and the code of " +
      other +
      " is " +
      taken +
      ", one name to a file system that ignores case\n  Rename one of the two fields"
    );
  }

  /** A held property two words write. */
  public static String writtenTwice(final String field, final String accessor) {
    return field + ": two words write " + accessor + "\n  Keep one of them";
  }

  /** A second {@code matching}. */
  public static String matchingTwice(final String field) {
    return field + ": matching(...) is written twice\n  Keep one of them";
  }

  /** A {@code matching} whose held key and sent key can never be equal. */
  public static String keysNeverEqual(
    final String field,
    final String held,
    final String heldType,
    final String sent,
    final String sentType
  ) {
    return (
      field +
      ": matching(" +
      held +
      ") compares " +
      article(heldType) +
      " with " +
      sent +
      ", " +
      article(sentType) +
      ", and the two are never equal" +
      "\n  Name keys of one type, as matching(" +
      held +
      ").from(...)"
    );
  }

  /** A {@code matching} whose sent side names no property of the sent class. */
  public static String keyNotSent(final String field, final String held, final String property, final String sent) {
    return (
      field +
      ": matching(" +
      held +
      ") compares it with " +
      sent +
      "." +
      property +
      ", which " +
      sent +
      " does not have" +
      "\n  Name the sent key, as matching(" +
      held +
      ").from(" +
      sent +
      "::...)"
    );
  }

  /** An {@code each} whose sent class has no property of the collection's name. */
  public static String eachUnsent(final String field, final String word, final String property, final String sent) {
    return (
      field +
      ": " +
      word +
      " reads " +
      property +
      " from " +
      sent +
      ", which has none" +
      "\n  Add " +
      property +
      " to " +
      sent
    );
  }

  /** An {@code each} naming a property that holds no collection. */
  public static String eachNoCollection(final String field, final String word, final String path) {
    return field + ": " + word + " names " + path + ", which holds no collection\n  Name a List or a Set";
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
    return (
      field +
      ": " +
      word +
      " names " +
      mapper +
      ", which changes " +
      mapperHeld +
      " from " +
      mapperSent +
      ", and the collections hold " +
      heldElement +
      " and " +
      sentElement +
      "\n  Name a mapper of " +
      sentElement +
      " to " +
      heldElement
    );
  }

  /**
   * An {@code update} reaching an {@code each} whose mapper has no {@code matching}, so a sent
   * element cannot be told from a new one; {@code line} is the word to add.
   */
  public static String eachUnmatched(final String field, final String word, final String mapper, final String line) {
    return (
      field +
      ": update cannot tell which held element each one " +
      word +
      " sends is, since " +
      mapper +
      " has no matching(...); nothing was written" +
      (line != null
        ? "\n  Add " + line + " to " + mapper
        : "\n  Add a matching(...) to " +
          mapper +
          " naming the property that tells two of its elements apart, or call replace, which writes every" +
          " element anew")
    );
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
    return (
      field +
      ": " +
      word +
      " names a mapper of " +
      element +
      ", whose properties a change does not write one by one" +
      (fits
        ? "\n  Take out the each, and " + path + " is written from " + sentPath + " as values"
        : "\n  Make " + path + " and " + sentPath + " hold one class, and take out the each")
    );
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
    return (field + ": " + path + " holds two " + element + " whose " + key + " is " + value + "; nothing was written");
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
    return (
      field +
      ": " +
      path +
      " holds no collection a change can write into, and there is no " +
      setter +
      "(...) to give it one; nothing was written"
    );
  }

  /**
   * A held collection a change cannot write where it is, which no new collection may replace, with
   * no {@code method} to add or take out an element.
   */
  public static String notReplaceable(final String field, final String path, final String method) {
    final var element = method.startsWith("remove") ? method.substring(6) : method.substring(3);
    return (
      field +
      ": " +
      path +
      " is a collection a change cannot write where it is, and a persistence provider tracks it, so no new one" +
      " replaces it; " +
      (method.startsWith("remove") ? "taking out " : "adding ") +
      article(element) +
      " needs " +
      method +
      "(" +
      element +
      "); nothing was written"
    );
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
    return (
      field +
      ": " +
      path +
      " refers to " +
      article(entity) +
      (identifier == null
        ? ", whose identifier has several properties, and a change refers to one by a single value"
        : ", and " +
          sentPath +
          ", " +
          article(sentType) +
          ", is not its " +
          identifier +
          ", " +
          article(identifierType)) +
      "\n  Send the " +
      (identifier == null ? "identifier" : identifier) +
      " of the " +
      entity +
      (protect == null ? "" : ", or " + protect)
    );
  }

  /** A type name with its article, as a refusal reads it: {@code an Integer}, {@code a String}. */
  static String article(final String type) {
    if (type.isEmpty()) return type;
    final var first = Character.toLowerCase(type.charAt(0));
    return ("aeiou".indexOf(first) >= 0 ? "an " : "a ") + type;
  }
}

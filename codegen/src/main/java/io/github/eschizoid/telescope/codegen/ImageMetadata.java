package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import javax.tools.StandardLocation;

/**
 * The reachability metadata a native image needs for the chains and updaters of one compilation,
 * written under {@code META-INF/native-image/io.github.eschizoid/telescope-codegen/<name>/}. {@code
 * <name>} is the processor option {@value #OPTION} where it is set, else the named module holding
 * every class that declares a chain, else a hash of the names of those classes, so two compilations
 * packed into one jar keep their own files.
 *
 * <p>{@code reflect-config.json} registers, whole, what a conversion opens: the two classes of each
 * chain; below them each pair of properties of one name whose classes differ, and each pair a
 * {@code set(...).from(...)} word converts, from the type its last step gives into the property's,
 * through the elements of a collection, the values of a map and the content of an optional, and the
 * cases of sealed types, with the enums on either side, the superclasses of each and a builder a
 * static {@code builder()} gives; and every class a method reference or class literal of the chain
 * names, with the class declaring the method a reference reads; the other classes a reference's
 * signature names, by name alone; and, for an updater, each class a property of the class it writes
 * into holds that has a collection of that class, whose back-reference {@code explain()} reads. A
 * class handed across unchanged, of one class on both sides, is not opened and is not registered,
 * but where an updater writes it, which reads it to decide whether to write it property by
 * property; a class of the JDK is registered by name alone. {@code serialization-config.json}
 * registers each declaring class for lambda serialization, which reading back a method reference it
 * wrote needs.
 */
final class ImageMetadata {

  /** The folder every compilation's files are written below. */
  static final String FOLDER = "META-INF/native-image/io.github.eschizoid/telescope-codegen/";

  /** The processor option naming the folder this compilation's files are written in. */
  static final String OPTION = "telescope.module";

  private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

  /** A pair a chain converts, by the canonical names of its classes, and its renamed properties. */
  private record Pair(String source, String target, Map<String, String> renames) {}

  private final ProcessingEnvironment env;
  private final Set<String> holders = new TreeSet<>();
  private final Set<Pair> pairs = new LinkedHashSet<>();
  private final Set<String> named = new TreeSet<>();
  // The classes a method reference's signature names, which reading the reference back loads by
  // name.
  private final Set<String> loaded = new TreeSet<>();
  // The classes updaters write into, whose owners explain() reads for the collection that sets a
  // back-reference.
  private final Set<String> held = new TreeSet<>();
  // Whether the pair being walked is one an updater writes, which decides, by reading it, whether a
  // class of the application held on both sides is written property by property.
  private boolean updating;
  // What a set(...).from(...) word converts: the type its last step gives and the property's.
  private final List<TypeMirror[]> words = new ArrayList<>();

  ImageMetadata(final ProcessingEnvironment env) {
    this.env = env;
  }

  /**
   * Records the chain {@code field} holds between {@code source} and {@code target}, whose target
   * properties named in {@code renames} read the source property each maps to: its declaring class,
   * its pair, and the classes its initializer names.
   */
  void chain(
    final VariableElement field,
    final TypeMirror source,
    final TypeMirror target,
    final Map<String, String> renames
  ) {
    final var holder = (TypeElement) field.getEnclosingElement();
    holders.add(holder.getQualifiedName().toString());
    pair(source, target, renames);
    final Trees trees;
    try {
      trees = Trees.instance(env);
    } catch (final IllegalArgumentException noTreeApi) {
      return;
    }
    if (!(trees.getTree(field) instanceof VariableTree variable) || variable.getInitializer() == null) return;
    final var unit = trees.getPath(field).getCompilationUnit();
    new TreeScanner<Void, Void>() {
      @Override
      public Void visitMemberReference(final MemberReferenceTree node, final Void unused) {
        name(trees, unit, node.getQualifierExpression(), holder);
        if (elementAt(trees, unit, node) instanceof ExecutableElement method) {
          named.add(((TypeElement) method.getEnclosingElement()).getQualifiedName().toString());
          signature(method.getReturnType());
          for (final var parameter : method.getParameters()) signature(parameter.asType());
        }
        return super.visitMemberReference(node, unused);
      }

      @Override
      public Void visitMethodInvocation(final MethodInvocationTree node, final Void unused) {
        word(trees, unit, node);
        return super.visitMethodInvocation(node, unused);
      }

      @Override
      public Void visitMemberSelect(final MemberSelectTree node, final Void unused) {
        if (node.getIdentifier().contentEquals("class")) name(trees, unit, node.getExpression(), holder);
        return super.visitMemberSelect(node, unused);
      }
    }
      .scan(variable.getInitializer(), null);
  }

  /**
   * Records that {@code type} is the class an updater writes into, whose explanation reads, for
   * each property holding another class, whether that class has a collection of {@code type}.
   */
  void held(final TypeMirror type) {
    if (typeOf(type) instanceof TypeElement found) held.add(found.getQualifiedName().toString());
  }

  /** Records a pair a word of a chain converts, as the elements of a collection it changes. */
  void pair(final TypeMirror source, final TypeMirror target, final Map<String, String> renames) {
    final var types = env.getTypeUtils();
    if (
      types.asElement(types.erasure(source)) instanceof TypeElement from &&
      types.asElement(types.erasure(target)) instanceof TypeElement to
    ) {
      pairs.add(new Pair(from.getQualifiedName().toString(), to.getQualifiedName().toString(), Map.copyOf(renames)));
    }
  }

  /**
   * Records what {@code call} converts where it is a {@code from} following a {@code set} of one
   * method reference and ends in a method reference, as javac typed both: the type the last step
   * gives, and the type of the property the word fills.
   */
  private void word(final Trees trees, final CompilationUnitTree unit, final MethodInvocationTree call) {
    if (
      !(call.getMethodSelect() instanceof MemberSelectTree select) ||
      !select.getIdentifier().contentEquals("from") ||
      call.getArguments().isEmpty() ||
      !(select.getExpression() instanceof MethodInvocationTree set) ||
      !(set.getMethodSelect() instanceof MemberSelectTree setName) ||
      !setName.getIdentifier().contentEquals("set") ||
      set.getArguments().size() != 1 ||
      !(set.getArguments().getFirst() instanceof MemberReferenceTree property) ||
      !(call.getArguments().getLast() instanceof MemberReferenceTree last)
    ) return;
    if (
      elementAt(trees, unit, property) instanceof ExecutableElement written &&
      elementAt(trees, unit, last) instanceof ExecutableElement step &&
      step.getReturnType().getKind() != TypeKind.VOID
    ) words.add(new TypeMirror[] { step.getReturnType(), written.getReturnType() });
  }

  /** Adds to {@link #loaded} each class {@code type} names, its type arguments' included. */
  private void signature(final TypeMirror type) {
    switch (type) {
      case ArrayType array -> signature(array.getComponentType());
      case WildcardType wildcard -> {
        if (wildcard.getExtendsBound() != null) signature(wildcard.getExtendsBound());
        if (wildcard.getSuperBound() != null) signature(wildcard.getSuperBound());
      }
      case DeclaredType declared -> {
        loaded.add(((TypeElement) declared.asElement()).getQualifiedName().toString());
        for (final var argument : declared.getTypeArguments()) signature(argument);
      }
      default -> {
      }
    }
  }

  /** Adds the class a type name in the chain names, typed where javac typed it, else looked up. */
  private void name(
    final Trees trees,
    final CompilationUnitTree unit,
    final ExpressionTree tree,
    final TypeElement holder
  ) {
    if (!(tree instanceof IdentifierTree) && !(tree instanceof MemberSelectTree)) return;
    final var typed = elementAt(trees, unit, tree);
    final var type =
      typed instanceof TypeElement found
        ? found
        : ScopedTypes.resolve(env.getElementUtils(), unit, tree.toString(), holder);
    if (type != null) named.add(type.getQualifiedName().toString());
  }

  private static Element elementAt(final Trees trees, final CompilationUnitTree unit, final ExpressionTree tree) {
    final var path = TreePath.getPath(unit, tree);
    return path == null ? null : trees.getElement(path);
  }

  /** Writes the two files for every chain recorded, and forgets them. */
  void write() {
    if (holders.isEmpty()) return;
    final var whole = new TreeMap<String, Boolean>();
    final var seen = new HashSet<String>();
    for (final var pair : pairs) {
      final var source = env.getElementUtils().getTypeElement(pair.source());
      final var target = env.getElementUtils().getTypeElement(pair.target());
      if (source == null || target == null) continue;
      open(source, whole);
      open(target, whole);
      updating = held.contains(pair.target());
      walk(source.asType(), target.asType(), pair.renames(), whole, seen);
    }
    updating = false;
    for (final var word : words) converted(word[0], word[1], whole, seen);
    for (final var name : held) owners(name, whole);
    for (final var name : named) {
      final var type = env.getElementUtils().getTypeElement(name);
      if (type == null) continue;
      if (jdk(type)) whole.putIfAbsent(binaryName(type), false);
      else open(type, whole);
    }
    for (final var name : loaded) {
      final var type = env.getElementUtils().getTypeElement(name);
      if (type != null && !jdk(type)) whole.putIfAbsent(binaryName(type), false);
    }
    final var capturing = new TreeSet<String>();
    for (final var holder : holders) {
      final var type = env.getElementUtils().getTypeElement(holder);
      if (type == null) continue;
      capturing.add(binaryName(type));
      whole.putIfAbsent(binaryName(type), false);
    }
    final var folder = FOLDER + folderName(capturing) + "/";
    final var reflect = new StringBuilder("[");
    var first = true;
    for (final var entry : whole.entrySet()) {
      reflect.append(first ? "\n" : ",\n").append("  {\"name\": \"").append(entry.getKey()).append('"');
      if (entry.getValue()) {
        reflect.append(
          ", \"allDeclaredConstructors\": true, \"allDeclaredMethods\": true, \"allDeclaredFields\": true"
        );
      }
      reflect.append('}');
      first = false;
    }
    reflect.append("\n]\n");
    final var serialization = new StringBuilder("{\n  \"types\": [],\n  \"lambdaCapturingTypes\": [");
    first = true;
    for (final var name : capturing) {
      serialization.append(first ? "\n" : ",\n").append("    {\"name\": \"").append(name).append("\"}");
      first = false;
    }
    serialization.append("\n  ],\n  \"proxies\": []\n}\n");
    resource(folder + "reflect-config.json", reflect.toString());
    resource(folder + "serialization-config.json", serialization.toString());
    holders.clear();
    pairs.clear();
    named.clear();
    words.clear();
    loaded.clear();
    held.clear();
  }

  /**
   * The folder this compilation's files go in: the option where it is set, else the one named
   * module holding every class in {@code capturing}, else a hash of their names.
   */
  private String folderName(final Set<String> capturing) {
    final var option = env.getOptions().get(OPTION);
    if (option != null && NAME.matcher(option).matches()) return option;
    if (option != null) {
      env
        .getMessager()
        .printMessage(
          Diagnostic.Kind.WARNING,
          "-A" +
            OPTION +
            "=" +
            option +
            " is not a name of letters, digits, '.', '_' and '-'; the native-image" +
            " metadata is written under a hash of the classes declaring the chains instead"
        );
    }
    final var modules = new HashSet<String>();
    for (final var holder : holders) {
      final var type = env.getElementUtils().getTypeElement(holder);
      final var module = type == null ? null : env.getElementUtils().getModuleOf(type);
      modules.add(module == null || module.isUnnamed() ? "" : module.getQualifiedName().toString());
    }
    if (modules.size() == 1 && !modules.contains("")) return modules.iterator().next();
    return digest(capturing);
  }

  /**
   * Opens each pair of properties of one name, or of a name {@code renames} maps to, of {@code
   * source} and {@code target}, and of the cases of each where both are sealed.
   */
  private void walk(
    final TypeMirror source,
    final TypeMirror target,
    final Map<String, String> renames,
    final TreeMap<String, Boolean> whole,
    final Set<String> seen
  ) {
    final var from = typeOf(source);
    final var to = typeOf(target);
    if (
      from == null ||
      to == null ||
      !seen.add(from.getQualifiedName() + (updating ? "=>" : "->") + to.getQualifiedName())
    ) return;
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    if (!from.getPermittedSubclasses().isEmpty() || !to.getPermittedSubclasses().isEmpty()) {
      final var cases = new HashMap<String, TypeMirror>();
      for (final var permitted : from.getPermittedSubclasses()) {
        openAll(permitted, whole);
        cases.put(env.getTypeUtils().asElement(permitted).getSimpleName().toString(), permitted);
      }
      for (final var permitted : to.getPermittedSubclasses()) {
        openAll(permitted, whole);
        final var match = cases.get(env.getTypeUtils().asElement(permitted).getSimpleName().toString());
        if (match != null) walk(match, permitted, Map.of(), whole, seen);
      }
    }
    final var sourceProperties = new HashMap<String, TypeMirror>();
    for (final var property : props.properties(from.asType())) sourceProperties.put(property.name(), property.member());
    for (final var property : props.properties(to.asType())) {
      final var read = sourceProperties.get(renames.getOrDefault(property.name(), property.name()));
      if (read != null) converted(read, property.member(), whole, seen);
    }
  }

  /**
   * Opens what converting a value of {@code source} into one of {@code target} opens: nothing where
   * the two are one class, the elements where both are containers of the JDK, else the classes of
   * both and the pairs below them.
   */
  private void converted(
    final TypeMirror written,
    final TypeMirror into,
    final TreeMap<String, Boolean> whole,
    final Set<String> seen
  ) {
    final var source = bound(written);
    final var target = bound(into);
    if (source == null || target == null) return;
    final var types = env.getTypeUtils();
    if (source instanceof ArrayType from && target instanceof ArrayType to) {
      converted(from.getComponentType(), to.getComponentType(), whole, seen);
      return;
    }
    if (types.isSameType(types.erasure(source), types.erasure(target))) {
      if (
        source instanceof DeclaredType from &&
        target instanceof DeclaredType to &&
        jdk((TypeElement) from.asElement()) &&
        from.getTypeArguments().size() == to.getTypeArguments().size()
      ) {
        for (var i = 0; i < from.getTypeArguments().size(); i++) {
          converted(from.getTypeArguments().get(i), to.getTypeArguments().get(i), whole, seen);
        }
      } else if (updating && typeOf(target) instanceof TypeElement same && !jdk(same)) {
        open(same, whole);
        walk(source, target, Map.of(), whole, seen);
      }
      return;
    }
    if (source instanceof DeclaredType from && target instanceof DeclaredType to) {
      final var fromArguments = from.getTypeArguments();
      final var toArguments = to.getTypeArguments();
      if (
        jdk((TypeElement) from.asElement()) &&
        jdk((TypeElement) to.asElement()) &&
        !fromArguments.isEmpty() &&
        fromArguments.size() == toArguments.size()
      ) {
        for (var i = 0; i < fromArguments.size(); i++) converted(fromArguments.get(i), toArguments.get(i), whole, seen);
        return;
      }
    }
    final var from = typeOf(source);
    final var to = typeOf(target);
    if (from != null) open(from, whole);
    if (to != null) open(to, whole);
    if (from != null && to != null) walk(source, target, Map.of(), whole, seen);
  }

  /**
   * The type a wildcard is bounded by, the type itself for any other, or null for an unbounded one.
   */
  private static TypeMirror bound(final TypeMirror type) {
    if (type instanceof WildcardType wildcard) return wildcard.getExtendsBound();
    return type.getKind() == TypeKind.TYPEVAR ? null : type;
  }

  /**
   * Opens each class a property of {@code name} holds that has a property holding a collection of
   * {@code name}: the owner whose collection may set the property as a back-reference.
   */
  private void owners(final String name, final TreeMap<String, Boolean> whole) {
    final var type = env.getElementUtils().getTypeElement(name);
    if (type == null) return;
    final var props = new MirrorProps(env.getTypeUtils(), env.getElementUtils());
    final var types = env.getTypeUtils();
    for (final var property : props.properties(type.asType())) {
      final var owner = typeOf(property.member());
      if (owner == null || jdk(owner)) continue;
      for (final var collection : props.properties(owner.asType())) {
        if (
          collection.member() instanceof DeclaredType listed &&
          jdk((TypeElement) listed.asElement()) &&
          listed
            .getTypeArguments()
            .stream()
            .anyMatch(argument -> types.isSameType(types.erasure(argument), types.erasure(type.asType())))
        ) {
          open(owner, whole);
          break;
        }
      }
    }
  }

  /** Opens {@code type} and, where it is sealed, every case below it. */
  private void openAll(final TypeMirror type, final TreeMap<String, Boolean> whole) {
    final var element = typeOf(type);
    if (element == null) return;
    open(element, whole);
    for (final var permitted : element.getPermittedSubclasses()) openAll(permitted, whole);
  }

  /**
   * Registers {@code type} whole, unless it is a class of the JDK, with its superclasses and the
   * builder a static {@code builder()} gives.
   */
  private void open(final TypeElement type, final TreeMap<String, Boolean> whole) {
    if (jdk(type) || Boolean.TRUE.equals(whole.get(binaryName(type)))) return;
    whole.put(binaryName(type), true);
    if (typeOf(type.getSuperclass()) instanceof TypeElement superclass) open(superclass, whole);
    for (final var permitted : type.getPermittedSubclasses()) {
      if (typeOf(permitted) instanceof TypeElement found) open(found, whole);
    }
    for (final var method : ElementFilter.methodsIn(type.getEnclosedElements())) {
      if (
        method.getModifiers().contains(Modifier.STATIC) &&
        method.getSimpleName().contentEquals("builder") &&
        method.getParameters().isEmpty() &&
        typeOf(method.getReturnType()) instanceof TypeElement builder
      ) open(builder, whole);
    }
  }

  /** The class {@code type} names, or null for a primitive, an array or a type variable. */
  private TypeElement typeOf(final TypeMirror type) {
    if (type == null || type.getKind() != TypeKind.DECLARED) return null;
    final var element = env.getTypeUtils().asElement(type);
    return element instanceof TypeElement found && found.getKind() != ElementKind.ANNOTATION_TYPE ? found : null;
  }

  /** Whether {@code type} is a class of the JDK, which an image registers by name alone. */
  private boolean jdk(final TypeElement type) {
    final var module = env.getElementUtils().getModuleOf(type);
    if (module != null && !module.isUnnamed()) {
      final var name = module.getQualifiedName().toString();
      if (name.startsWith("java.") || name.startsWith("jdk.")) return true;
    }
    final var name = type.getQualifiedName().toString();
    return name.startsWith("java.") || name.startsWith("jdk.") || name.startsWith("sun.");
  }

  private String binaryName(final TypeElement type) {
    return env.getElementUtils().getBinaryName(type).toString();
  }

  /** The first sixteen hexadecimal digits of the SHA-256 of {@code names}, one per line. */
  private static String digest(final Set<String> names) {
    try {
      final var bytes = MessageDigest.getInstance("SHA-256").digest(
        String.join("\n", names).getBytes(StandardCharsets.UTF_8)
      );
      return HexFormat.of().formatHex(bytes, 0, 8);
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required of every Java platform", e);
    }
  }

  private void resource(final String path, final String text) {
    try {
      final var file = env.getFiler().createResource(StandardLocation.CLASS_OUTPUT, "", path);
      try (final var out = file.openWriter()) {
        out.write(text);
      }
    } catch (final IOException e) {
      env
        .getMessager()
        .printMessage(
          Diagnostic.Kind.ERROR,
          "Failed to write the native-image metadata " + path + ": " + e.getMessage()
        );
    }
  }
}

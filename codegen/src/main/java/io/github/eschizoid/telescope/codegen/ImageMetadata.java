package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.annotation.processing.ProcessingEnvironment;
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
 * written under {@code META-INF/native-image/io.github.eschizoid/telescope-codegen/<hash>/}, where
 * {@code <hash>} is taken from the names of the classes declaring them, so two compilations on one
 * path, as in a jar holding several modules, each keep their own files.
 *
 * <p>{@code reflect-config.json} registers, whole, every record, bean, enum and sealed case the two
 * classes of each chain reach through their fields, getters, setters, builders, supertypes and
 * permitted subclasses, and every class a method reference or class literal of the chain names; a
 * class of the JDK is registered by name alone, and is not walked into. {@code
 * serialization-config.json} registers each declaring class for lambda serialization, which reading
 * back a method reference it wrote needs.
 */
final class ImageMetadata {

  /** The folder every compilation's files are written below. */
  static final String FOLDER = "META-INF/native-image/io.github.eschizoid/telescope-codegen/";

  private final ProcessingEnvironment env;
  private final Set<String> holders = new TreeSet<>();
  private final Set<String> roots = new TreeSet<>();
  private final Set<String> named = new TreeSet<>();

  ImageMetadata(final ProcessingEnvironment env) {
    this.env = env;
  }

  /**
   * Records the chain {@code field} holds between {@code source} and {@code target}: its declaring
   * class, its two classes, and the classes its initializer names.
   */
  void chain(final VariableElement field, final TypeMirror source, final TypeMirror target) {
    final var holder = (TypeElement) field.getEnclosingElement();
    holders.add(holder.getQualifiedName().toString());
    for (final var side : List.of(source, target)) {
      if (env.getTypeUtils().asElement(env.getTypeUtils().erasure(side)) instanceof TypeElement type) {
        roots.add(type.getQualifiedName().toString());
      }
    }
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
        name(node.getQualifierExpression());
        return super.visitMemberReference(node, unused);
      }

      @Override
      public Void visitMemberSelect(final MemberSelectTree node, final Void unused) {
        if (node.getIdentifier().contentEquals("class")) name(node.getExpression());
        return super.visitMemberSelect(node, unused);
      }

      private void name(final ExpressionTree tree) {
        if (!(tree instanceof IdentifierTree) && !(tree instanceof MemberSelectTree)) return;
        final var type = ScopedTypes.resolve(env.getElementUtils(), unit, tree.toString(), holder);
        if (type != null) named.add(type.getQualifiedName().toString());
      }
    }
      .scan(variable.getInitializer(), null);
  }

  /** Writes the two files for every chain recorded, and forgets them. */
  void write() {
    if (holders.isEmpty()) return;
    final var whole = new TreeMap<String, Boolean>();
    final var walked = new TreeSet<String>();
    for (final var root : roots) {
      final var type = env.getElementUtils().getTypeElement(root);
      if (type != null) walk(type.asType(), whole, walked);
    }
    for (final var name : named) {
      final var type = env.getElementUtils().getTypeElement(name);
      if (type != null) whole.putIfAbsent(binaryName(type), !jdk(type));
    }
    final var capturing = new TreeSet<String>();
    for (final var holder : holders) {
      final var type = env.getElementUtils().getTypeElement(holder);
      if (type == null) continue;
      capturing.add(binaryName(type));
      whole.putIfAbsent(binaryName(type), false);
    }
    final var folder = FOLDER + digest(capturing) + "/";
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
    roots.clear();
    named.clear();
  }

  /**
   * Adds {@code type}'s class to {@code whole} and walks every class it reaches, unless it is a
   * class of the JDK, whose type arguments alone are walked.
   */
  private void walk(final TypeMirror type, final TreeMap<String, Boolean> whole, final Set<String> walked) {
    switch (type) {
      case ArrayType array -> walk(array.getComponentType(), whole, walked);
      case WildcardType wildcard -> {
        if (wildcard.getExtendsBound() != null) walk(wildcard.getExtendsBound(), whole, walked);
      }
      case DeclaredType declared -> {
        for (final var argument : declared.getTypeArguments()) walk(argument, whole, walked);
        final var element = (TypeElement) declared.asElement();
        if (jdk(element) || !walked.add(binaryName(element))) return;
        whole.put(binaryName(element), true);
        walk(element.getSuperclass(), whole, walked);
        for (final var implemented : element.getInterfaces()) walk(implemented, whole, walked);
        for (final var permitted : element.getPermittedSubclasses()) walk(permitted, whole, walked);
        for (final var field : ElementFilter.fieldsIn(element.getEnclosedElements())) {
          if (!field.getModifiers().contains(Modifier.STATIC)) walk(field.asType(), whole, walked);
        }
        for (final var method : ElementFilter.methodsIn(element.getEnclosedElements()))
          walkMethod(method, whole, walked);
      }
      default -> {
      }
    }
  }

  /**
   * Walks what a public method of a class gives or takes as a property: a getter's result, a
   * setter's or an adder's argument, and the builder a static {@code builder()} gives.
   */
  private void walkMethod(
    final ExecutableElement method,
    final TreeMap<String, Boolean> whole,
    final Set<String> walked
  ) {
    if (!method.getModifiers().contains(Modifier.PUBLIC)) return;
    final var parameters = method.getParameters();
    if (method.getModifiers().contains(Modifier.STATIC)) {
      if (method.getSimpleName().contentEquals("builder") && parameters.isEmpty()) {
        walk(method.getReturnType(), whole, walked);
      }
      return;
    }
    if (parameters.isEmpty() && method.getReturnType().getKind() != TypeKind.VOID) {
      walk(method.getReturnType(), whole, walked);
    } else if (parameters.size() == 1) walk(parameters.getFirst().asType(), whole, walked);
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

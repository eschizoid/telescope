package io.github.eschizoid.telescope.codegen;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.Trees;
import io.github.eschizoid.telescope.internal.pairing.PairingMessages;
import java.util.ArrayDeque;
import java.util.List;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;

/**
 * What the bridge processor decides about a {@code compute} row's method reference, so it refuses
 * the same rows in the same words as the runtime path.
 *
 * <p>Java binds a reference fitting both a supplier and a function of the source to the {@code
 * compute} overload whose parameter extends both, as the supplier. Where the reference's name also
 * has a form taking the source, that form is the one the row never reaches. A reference bound to
 * the overload taking a function of the source is called on the source, so the class it takes must
 * be the source's or a type the source extends.
 */
final class ComputeForms {

  private ComputeForms() {}

  /**
   * {@code arg} without the parentheses and casts written around it. Each leaves the value
   * unchanged, so the row is handed what is written inside them, and a cast gives a method
   * reference or a lambda inside it the cast's type as the one it implements.
   */
  static ExpressionTree unwrapped(final ExpressionTree arg) {
    var at = arg;
    while (true) {
      if (at instanceof ParenthesizedTree parenthesized) at = parenthesized.getExpression();
      else if (at instanceof TypeCastTree cast) at = cast.getExpression();
      else return at;
    }
  }

  /**
   * The refusal of a function of the source whose type at the call, {@code function}, takes a class
   * {@code source} is not, or null. The class taken is the functional interface's first type
   * argument as the call inferred it, which is what the runtime path reads from the function's
   * instantiation. {@code method} is the method or constructor a reference names, which {@code
   * unbound} says is called on the value it is handed, and null for a lambda.
   */
  static String offSourceRefusal(
    final Types types,
    final TypeMirror function,
    final ExecutableElement method,
    final boolean unbound,
    final TypeElement source,
    final TypeElement target,
    final String property
  ) {
    final var taken = takenBy(types, function);
    if (taken == null || types.isAssignable(types.erasure(source.asType()), taken)) return null;
    return PairingMessages.computeFunctionOffSource(
      source.getSimpleName().toString(),
      target.getSimpleName().toString(),
      property,
      method == null ? "a lambda" : referenceName(types, method, unbound, taken),
      shownName(types, taken)
    );
  }

  /**
   * The erased class a function whose type is {@code function} takes: the type's first type
   * argument, which the call's inference fixes; null where the type has none.
   */
  private static TypeMirror takenBy(final Types types, final TypeMirror function) {
    if (!(function instanceof DeclaredType declared) || declared.getTypeArguments().isEmpty()) return null;
    return types.erasure(declared.getTypeArguments().get(0));
  }

  /**
   * A function written as a reference to {@code method} as a message names it: an unbound instance
   * method by the class it is applied to, {@code taken}, and any other method or constructor by the
   * class declaring it ({@code Names::full}, {@code Wrapped::new}), as the runtime path names the
   * function from its {@code SerializedLambda}.
   */
  static String referenceName(
    final Types types,
    final ExecutableElement method,
    final boolean unbound,
    final TypeMirror taken
  ) {
    final var constructor = method.getKind() == ElementKind.CONSTRUCTOR;
    final var owner = unbound ? shownName(types, taken) : method.getEnclosingElement().getSimpleName().toString();
    return owner + "::" + (constructor ? "new" : method.getSimpleName());
  }

  /** The simple name of the class {@code erased} names. */
  static String shownName(final Types types, final TypeMirror erased) {
    return types.asElement(erased).getSimpleName().toString();
  }

}

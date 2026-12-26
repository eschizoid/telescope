package io.github.eschizoid.telescope.internal;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Function;

/**
 * A {@code (Object) -> Object} handle as a {@link Function} that, once it is called often, calls
 * the handle as a constant, so the JIT compiles the handle's whole composition into the caller
 * wherever it inlines {@code apply}. A handle held in a field of an ordinary object is no constant
 * to the JIT: each call enters the handle out of line, and nothing the handle builds is optimised
 * together with the code that uses it.
 *
 * <p>On a stock JVM the constant call is an instance of a hidden class of its own, defined from the
 * class file of {@link HandleFunction} with the handle as its class data, the first time the
 * function has been called {@value #CALLS_BEFORE_CONSTANT} times; a function called fewer times
 * defines none. Inside a native image, where no class can be defined at run time, the function
 * calls the handle as it is, as {@link MhAccessors} builds every accessor there.
 */
final class HandleFunctions {

  /**
   * How many calls a function makes through the handle as it is before it calls it as a constant.
   */
  static final int CALLS_BEFORE_CONSTANT = 256;

  /** The class file every constant call's hidden class is defined from. */
  private static final byte[] CLASS_FILE = NativeImage.IN_IMAGE ? null : classFile();

  private HandleFunctions() {}

  /**
   * {@code handle}, of type {@code (Object) -> Object} and throwing only unchecked exceptions, as a
   * function.
   */
  static Function<Object, Object> of(final MethodHandle handle) {
    final var exact = handle.asType(MethodType.methodType(Object.class, Object.class));
    return NativeImage.IN_IMAGE ? value -> invoke(exact, value) : new Tiered(exact);
  }

  /** Throws {@code e} as it is, a checked exception included, which the compiler cannot see. */
  @SuppressWarnings("unchecked")
  private static <T extends Throwable> RuntimeException thrownAsItIs(final Throwable e) throws T {
    throw (T) e;
  }

  /**
   * {@code value} handed to {@code handle}, of type {@code (Object) -> Object}, its failure as it
   * is.
   */
  private static Object invoke(final MethodHandle handle, final Object value) {
    try {
      return (Object) handle.invokeExact(value);
    } catch (final Throwable failure) {
      throw HandleFunctions.<RuntimeException>thrownAsItIs(failure);
    }
  }

  /**
   * A function calling its handle as it is until it has been called {@link #CALLS_BEFORE_CONSTANT}
   * times, then through the constant call it defines then, where one can be defined. Two threads
   * may each define one; either answers alike, so the race only costs a class.
   */
  private static final class Tiered implements Function<Object, Object> {

    private final MethodHandle handle;
    private Function<Object, Object> constant;
    private int calls;

    Tiered(final MethodHandle handle) {
      this.handle = handle;
    }

    @Override
    public Object apply(final Object value) {
      final var known = constant;
      if (known != null) return known.apply(value);
      if (++calls == CALLS_BEFORE_CONSTANT) constant = constant(handle);
      return invoke(handle, value);
    }
  }

  /**
   * The constant call of {@code handle}, of type {@code (Object) -> Object}, or null where no class
   * can be defined for it, so the function goes on calling the handle as it is.
   */
  @SuppressWarnings("unchecked")
  private static Function<Object, Object> constant(final MethodHandle handle) {
    if (CLASS_FILE == null) return null;
    try {
      final var defined = MethodHandles.lookup().defineHiddenClassWithClassData(CLASS_FILE, handle, true);
      return (Function<Object, Object>) defined
        .findConstructor(defined.lookupClass(), MethodType.methodType(void.class))
        .invoke();
    } catch (final VirtualMachineError fatal) {
      throw fatal;
    } catch (final Throwable failure) {
      return null;
    }
  }

  /** The class file of {@link HandleFunction}, or null where its class loader cannot read it. */
  private static byte[] classFile() {
    try (final var in = HandleFunctions.class.getResourceAsStream(HandleFunction.class.getSimpleName() + ".class")) {
      return in == null ? null : in.readAllBytes();
    } catch (final IOException e) {
      return null;
    }
  }
}

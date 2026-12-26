package io.github.eschizoid.telescope.internal;

import java.lang.constant.ConstantDescs;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.function.Function;

/**
 * The class each function {@link HandleFunctions} makes is a hidden copy of, defined with a handle
 * as its class data: {@code apply} calls that handle, held in a static final field, so the JIT
 * treats it as a constant. This class itself has no class data and is never instantiated; loaded as
 * it is, its handle is null.
 */
final class HandleFunction implements Function<Object, Object> {

  private static final MethodHandle HANDLE = classData();

  HandleFunction() {}

  /** The handle the class was defined with, or null for this class, which was defined with none. */
  private static MethodHandle classData() {
    try {
      return MethodHandles.classData(MethodHandles.lookup(), ConstantDescs.DEFAULT_NAME, MethodHandle.class);
    } catch (final IllegalAccessException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  @Override
  public Object apply(final Object value) {
    try {
      return (Object) HANDLE.invokeExact(value);
    } catch (final RuntimeException | Error unchecked) {
      throw unchecked;
    } catch (final Throwable checked) {
      throw new IllegalStateException(checked);
    }
  }
}

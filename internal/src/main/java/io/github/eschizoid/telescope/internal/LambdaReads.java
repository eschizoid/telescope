package io.github.eschizoid.telescope.internal;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serializable;
import java.lang.invoke.MethodHandleInfo;
import java.lang.invoke.SerializedLambda;
import java.lang.reflect.InaccessibleObjectException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The methods a lambda of one parameter calls on that parameter, read from the class file that
 * holds its body: {@code r -> LocalDate.parse(r.birthDate().trim())} calls {@code birthDate}. Only
 * a call taking no argument made directly on the parameter counts, so {@code r.address().city()}
 * calls {@code address}. Unknown, as null, where the class file cannot be read, as inside a native
 * image, and for a method reference.
 */
public final class LambdaReads {

  private LambdaReads() {}

  private static final Map<String, List<String>> KNOWN = new ConcurrentHashMap<>();
  private static final List<String> UNKNOWN = List.of("");

  /**
   * The names of the methods taking no argument that {@code lambda}, a lambda whose last parameter
   * is the value it is handed, calls on that value, each once, in the order its body first calls
   * them; null where its body cannot be read.
   */
  public static List<String> calledOnParameter(final Serializable lambda) {
    final SerializedLambda serialized;
    try {
      final var writeReplace = lambda.getClass().getDeclaredMethod("writeReplace");
      writeReplace.setAccessible(true);
      serialized = (SerializedLambda) writeReplace.invoke(lambda);
    } catch (final ReflectiveOperationException | InaccessibleObjectException | SecurityException e) {
      return null;
    }
    if (!serialized.getImplMethodName().startsWith("lambda$")) return null;
    final var key =
      serialized.getImplClass() + "#" + serialized.getImplMethodName() + serialized.getImplMethodSignature();
    final var known = KNOWN.computeIfAbsent(key, unused -> read(lambda.getClass(), serialized));
    return known == UNKNOWN ? null : known;
  }

  private static List<String> read(final Class<?> lambdaClass, final SerializedLambda serialized) {
    final byte[] bytes;
    try (InputStream in = lambdaClass.getResourceAsStream("/" + serialized.getImplClass() + ".class")) {
      if (in == null) return UNKNOWN;
      bytes = in.readAllBytes();
    } catch (final IOException | RuntimeException e) {
      return UNKNOWN;
    }
    final var sizes = slotSizes(serialized.getImplMethodSignature());
    if (sizes.length == 0) return UNKNOWN;
    // The value is the last parameter; a lambda capturing its enclosing instance is an instance
    // method, whose slot 0 holds that instance.
    var slot = serialized.getImplMethodKind() == MethodHandleInfo.REF_invokeStatic ? 0 : 1;
    for (var i = 0; i < sizes.length - 1; i++) slot += sizes[i];
    try {
      final var code = code(bytes, serialized.getImplMethodName(), serialized.getImplMethodSignature());
      return code == null ? UNKNOWN : called(code.bytecode(), code.pool(), slot);
    } catch (final IOException | RuntimeException e) {
      return UNKNOWN;
    }
  }

  /**
   * The slots each parameter of the method {@code descriptor} describes takes: two for a long or a
   * double.
   */
  private static int[] slotSizes(final String descriptor) {
    final var sizes = new int[descriptor.length()];
    var count = 0;
    var at = 1;
    while (descriptor.charAt(at) != ')') {
      final var start = descriptor.charAt(at);
      sizes[count++] = start == 'J' || start == 'D' ? 2 : 1;
      while (descriptor.charAt(at) == '[') at++;
      at = descriptor.charAt(at) == 'L' ? descriptor.indexOf(';', at) + 1 : at + 1;
    }
    final var exact = new int[count];
    System.arraycopy(sizes, 0, exact, 0, count);
    return exact;
  }

  /**
   * The names of the methods taking nothing that {@code bytecode} calls on what slot {@code slot}
   * holds.
   */
  private static List<String> called(final byte[] bytecode, final Pool pool, final int slot) {
    final var called = new LinkedHashSet<String>();
    var loaded = false;
    var at = 0;
    while (at < bytecode.length) {
      final var opcode = bytecode[at] & 0xFF;
      final var length = length(bytecode, at);
      final boolean loads = switch (opcode) {
        case 0x19 -> (bytecode[at + 1] & 0xFF) == slot;
        case 0x2a, 0x2b, 0x2c, 0x2d -> opcode - 0x2a == slot;
        case 0xc4 -> (bytecode[at + 1] & 0xFF) == 0x19 && unsigned(bytecode, at + 2) == slot;
        default -> false;
      };
      if (loaded && (opcode == 0xb6 || opcode == 0xb7 || opcode == 0xb9)) {
        final var method = pool.member(unsigned(bytecode, at + 1));
        if (method != null && method[1].startsWith("()")) called.add(method[0]);
      }
      loaded = loads;
      at += length;
    }
    return List.copyOf(called);
  }

  /** The length of the instruction at {@code at}, its opcode included. */
  private static int length(final byte[] code, final int at) {
    final var opcode = code[at] & 0xFF;
    if (opcode == 0xaa || opcode == 0xab) {
      final var operands = (at + 4) & ~3;
      if (opcode == 0xaa) {
        final var low = signed(code, operands + 4);
        final var high = signed(code, operands + 8);
        return operands - at + 12 + 4 * (high - low + 1);
      }
      return operands - at + 8 + 8 * signed(code, operands + 4);
    }
    if (opcode == 0xc4) return (code[at + 1] & 0xFF) == 0x84 ? 6 : 4;
    if (opcode == 0x10 || opcode == 0x12 || (opcode >= 0x15 && opcode <= 0x19)) return 2;
    if ((opcode >= 0x36 && opcode <= 0x3a) || opcode == 0xa9 || opcode == 0xbc) return 2;
    if (opcode == 0x11 || opcode == 0x13 || opcode == 0x14 || opcode == 0x84) return 3;
    if ((opcode >= 0x99 && opcode <= 0xa8) || (opcode >= 0xb2 && opcode <= 0xb8)) return 3;
    if (opcode == 0xbb || opcode == 0xbd || opcode == 0xc0 || opcode == 0xc1 || opcode == 0xc6 || opcode == 0xc7) {
      return 3;
    }
    if (opcode == 0xc5) return 4;
    if (opcode == 0xb9 || opcode == 0xba || opcode == 0xc8 || opcode == 0xc9) return 5;
    return 1;
  }

  private static int unsigned(final byte[] code, final int at) {
    return ((code[at] & 0xFF) << 8) | (code[at + 1] & 0xFF);
  }

  private static int signed(final byte[] code, final int at) {
    return (code[at] << 24) | ((code[at + 1] & 0xFF) << 16) | ((code[at + 2] & 0xFF) << 8) | (code[at + 3] & 0xFF);
  }

  /** The bytecode of a method's {@code Code} attribute, with the pool its instructions index. */
  private record Code(byte[] bytecode, Pool pool) {}

  /**
   * The bytecode of method {@code name} of descriptor {@code descriptor} in {@code bytes}, or null.
   */
  private static Code code(final byte[] bytes, final String name, final String descriptor) throws IOException {
    final var in = new DataInputStream(new ByteArrayInputStream(bytes));
    if (in.readInt() != 0xCAFEBABE) return null;
    in.skipNBytes(4);
    final var pool = Pool.read(in);
    in.skipNBytes(6);
    in.skipNBytes(2L * in.readUnsignedShort());
    final var fields = in.readUnsignedShort();
    for (var i = 0; i < fields; i++) {
      in.skipNBytes(6);
      skipAttributes(in);
    }
    final var methods = in.readUnsignedShort();
    for (var i = 0; i < methods; i++) {
      in.skipNBytes(2);
      final var methodName = pool.utf8(in.readUnsignedShort());
      final var methodDescriptor = pool.utf8(in.readUnsignedShort());
      final var attributes = in.readUnsignedShort();
      for (var a = 0; a < attributes; a++) {
        final var attribute = pool.utf8(in.readUnsignedShort());
        final var length = in.readInt();
        final var body = in.readNBytes(length);
        if (!name.equals(methodName) || !descriptor.equals(methodDescriptor) || !"Code".equals(attribute)) continue;
        final var code = new DataInputStream(new ByteArrayInputStream(body));
        code.skipNBytes(4);
        return new Code(code.readNBytes(code.readInt()), pool);
      }
    }
    return null;
  }

  private static void skipAttributes(final DataInputStream in) throws IOException {
    final var attributes = in.readUnsignedShort();
    for (var a = 0; a < attributes; a++) {
      in.skipNBytes(2);
      in.skipNBytes(in.readInt() & 0xFFFFFFFFL);
    }
  }

  /** The constant pool's UTF-8 entries and the name and descriptor each method entry names. */
  private record Pool(String[] utf8, int[] first, int[] second, int[] tags) {
    static Pool read(final DataInputStream in) throws IOException {
      final var count = in.readUnsignedShort();
      final var utf8 = new String[count];
      final var first = new int[count];
      final var second = new int[count];
      final var tags = new int[count];
      for (var i = 1; i < count; i++) {
        final var tag = in.readUnsignedByte();
        tags[i] = tag;
        switch (tag) {
          case 1 -> utf8[i] = in.readUTF();
          case 10, 11, 12 -> {
            first[i] = in.readUnsignedShort();
            second[i] = in.readUnsignedShort();
          }
          case 7, 8, 16, 19, 20 -> in.skipNBytes(2);
          case 15 -> in.skipNBytes(3);
          case 3, 4, 9, 17, 18 -> in.skipNBytes(4);
          case 5, 6 -> {
            // A long or a double takes two entries of the pool, and the second is never written.
            in.skipNBytes(8);
            i++;
          }
          default -> throw new IOException("unknown constant pool tag " + tag);
        }
      }
      return new Pool(utf8, first, second, tags);
    }

    String utf8(final int index) {
      return index > 0 && index < utf8.length ? utf8[index] : null;
    }

    /**
     * The name and descriptor of the method entry at {@code index}, or null for any other entry.
     */
    String[] member(final int index) {
      if (index <= 0 || index >= tags.length || (tags[index] != 10 && tags[index] != 11)) return null;
      final var nameAndType = second[index];
      if (tags[nameAndType] != 12) return null;
      final var name = utf8(first[nameAndType]);
      final var descriptor = utf8(second[nameAndType]);
      return name == null || descriptor == null ? null : new String[] { name, descriptor };
    }
  }
}

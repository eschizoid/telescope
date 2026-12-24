package io.github.eschizoid.telescope.jackson.smoke;

import io.github.eschizoid.telescope.jackson.TelescopeJson;
import java.util.List;

/**
 * Reads one parcel through a binder {@code TelescopeJson.fromJson} builds and through the one
 * {@code @FromJson} generated, with telescope-jackson, jackson-core and no databind on the module
 * path, and exits non-zero unless both give the parcel the JSON describes.
 */
public final class ModuleSmoke {

  private ModuleSmoke() {}

  public static void main(final String[] args) {
    if (!ModuleSmoke.class.getModule().isNamed()) throw new AssertionError("expected to run on the module path");
    if (ModuleLayer.boot().findModule("tools.jackson.databind").isPresent()) throw new AssertionError(
      "expected no databind on the module path"
    );
    final var json = "{\"id\":\"P-1\",\"weight\":3,\"labels\":[\"fragile\"]}";
    final var expected = new Parcel("P-1", 3, List.of("fragile"));
    final var runtime = TelescopeJson.fromJson(Parcel.class).read(json);
    if (!runtime.equals(expected)) throw new AssertionError("runtime binder read " + runtime);
    final var generated = ParcelFromJson.BINDER.read(json);
    if (!generated.equals(expected)) throw new AssertionError("generated binder read " + generated);
    System.out.println("module-path smoke: ok");
  }
}

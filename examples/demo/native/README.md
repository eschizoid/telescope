# A day at the shop, as a native image

The order service as one command that starts in milliseconds: it imports a partner's orders, takes a mobile-app order,
applies a PATCH, takes an order through payment and shipping, and prints the views and an invoice, checking each answer.
Compiled ahead of time, every mapper still has to work without the JVM's run-time class generation, which is why this
binary is also the native-image gate in CI.

A request's path: a partner's untyped JSON → `ImportedOrder` → `PlaceOrder` → the `Order` entity, and back out as an
`OrderDto` and an `InvoiceDto`.

```bash
./gradlew :examples:demo:native:nativeRun   # needs GraalVM's native-image; runOnJvm runs the same steps on the JVM
```

The output ends like this, one line per step:

```text
=== a day at the shop (native image) ===
PASS  the public view hides what only the shop sees, through OrderMappers.DTO
PASS  a PATCH changes only what it sends, written into the entity in place
...
ALL 30 STEPS PASSED
```

This module compiles the [order-service demo](../README.md) to a GraalVM native image. It is a command, not a server, so
there is nothing to `curl`: [`OrderRun`](src/main/java/io/github/eschizoid/telescope/demo/nativeimage/OrderRun.java)
runs a day at the shop and checks every step, and the run exits non-zero when one is wrong. That makes the binary the
native-image gate in CI: [`native-image.yaml`](../../.github/workflows/native-image.yaml) builds and runs it on demand,
on pushes to `main` that touch the demo or the substrate, and weekly.

The run has two parts.

## The order service, compiled ahead of time

The first part opens the shop with its two sample orders and runs the service over its own generated mappers, hop by
hop:

1. **REST ↔ service.** The public, summary, dashboard and version 2 views go through the mapper fields of
   `OrderMappers`; the mobile app's version 2 order maps to the service's request, and back through a second mapper; the
   partner's map binds through the generated `ImportedOrderFromMap`, the import's trace builds the same binding at run
   time and finds each line's binder through `ServiceLoader`, and the partner's JSON text reads through
   telescope-jackson's streaming binder.
2. **Service.** An order is paid and shipped and only then shows its tracking number, a shipped order refuses a cancel,
   the invoice is made from the one object the desk gathers and the total is computed.
3. **Service ↔ entity.** A new order's lines are added through `addLine`, and the PATCH writes only what the client sent
   into the entity's own list of lines, in place, with `update`.

## Native coverage beyond the service

The second part covers shapes the native-image gate has to carry that the service itself does not use, each over a small
type of this module: a record path that capitalises a city, record-to-record, record-to-bean and record-to-builder
mappers built at run time, a parcel through its generated mapper, a pick list cleaned by navigator paths alone, a
webhook envelope read as the class its type argument names, a restocking batch whose renamed list a step converts at run
time, `check` naming two values it refuses and converting a renamed enum, an updater changing the slot a change names by
its id, `explain` and `trace`, and a class registered nowhere, refused by name.

## What the image needs

telescope-codegen writes the reachability metadata of every chain and updater it compiles, in this module and in the
demo's shared domain: what their conversions open, the classes their words name, and the classes declaring them for
lambda serialization. So the generated mappers and updaters need nothing of the application's own, and neither do
`check`, `trace` and `explain()` on them, which read their classes reflectively.

The chains `OrderRun` builds in its methods run on the runtime path, which the processor does not see, so this module
registers what they need by hand, in
[`reflect-config.json`](src/main/resources/META-INF/native-image/io.github.eschizoid/telescope-demo-native/reflect-config.json)
and
[`serialization-config.json`](src/main/resources/META-INF/native-image/io.github.eschizoid/telescope-demo-native/serialization-config.json):

- the records and beans those chains read and build that no compiled chain opens, the builder class included;
- a class whose method one of those chains' steps names and no compiled chain names, by its name alone;
- in `serialization-config.json`, `OrderRun`, which writes those chains' method references, and the generated
  navigators.

One step builds a chain over a class registered nowhere, which the image refuses by name rather than read as a class
with no properties. The pick list is rebuilt only through the setters the navigators generate.
[docs/native-image.md](../../docs/native-image.md) explains each requirement.

## Tests

[`OrderRunTest`](src/test/java/io/github/eschizoid/telescope/demo/nativeimage/OrderRunTest.java) runs every step on the
JVM, so the normal build checks them on each run.

```bash
./gradlew :examples:demo:native:test
```

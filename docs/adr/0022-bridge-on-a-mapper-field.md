# ADR-0022: `@Bridge` on a runtime mapper field

**Status:** Superseded · **Date:** 2026-10-23 (superseded 2026-12-26)

> **Superseded (2026-12-26, 2.6.0).** `@Bridge` on a mapper field is removed, with the `Telescope.mapper` and
> `mapperForward` calls it compiled and their rows. A `static final` field initialised by `map(A.class).to(B.class)` is
> compiled with no annotation (ADR-0028); the chain finds its generated code, as this record's factory found its bridge,
> by its class and pair. A two-way mapper becomes two chains, one per direction.

## Context

A generated mapper is declared today with `@Bridge(Target.class)` on the source class, and every override is a per-field
annotation that names fields as strings: `@Rename`, `@Transform`, `@ViaMapper`, `@Compute`, `@Constant` and `@Default`.
The runtime mapper says the same things with typed rows: `to(User::id, UserDto::userId)`, `via(...)`, `drop(...)`,
`constant(...)`. A user who wants both paths writes the mapping twice, in two vocabularies, and the two can drift.

The rows are plain Java expressions in a field initializer. `MapperVerifierProcessor` already reads them at compile time
through the javac tree API, resolving each method reference to the accessor it names. The tree API answers the same
questions during a processing round, when generated sources can still be written: javac attributes the expression on
demand, so `User::id` resolves to `User.id()` and `String::toLowerCase` to the overload a `Function<String, String>`
takes. `BridgeProcessor` builds every bridge from one per-pair configuration, so rows read into that configuration feed
the existing emitter without a second one.

## Decision

1. **`@Bridge` may annotate a `static final` field initialised in place by `Telescope.mapper(...)` or
   `Telescope.mapperForward(...)`.** The processor reads the rows of that call and generates the bridge from them. The
   field form takes no attributes; the rows are the whole declaration. `mapper` gives a strict bridge, `mapperForward` a
   lenient one, as on the runtime path. The field may sit on the source itself or on any class or interface, and the
   bridge is named by its pair, `<Source>To<Target>Bridge`, in the package of the class declaring the field. One
   declaration per pair keeps the name unique there, and renaming the field or moving it within the package leaves the
   name as it is. Two pairs whose simple names agree, declared from one package, take one name, and the second is
   refused by name on its field.
2. **The rows the processor compiles** are those whose every argument it can name at compile time, and whose meaning the
   bridge emitter already has:
   - `to` between two accessors, which renames when the names differ;
   - `to` with a forward and a backward converter, and `toOneWay` with a forward one, which convert and may also rename;
   - `via` naming another `@Bridge` field, whose generated bridge converts the property, or (amended below) the static
     `forward` and `backward` of a class written by hand;
   - `drop` of a source property, `constant` of a literal, `toOrElse` with a literal default, and `compute` with a
     supplier;
   - `to` whose source or target is a telescope path written in place through `field` steps (ADR-0018 step 5), as the
     amendment on source and target paths below sets out.

   Accessors are method references (`User::id`). Converters and suppliers are references to a static method
   (`Conversions::lower`), to an unbound instance method (`String::toLowerCase`) or to a constructor (`UserId::new`);
   the processor writes a small generated class that calls the reference, and the bridge converts through it as it does
   through a `@Transform` class today, so every type check the emitter makes applies unchanged.

   Rows whose meaning the emitter does not have yet are refused by name until it does: `drop` keyed to a nested pair,
   `enumTo`, `cases`, and the mapper-wide hint `nullSourceValues`. Each one that ADR-0018 brings to the generated path
   is added to the list above then.

3. **Everything else is refused by name at compile time, on the row.** An inline lambda, a row built by a helper method,
   a loop or a variable, a row keyed to a nested pair, a non-literal constant, an initializer that is not the factory
   call itself (a `mapperBuilder` chain included), a field that is not `static final`, and the runtime-only rows
   (`when`, `zip`) each get a message naming what the processor needs instead. A refused row never falls back to the
   runtime path silently: the build fails, so the field never claims generated code it does not have.
4. **Dispatch is by the calling class and the pair.** The bridge's generated `BridgeProvider` names the class that
   declares the field. `Telescope.mapper` and `mapperForward` read their caller once, when the mapper is built, with a
   `StackWalker` that shows hidden frames, reflection's among them. Only when the frame directly below the factory is a
   class's static initialiser, which is what initialises a `@Bridge` field, do they look a provider up by that class and
   the pair through `ServiceLoader`. When one is found the factory returns the mapper generated for the field and builds
   nothing reflective; when none is found, because the processor did not run, it builds the runtime mapper from the same
   rows. A call from a method, a lambda, the hidden class behind a method reference or `Method.invoke` puts its own
   frame below the factory and always builds the runtime mapper. At compile time, a class that declares a `@Bridge`
   field builds every other mapper as a static field initialised in place by the factory, naming literal classes of a
   pair no `@Bridge` field of the class declares. Every other call in the class is refused: by name during the round,
   and again once javac has attributed the class, by the method each call or method reference resolves to, whatever its
   receiver. The runtime guard holds every call whose frame below the factory is not a static initialiser. The
   compile-time guard holds every call and reference written in the declaring class, a helper's included, only when
   javac's analysis runs with the processor attached. A split build that runs the processor with `-proc:only` and
   compiles with `-proc:none` gets the name pass alone, so there a static initialiser's call that does not name the
   factory, such as one through a receiver expression, is not refused and is handed the field's bridge. A nested class
   is a class of its own on both sides.
5. **A field-declared bridge is its pair's own bridge,** as a `@Bridge` on a class is today: a mapper that reaches the
   pair as a nested field converts it through that bridge on both paths. One declaration per pair is allowed in a
   compilation, which is the rule carrier bridges already follow at run time. When the processor did not run, such a
   mapper converts the pair by its own rows instead, as with a `@Bridge` on a class; a `via` row naming the field holds
   the same in both cases.
6. **The generated mapper costs what today's `@Bridge` costs per call.** The factory returns an instance of a class the
   processor generates for the field, a subclass of `Mapper` or `ForwardMapper` whose `forward`, `backward` and `patch`
   each make one call through the bridge's `BRIDGE_FN` constant. A call through the field's `static final` constant
   resolves to the bridge as a call to `BRIDGE_FN` does, and the JIT inlines it. The lookup happens once, when the field
   is initialised. Every other method, `explain()`, `trace()` and the hooks among them, is the base class's own, and a
   hook returns a mapper of the base class around the same bridge.
7. **The per-field annotations are retired** once the field form compiles what they express: `@Rename`, `@Transform`,
   `@ViaMapper`, `@Constant`, `@Default` and `@Compute`, together with the `@Bridge` attributes that hold them and
   `drops`, with no deprecated aliases. The class form of `@Bridge` keeps `value`, `writeStrategy` and `lenient` for a
   pair declared with no rows.
8. **Only javac reads the rows.** On a compiler without the tree API the processor warns on each `@Bridge` field and
   generates nothing for it, and the runtime mapper runs, which the cross-path corpus holds to the same result.
9. **Which path runs is reported.** `explain()` and `trace()` on a mapper a field declares carry an `OpticNode.Declared`
   naming the generated bridge, or saying why the runtime path runs: the class was compiled without the tree API, or the
   bridge on the class path was generated from other rows. A class the processor never saw leaves no trace at run time,
   since `@Bridge` is retained only in source, so its mapper carries no such node.

> **Amendment (2026-10-23).** A provider whose recorded rows differ from the call's, in kind or in the accessors they
> name, is passed over rather than refused: the factory builds the runtime mapper from the rows it was given, logs a
> warning, and `explain()` says why. The rows are what the author wrote, so they are the declaration to honour. The note
> on a compiler without the tree API is a warning on each field, so it is seen where the field is. A named module that
> does not `provides` the generated bridges gets a mandatory warning naming the line to add, since `ServiceLoader`
> ignores `META-INF/services` there. A `to` row also takes one two-way conversion, a `BridgeFn` instance or its class,
> on both paths; a class is built through its no-argument constructor when the row is, as the generated bridge builds it
> when the bridge is initialised.

> **Amendment: a `via` row of two methods.** `via(src, tgt, Hw::forward, Hw::backward)` converts a property through two
> methods written by hand. The row types `backward`'s return as a value `forward` takes, which is what lets javac infer
> a generic `forward`, and javac then types `forward` as taking exactly what `backward` returns: the lambda it builds
> for the reference casts each value to that class. So both paths hold the row to one rule. It is valid when that class
> admits everything the property holds: each element of a `List`, `Set` or `Optional`, or each value of a `Map`, when
> the row converts element by element, and the property itself when it converts the whole property. Otherwise both paths
> refuse it in the same words, the generated path on the row at compile time and the runtime path when the mapper is
> built: have `backward` return the wider class, or name the class with `via(src, tgt, Hw.class)`.
>
> A valid row converts on both paths alike. On the runtime path it reads its method references when the runtime path
> builds a mapper from it and not before, so a mapper on the generated path, inside a native image included, never
> decodes them. It gives the method's return: a return a generic supertype types is the class the receiver gives it, a
> return that is the method's own type variable is the target's element, as the generated code infers it, and a return a
> type variable of the method's class hides is refused by name. A null value or element stays null and reaches neither
> method. In a `@Bridge` mapper the two must be the static `forward` and `backward` of one class, and the row compiles
> to the configuration `@ViaMapper(using = Hw.class)` names, so a valid row's generated bridge is the one the class form
> writes; a `forward` whose parameter is a supertype of the element lifts over the elements there as on the runtime
> path. A row naming a class the same compilation generates is read once that class exists. Other methods are refused by
> name on the row.
>
> The class form `@ViaMapper(using = Hw.class)` keeps converting a class this rule refuses, through the bridge's cast;
> the row naming the class, below, is its replacement on the field form.

> **Amendment: a `via` row naming a class.** `via(src, tgt, Hw.class)` names the class itself, as
> `@ViaMapper(using = Hw.class)` does, and leaves the choice of its methods to the property's types. In a `@Bridge`
> mapper it compiles to the configuration the annotation names, so the generated bridge is the one the class form
> writes. On the runtime path it holds the class alone until the runtime path builds a mapper, and then chooses, of the
> static methods code in the row's package can call on the class, declared or inherited, the ones the processor does:
> where both sides are containers of one kind and the class has a `forward` taking the source's element and a `backward`
> taking the target's, and not a pair of overloads converting the whole property both ways, it converts element by
> element, an element's own class chosen before a class the element is one of, and two methods a name has for an element
> refused by name; otherwise each direction calls the overload Java binds for the property's value, then a generic one
> whose variable admits it, then the one method a value can be an instance of the parameter of, which the call checks.
> It calls them through a function `LambdaMetafactory` spins on the JVM and a method-handle closure inside a native
> image. So the classes the method-reference row has no form for convert on both paths alike: a `backward` returning a
> class `forward` does not take, a generic `forward` returning its own type variable with a generic `backward`, and a
> class with both element and whole-container overloads. The cross-path corpus twins every `@ViaMapper` naming a
> hand-written class as this row, and runs each twin whose classes give a sample on the runtime path against the class
> form's generated bridge.

> **Amendment: write hints.** A field's rows may include `writeBean(Class, strategy)` and `writeBeans(strategy)`, which
> decide how the bridge rebuilds each side of its pair, as `@Bridge(writeStrategy = …)` does for both: the target on
> forward, and the source on backward and in patch. A `writeBean` keyed to the source or the target decides that side,
> and a `writeBeans` default every side no `writeBean` names. A `writeBean` keyed to another class is refused by name on
> the row, since it reaches a nested pair the bridge does not rebuild itself, and so is a `writeBeans` default on a pair
> whose bridge builds a nested bean pair, which the runtime mapper builds with the default and the bridge hands to a
> bridge of its own. A hint the runtime path refuses, keyed to a record or given twice, is refused on the row in the
> same words. The generated provider records each hint's kind with the rows', so a call with other hints runs the
> runtime mapper.

> **Amendment: the retirement.** Item 7 lands with no deprecated aliases, and each removed form has a row of the same
> meaning on the field form. `@Rename` is `to(src, tgt)`, and a fan-out of one source property into several targets is
> one `to` row per target on a `mapperForward` field, since a strict mapper refuses a fan-out. `@Transform` naming a
> `BridgeFn` class is `to(src, tgt, Fn.class)`. One that is forward-only, or names a `method`, is
> `toOneWay(src, tgt, Helper::method)` on a `mapperForward` field; a conversion that needs its backward is the two-way
> `to(src, tgt, forward, backward)`. `@ViaMapper(using = Hw.class)` is `via(src, tgt, Hw.class)`, which compiles to the
> configuration the annotation named, so a class the method-reference row refuses still converts through it. `@Constant`
> is `constant(tgt, literal)`, `@Default` is `toOrElse(src, tgt, literal)`, `@Compute(using = S.class)` is
> `compute(tgt, S.INSTANCE)` naming a `static final` field that holds the supplier, and `drops` is one `drop(src)` row
> each. A constant, default or compute row compiles to a small generated `Supplier` or `BridgeFn` class the bridge
> calls, with the result the annotation gave. The class form of `@Bridge` keeps `value`, `writeStrategy`, `lenient` and
> the carrier's `source` and `target`.

> **Amendment: a `compute` row reading the source.** `compute(tgt, Names::full)` fills a target property with what a
> function makes of the whole source, beside `compute(tgt, supplier)`. The function's parameter type is
> `Mapping.FromSource`, a `Serializable` `Function`, so building the mapper can read the class the function takes. A
> reference whose name has a form taking no argument and a form taking one, such as `Instant::now` or `HashMap::new`,
> fits both a `Supplier` and a `FromSource`, and Java picks between two such overloads only when one parameter type
> extends the other. A third overload takes `Mapping.Fresh`, which extends both and which users never write, so Java
> binds such a reference to it, as the supplier. A value that is a `Supplier`, a class that is also a plain `Function`
> included, binds to the `Supplier` overload as before. So every `compute` written before binds as it did, and every one
> converts as it did but one kind: a reference whose name also has a non-private form whose parameter the source is an
> instance of, which that binding never reaches. That one is refused by name: on the row at compile time, and when the
> runtime path builds the mapper, except inside a native image, where the reference is not decoded and runs as the
> supplier. A form whose parameter is `Object`, which a type variable with no bound erases to, takes any value rather
> than the source, so `List::of` and `AtomicReference::new` run as suppliers as before. The form is looked for from the
> class a reference names its method through, then in each class and interface that class extends. For a reference bound
> to a receiver that is the type of the expression before `::`, on both paths. For a static reference it is the class
> declaring the method, whatever class is written before `::`: the class file records a handle on the declaring class
> and no trace of the class written, so the runtime path cannot see a form only that subclass declares, and the
> processor and the verifier look where it does. `Sub::full`, with `full()` on `Base` and `full(User)` on `Sub`, runs
> `Base.full()` as the supplier on both paths. In a `@Bridge` mapper the function is a reference to a static method
> taking the source, to an instance method of the source or of a type it extends, to a constructor taking the source, or
> to a method of a `static final` field, or a `static final` field holding the function, and the generated bridge calls
> it directly on the source. The row names no source property, so it records no write of one and every source property
> pairs by name as it would without the row; `backward` and `patch` skip the property it fills. A null source never
> reaches the function, since both paths hand a null source back as null, and a null wrapper result written into a
> primitive property takes the primitive's default, as a conversion's result does. A function taking a class the source
> is not is refused by name, in the same words, by the processor, the verifier and the runtime path when it builds the
> mapper; inside a native image it fails on its first call.

> **Amendment: source and target paths.** A `to(path, accessor)` row compiles when the path is written in place from
> `Telescope.of(Source.class)` or `Telescope.ofBean(Source.class)` through `field` steps alone, each a method reference
> to a property of the class the step before it reads, and so does a `to(accessor, path)` row whose path is written the
> same way from the target. `Telescope.path(A::b, B::c, ...)` is read as the `field` chain it stands for, starting at
> the class javac gives its first accessor, and generates the same code, as does a `@Focus` or `@BeanFocus` navigator's
> chain, `OrderTelescope.of().customer().city()`, each call read as the `field` step through the property it names and a
> final `get()` as the end of the path. A field naming a navigator is read once the navigator has been written, so its
> row is never typed against a class still missing. Any other path is refused on the row by name: one held in a
> variable, a step other than `field` or a navigator's property call, a lambda step, and a path rooted at a class its
> side neither is nor extends. A row with a path on both sides compiles when each of its paths is written that way and
> both end at a property of one type, as set out below.
>
> Both paths give such a row one meaning, decided in the shared spec. Each object a path steps through is read as the
> class its property declares, with every type variable read as the type argument the path gives it, through nested
> parameterized types and through the superclasses and interfaces that fix a variable. Each one is built through the
> write strategy a `writeBean` hint names for its class, else the `writeBeans` default, else the shared
> `BeanWriteStrategy` order, and a `writeBean` hint keyed to such a class is one the mapper uses. A strategy a hint
> names is held to alone, so a path through a class it cannot build at all, as `SETTERS` on a class with no no-argument
> constructor, is refused naming that strategy. A path through a class whose strategy, hinted or not, has no member for
> the property the path writes is refused too, since the write would drop the value. Both refusals come when the mapper
> is built and on the row, in the same words. The generated path alone also refuses a setters rebuild whose no-argument
> constructor the bridge's package cannot call, which the runtime reaches through a private lookup; that is the inherent
> limit of generated code ADR-0019 allows.
>
> Forward reads the leaf, and a null object on the way reads as the leaf's null value: null for a reference, the default
> for a primitive member of a record, a constructor or a builder, and no call to a primitive setter, as a null source
> value is written anywhere else. Backward writes the target's value back through the path and rebuilds every object the
> path steps through. An object that is null is built, with its other properties at their null value, when the value is
> not null, and stays null when it is: a reference leaf read forward as null through a null object is written back as
> null and the object stays null, while a primitive leaf reads its default there, which is not null, so writing it back
> builds the objects above it. `patch` writes a partial's non-null value the same way, after the rest of the source is
> rebuilt, in the order the rows came. A path's leaf crosses as it is, so a container leaf is the same instance on both
> sides. A mapper that converts both ways refuses a path through a class no write strategy builds, by name, when it is
> built and on the row. A forward-only mapper never writes through a source path, and its lenient bridge's backward
> writes nothing through one.
>
> Rebuilding is chosen over refusing a path longer than one step in a two-way mapper: it keeps both directions of the
> row, it needs no reflection, since every object on the path has a class the processor sees, and the null rule above
> makes a round trip of a reference leaf through a null object return the null it started from. The runtime mapper used
> to leave such an object null on backward and lose the value, and ignored the row in `patch`; it now writes as
> described.
>
> A target path follows the same rule the other way. Forward writes the source property through the path, building a
> null object on the way unless the value is null, over whatever the target property the path starts at holds; backward
> reads the source property back through the path, a null object read as the leaf's null value; and `patch` takes a
> partial's non-null value read the same way. Since forward writes through a target path on every factory, every mapper
> refuses one through a class no write strategy builds. The runtime mapper used to start such a target property as a
> default tree of every record below it, and now starts it at its null value, building only what a value is written
> through; a constant or a computed value written through a path, and a path of another shape, still start from the
> default tree.
>
> A row with a path on both sides reads the value through the source path and writes it through the target path forward,
> and on a mapper that converts both ways reads it through the target path and writes it through the source path
> backward, each path read and written by the rules above. It claims neither first property: each pairs by name, or not,
> as it would without the row, and the value is written over it, among the other paths through the same property in the
> order the rows came. `patch` overlays target properties and the runtime mapper's patch takes no part in the row, so
> the generated `patch` takes none either. The row records no write in `SourceWrites` on either path.
>
> `SourceWrites` names a path longer than one step by the properties it steps through, as `customer.city`, so a strict
> mapper refuses one path written into two targets, and every factory refuses a drop of a property a path steps through.
> The runtime mapper, the bridge processor and the compile-time verifier count it the same way.

> **Amendment: conditional rows.** A `when(predicate, row)` row compiles when its inner row is one the runtime gates and
> one a field compiles on its own: a source path, a target path, a path on each side, a constant, or a supplied or
> computed value. A nested `when` and every other inner row are refused in the words the runtime refuses them with,
> which `PairingMessages` holds for both. The predicate is a method reference or a `static final` field holding one, and
> the bridge tests it through a `Predicate`, as the runtime does, so what it throws, an unboxed null included, is the
> same, and is reported in the same words. The inner row claims nothing, as the runtime's claims nothing under `when`:
> where the predicate rejects the source the property keeps what the rest of the rows and the name pairing give it, and
> `backward` and `patch` leave the row out. A property no source property of its name fills starts, under a gated
> constant or value, as the runtime starts it, as a default-tree instance of its type, which the bridge builds when it
> is made of public records declaring no type parameters, primitives, platform classes and classes no write strategy
> allocates; a record that reaches itself is null, as on the runtime path. Any other default tree, which the runtime
> builds, is refused by name: one holding a record that is not public or declares type parameters, or a bean with a
> public no-argument constructor or a public static `builder()`, at the property or at any component below it. The
> predicate-gated `toOrElse` and `toOrElseGet` compile into the same converter as their strict-null forms, testing the
> predicate only on a value that is not null.

> **Amendment: multi-source merges.** A `@Bridge` field may also be initialised by
> `Telescope.merge(Target.class, rows...)` written in place, its rows each a `MergeStep.from` of two method references
> or an `auto` of a class literal, its target a public record declaring no type parameters. The bridge, named
> `SourcesTo<Target>Bridge` in the field's package, has a static `forward` taking the sources as typed parameters, in
> the order the rows first name their classes, and one taking the `Sources` bag, which the field's mapper calls;
> `Telescope.merge` finds the provider by its calling class and the pair of `Sources` and the target, as the other
> factories do. Each component is decided as the runtime merge decides it, and its refusals and its missing-source
> failure come from `PairingMessages`, so both paths say the same. A bean target and a primitive component no row binds,
> which the runtime builds a merge for and then cannot construct, are refused by name. A merge stays forward only on
> both paths.

> **Superseded (2026-12-25, 2.6.0).** `Telescope.merge`, `MergeStep` and `Sources` are removed on both paths. A service
> that builds from several sources maps a record holding them with a `map(...).to(...)` chain.

### Amendments to ADR-0018

- **Step 3** (conversion on a renamed field) is answered by a converting `to` row: the row names both properties and the
  converter, so no `target` attribute is added to `@Transform` or `@ViaMapper`.
- **Step 4** (values computed from the source) becomes a `compute` row that takes a function of the source, added to
  both paths together.
- **Step 5** (nested paths) is a row whose source or target is a telescope path written inline, compiled as the
  amendment on source and target paths above sets out.
- **Step 6** (update in place) is `Mapper.into` on the mapper a field declares, generated rather than written through
  reflection when that step lands.

## Consequences

- One declaration runs on both paths, so the two cannot drift. The cross-path corpus checks every shape it covers with a
  field-declared bridge against the runtime mapper built from the same rows.
- Every field name in a mapping is a method reference the compiler checks.
- A call site keeps working unchanged when the processor is removed; it runs the runtime mapper instead.
- Building a mapper costs one stack walk and one `ServiceLoader` scan more than today, once per mapper.
- The generated path needs no reflection configuration inside a native image: `ServiceLoader` providers are registered
  by the image builder, `StackWalker` is supported there, and the rows are built but not decoded, except a `constant` or
  `compute` row, which decodes its target accessor. The native-image demo's `OrderRun` binary covers a field-declared
  mapper.
- A provider left on the class path by an IDE build that no longer runs the processor would answer for rows it was not
  generated from. The provider records the kind of each row and the accessors it names; on the JVM the factory compares
  both with the rows it is given, and builds the runtime mapper from those rows when they differ. What the comparison
  cannot see is a converter, supplier or constant replaced by another while the accessors stay the same, since a
  `Function` carries no name to compare. Inside a native image only the kinds are compared, because reading the
  accessors decodes each method reference; an image is built from one compilation, where the provider and the rows
  cannot disagree.

## Amendment (2026-12-16): saying which path a field runs, and requiring the generated one

A call site that keeps working when the processor is removed hides the removal: the mapper runs at the runtime path's
speed and, since the starters register beans from the generated providers, the field has no bean. So the runtime path of
a field now speaks.

- `@Bridge` is kept at run time. A factory called from a static initialiser that finds no generated bridge reads the
  caller's static fields once, by reflection, to find the mapper field of the pair and whether it carries `@Bridge`.
  This runs only after the miss, never on a mapper that runs generated code. Only a field whose own initializer calls
  the factory is seen; one filled through a helper method has the helper as the factory's caller.
- A `@Bridge` field on the runtime path is logged once per class and pair at `WARNING`, naming the field and why: the
  processor did not compile the class, it did and `ServiceLoader` finds no provider, the bridge on the class path was
  generated from other rows, or the class was compiled without the javac tree API. The processor records the fields it
  generated a bridge for under `META-INF/telescope/bridge-fields/`, which tells the first two apart, and lists the
  classes it recorded in `META-INF/telescope/bridge-field-classes`. `telescope-core` includes both in a native image,
  where the fields are not read, so there a field is warned on and refused only when the record names its pair and no
  provider is found. A plain mapper field and a mapper built in a method are runtime mappers on purpose and are not
  warned on.
- The system property `telescope.require-generated`, set on the JVM at launch, refuses every mapper field on the runtime
  path, with or without `@Bridge`, failing its class's initialisation with the field, the pair and the fix named. It
  covers a field without the annotation because that is the field that silently has no bean; it leaves a mapper built in
  a method alone, since that is never a field or a bean, but refuses a static mapper field in a test class like any
  other, so it belongs in production JVM flags or a test task of its own. With it set, both starters initialise at
  startup the classes the processor listed and the class each registered provider declares its field in, so a refused
  field there fails startup rather than the first request. A class the processor never ran on is in neither and is
  refused when it is first initialised, as is a field without `@Bridge` in any other class. The Quarkus build registers
  the listed classes for reflection, the class alone; Spring registers nothing for them. A processor sees only the
  classes it is given an annotation on, so a field missing `@Bridge` cannot fail the compilation.
- No starter setting turns it on. A container reads its configuration after some classes are initialised, and a class is
  initialised once, so a setting would hold for only some fields; Spring AOT leaves out the registrar that would read
  it; a JVM-global property set by one context stays set for every later context and test in the JVM; and a Quarkus
  dev-mode restart could not turn it off again.
- An injection point asking for a `Mapper`, `ForwardMapper` or `EditMapper` that no bean has a type matching is
  explained by each starter, naming `@Bridge` and the processor, or the `@Bridge` field of the pair when it is declared
  as another of the three types: a failure analyzer on Spring, which answers only when the context holds no bean of the
  type, so two beans or an unmatched qualifier keep Spring Boot's report; and on Quarkus a build failure raised once
  every bean is registered and before ArC resolves injection points, by ArC's assignability, since ArC stops at its
  first unsatisfied point.

## Amendment (2026-12-25): `Telescope.edits` removed

A `@Bridge` field initialised by `Telescope.edits(...)` is no longer read: the factory and `EditMapper` are removed in
2.6.0, and an updater of `apply(...).to(...)` takes their place (ADR-0029), whose field needs no annotation.

## Amendment (2026-12-24): `enumTo` and `mapperBuilder` removed

Both are gone from the API. A property renamed between two enum types takes a plain `to` row, which converts by constant
name on both paths, so decision 2's refusal of `enumTo` has nothing left to refuse. Rows are no longer shared between
mappers through `mapperBuilder(...).inherit(...)`: each mapper's call lists its own, as decision 3 already asked of a
`@Bridge` field.

## Alternatives considered

- **Key the generated bridge by a fingerprint of the rows.** Rejected: computing the fingerprint at run time means
  decoding every accessor's `SerializedLambda`, which needs reflection configuration in a native image, and a converter
  is a plain `Function` with no identity to fingerprint, so two mappers that differ only in a converter would collide.
- **Have the user reference a generated constant (`Mappers_Generated.USER`).** Rejected as the default: it gives up the
  point of the design, one expression that runs either way. It stays possible, because the generated bridge class is
  public, for code that must fail to compile when the processor did not run.
- **Key the bridge by the line of the call.** Rejected: it depends on line tables, which a build may strip, and breaks
  for two calls on one line.
- **Rewrite the field initializer at compile time.** Rejected: rewriting another class's syntax tree is outside JSR-269
  and is what makes Lombok fragile.

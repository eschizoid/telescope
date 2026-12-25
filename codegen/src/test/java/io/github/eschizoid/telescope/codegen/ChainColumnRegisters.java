package io.github.eschizoid.telescope.codegen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the chain column owes besides each cell's own value: the cells a chain cannot say, the cells
 * it refuses for a target property nothing fills, and the cells it says otherwise, each with its
 * reason. Keyed by family and cell name.
 */
final class ChainColumnRegisters {

  /** A cell a chain answers otherwise than the cell owes: what each path gives, and why. */
  record Difference(String generated, String runtime, String reason) {}

  /**
   * Cells a chain cannot say: the reason {@link ChainForm} or the compiler gives, led by its kind.
   */
  static final Map<String, String> UNSAYABLE = Map.ofEntries(
    Map.entry(
      "DEFAULT_UNBUILT: a writeBeans BUILDER default on a target with no builder",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "DEFAULT_UNBUILT: a writeBeans CONSTRUCTOR default on a target with no constructor taking its properties",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "DEFAULT_UNBUILT: a writeBeans SETTERS default on a target built only by a constructor taking its properties",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "DEFAULT_UNBUILT: a writeBeans SETTERS default on a target built only by its builder",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "DEFAULT_UNBUILT: a writeBeans SETTERS default on the source of a two-way mapper, built only by its builder",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<java.util.List<T>> a) { return a.get(0); } from java.util.List<? extends java.util.List<String>> into java.util.List<String>",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "NAVIGATOR_PATHS: a bean navigator through getters into flat target properties",
      "OLDER_ONLY: a generated navigator as a source path: from takes method references"
    ),
    Map.entry(
      "NAVIGATOR_PATHS: a navigator ended by get() at a navigable property",
      "OLDER_ONLY: a generated navigator as a source path: from takes method references"
    ),
    Map.entry(
      "NAVIGATOR_PATHS: a navigator on each side of a row",
      "OLDER_ONLY: a generated navigator as a target path"
    ),
    Map.entry(
      "NAVIGATOR_PATHS: a source navigator of three steps into flat target properties",
      "OLDER_ONLY: a generated navigator as a source path: from takes method references"
    ),
    Map.entry(
      "NAVIGATOR_PATHS: a target navigator of three steps written from flat source properties, a null object on the way",
      "OLDER_ONLY: a generated navigator as a target path"
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a record path through a bean a writeBean hint builds through its setters",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a record path through a bean a writeBeans default builds through its setters",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a record path through a setters bean whose no-argument constructor only its own package calls",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "NESTED_TARGET_PATHS: a target path through a bean a writeBean hint builds through its setters",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "NESTED_TARGET_PATHS: a target path through a generic record held in another, each read through its type argument",
      "GAP: a nested target path through a property typed by a type variable: no chain of the source can name its class"
    ),
    Map.entry(
      "NESTED_TARGET_PATHS: a target path through a property a generic record declares with its type variable",
      "GAP: a nested target path through a property typed by a type variable: no chain of the source can name its class"
    ),
    Map.entry(
      "NESTED_TARGET_PATHS: a target path through a property a superclass declares with a variable the subclass fixes",
      "GAP: a nested target path through a property the translation cannot type"
    ),
    Map.entry(
      "ROW_FILLED_NAMESAKES: a compute row filling a target property the source also has",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "SETTERS_DROPS: a compute row filling a target property its writeBeans SETTERS default has no setter for",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a constant row filling a target property its writeBean SETTERS hint has no setter for",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a source path of a two-way mapper starting at a property a writeBean SETTERS hint has no setter for",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a source path of a two-way mapper starting at a property a writeBeans SETTERS default has no setter for",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a writeBean SETTERS hint keyed to the source of a two-way mapper, which backward writes",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a writeBean SETTERS hint keyed to the target of a nested pair",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a writeBean SETTERS hint keyed to the target, whose constructor is private",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a writeBean SETTERS hint keyed to the target, whose constructor is public",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a writeBean SETTERS hint on a target whose setter takes another type than the property's",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_DROPS: a writeBeans SETTERS default on a pair whose target has no setter for a property",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_KEPT: a writeBean SETTERS hint keyed to a source with a package-private constructor and a setter",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_KEPT: a writeBean SETTERS hint keyed to a target with a package-private constructor and a setter",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_KEPT: a writeBean SETTERS hint keyed to the source of a forward-only mapper, which builds no source",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SETTERS_KEPT: a writeBean SETTERS hint on a target whose getter-only property nothing writes",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a two-way source path through a bean a writeBeans default does not build",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a two-way source path through a bean with a private no-argument constructor that a writeBeans SETTERS default names",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: the same bean named by a writeBean SETTERS hint keyed to it",
      "OLDER_ONLY: writeBean: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "STRATEGIES_KEPT: a writeBeans SETTERS default on a target with a setter for every property",
      "OLDER_ONLY: writeBeans: a chain has no hint word; it builds each class the one way it can"
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property beside a compute row",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property beside a constant row under when",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a target property beside a compute row",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a target property beside a compute row given a path",
      "GAP: compute into a nested target path has no word"
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a target property beside a constant row given a path",
      "GAP: constant into a nested target path has no word"
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a target property beside a constant row under when",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry("UNPAIRED_BESIDE: a target property beside a zip row", "OLDER_ONLY: zip has no word"),
    Map.entry(
      "UNPAIRED_BESIDE: every target property filled by a constant or compute row",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a bean property read through a generic method, into a conversion taking a parameterized class",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source property typed by the source's variable holding no instance of the parameterized class taken",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source property typed by the source's variable, into a conversion taking a parameterized class",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source property whose variable an interface bounds, into a conversion taking another interface",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_CASTS: a property of a class that is not final holding a value the mapper's interface is not",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_CASTS: a property of a class that is not final, to a mapper of an interface a subclass implements",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_CASTS: an Object property, to a mapper of a class",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_CONTAINERS: a Map property's values, a source generic over its element",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_CONTAINERS: a Set property, a source generic over its element",
      "GAP: the chain does not compile: incompatible types: bad return type in lambda expression"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of Lists of the child",
      "GAP: the chain does not compile: incompatible types: java.util.List<io.github.eschizoid.telescope.codegen.$Ch> cannot be converted to io.github.eschizoid.telescope.codegen.$Ch"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List source whose element is ? super Ch, through the mapper class",
      "GAP: the chain does not compile: incompatible types: java.lang.Object cannot be converted to io.github.eschizoid.telescope.codegen.$Ch"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a Map whose keys are a variable",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a Map whose keys are the child",
      "GAP: the chain does not compile: incompatible types: java.lang.String cannot be converted to io.github.eschizoid.telescope.codegen.$Ch"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a String property, to a class whose forward takes a Comparable of another type",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a mapper whose forward returns a class the target's fixed property does not take, on a variable the source passes through",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a mapper whose forward returns an array into a property the target fixes to the array's component",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a property typed by a variable bounded by the child, to a mapper of another class",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a sealed interface none of whose cases is the mapper's class, which is not final",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_NEVER_FITS: an array of a variable",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_NEVER_FITS: an array of the child",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_NEVER_FITS: an interface the child, a record, does not implement",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_VARIABLES: a property both sides pass through to a generic superclass",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_VARIABLES: a property both sides pass through, holding a value that is not the child",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_VARIABLES: a property the source passes through and the target fixes to the child's counterpart",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_VARIABLES: a property the target fixes and the source passes through, to a mapper returning an interface",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_VARIABLES: a property the target fixes and the source passes through, to a mapper returning another class",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "WHEN_ROWS: a constant over a namesake a drop row reads, under a predicate the source fails",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a constant over a namesake it pairs with, under a predicate the source fails",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a constant over a namesake it pairs with, under a predicate the source passes",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a constant under a predicate that is a method of a static final field",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a constant under a predicate that is a method of the source",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a path into a path under a predicate the source passes, a null object on the way",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a source path into a namesake a drop row reads, under a predicate the source fails",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a source path of one step under a predicate, whose property still pairs by name",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a source path read into a converted namesake under a predicate the source fails",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a source path read into a converted namesake under a predicate the source passes",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a source property written through a gated target path and into another property, which claims it once",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a source property written through a target path under a predicate the source fails",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a source property written through a target path under a predicate the source passes, never read back",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a supplied value under a predicate held in a static final field",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a toOrElse given a null value, which takes the fallback without testing the predicate",
      "OLDER_ONLY: toOrElse with a predicate: no word says when a value counts as missing"
    ),
    Map.entry(
      "WHEN_ROWS: a toOrElse whose predicate accepts a blank value, both ways",
      "OLDER_ONLY: toOrElse with a predicate: no word says when a value counts as missing"
    ),
    Map.entry(
      "WHEN_ROWS: a toOrElse whose predicate accepts the value, which takes the fallback",
      "OLDER_ONLY: toOrElse with a predicate: no word says when a value counts as missing"
    ),
    Map.entry(
      "WHEN_ROWS: a toOrElseGet whose predicate accepts the value, which takes the supplied fallback",
      "OLDER_ONLY: toOrElseGet with a predicate: no word says when a value counts as missing"
    ),
    Map.entry(
      "WHEN_ROWS: a value computed from the source under a predicate the source passes",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a value supplied into a record no source property fills, under a predicate the source fails, which leaves its default tree",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a value supplied into a record of values no write strategy allocates, under a predicate the source fails",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    ),
    Map.entry(
      "WHEN_ROWS: a value supplied into a record that reaches itself, under a predicate the source fails, which leaves it null",
      "OLDER_ONLY: when: a chain has no condition word; a method giving null and orElse say it, a different sentence"
    )
  );

  /**
   * Cells whose older form left a target property at its default, which a chain refuses until
   * {@code set(t).to(null)} says to leave it.
   */
  static final Set<String> AWAITS_NULL = Set.of(
    "BOTH_SIDES_PATHS: a forward-only path into a path",
    "BOTH_SIDES_PATHS: a path into a path whose first property pairs by name on both sides",
    "BOTH_SIDES_PATHS: a path of three steps through a null object on each side, which writes nothing",
    "BOTH_SIDES_PATHS: a path of three steps through a null second object on each side",
    "BOTH_SIDES_PATHS: a path of two steps into a path of three steps, building each object for a value",
    "BOTH_SIDES_PATHS: a path out of a bean source, written back through its setters",
    "BOTH_SIDES_PATHS: a path out of a property another row renames, which backward writes over",
    "BOTH_SIDES_PATHS: a path(...) of three steps into a path(...) of three steps, two rows sharing each prefix",
    "NESTED_TARGET_PATHS: a bean path of two steps through setters, building an object whose other primitive setter is left unwritten",
    "NESTED_TARGET_PATHS: a forward-only path of three steps given a null value",
    "NESTED_TARGET_PATHS: a record path of three steps",
    "NESTED_TARGET_PATHS: a record path of three steps read back through a null first object",
    "NESTED_TARGET_PATHS: a record path of three steps read back through a null second object",
    "NESTED_TARGET_PATHS: a record path of two steps building its object for a value",
    "NESTED_TARGET_PATHS: a record path of two steps given a null value, which builds nothing",
    "NESTED_TARGET_PATHS: a record path of two steps through a bean built by its builder",
    "SHORTHAND_PATHS: a target path(...) of three steps read back through a null first object",
    "SHORTHAND_PATHS: a target path(...) of two steps building its object for a value"
  );

  /** Cells a chain answers otherwise than the older form owes. */
  static final Map<String, Difference> DIFFERENCES = Map.ofEntries(
    Map.entry(
      "ALLOCATIONS: a class whose no-argument constructor is private",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$Box has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$Box has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ALLOCATIONS: a class with only a copy constructor, elements converted",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$Co has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$Co has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ALLOCATIONS: a list of an abstract class whose family default is not one of it",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: java.util.AbstractSequentialList has no instance of its own, and the class a rebuild builds in its place, java.util.ArrayList, is not a java.util.AbstractSequentialList. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: java.util.AbstractSequentialList has no instance of its own, and the class a rebuild builds in its place, java.util.ArrayList, is not a java.util.AbstractSequentialList. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ALLOCATIONS: a list of classes whose no-argument constructor is private",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$Box has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$Box has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ALLOCATIONS: a list of classes with only a copy constructor, elements converted",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$Co has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$Co has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ALLOCATIONS: a raw EnumMap from a raw map",
      new Difference(
        "refused: $SrcChain.CHAIN: java.util.EnumMap is built from the class of its keys, and this declaration names none. Declare its key type, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: java.util.EnumMap is built from the class of its keys, and this declaration names none. Declare its key type, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ALLOCATIONS: an abstract class whose family default is not one of it",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: java.util.AbstractSequentialList has no instance of its own, and the class a rebuild builds in its place, java.util.ArrayList, is not a java.util.AbstractSequentialList. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: java.util.AbstractSequentialList has no instance of its own, and the class a rebuild builds in its place, java.util.ArrayList, is not a java.util.AbstractSequentialList. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ALLOCATIONS: an interface of the adopter's own",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$Mine has no instance of its own, and the class a rebuild builds in its place, java.util.ArrayList, is not a io.github.eschizoid.telescope.codegen.$Mine. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$Mine has no instance of its own, and the class a rebuild builds in its place, java.util.ArrayList, is not a io.github.eschizoid.telescope.codegen.$Mine. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "CONSTRUCTIONS: package-private name-matched constructor",
      new Difference(
        "refused: $SrcChain.CHAIN: the mapper cannot build $Tgt, which has no builder, no constructor whose parameters are named after its fields, and no setters",
        "refused: IllegalStateException: io.github.eschizoid.telescope.codegen.$Tgt cannot be built by name — needs a static builder(), a no-arg constructor with setters, or exactly one public constructor whose arity matches the property count (1), whose parameter names are known, and whose parameter names line up with the getter-derived properties. Primary fix: compile the target class with javac -parameters or -g so its constructor arguments can be matched by name; inside a native image only -parameters keeps them. Or make it in a step, set(...).from(..., step).",
        "FIND: the processor says the target has no builder, no constructor named after its fields and no setters, though it has one only its own package reaches, and the runtime path refuses in words no chain leads"
      )
    ),
    Map.entry(
      "CONSTRUCTIONS: package-private static builder()",
      new Difference(
        "refused: $SrcChain.CHAIN: the mapper cannot build $Tgt, which has no builder, no constructor whose parameters are named after its fields, and no setters",
        "refused: IllegalStateException: io.github.eschizoid.telescope.codegen.$Tgt cannot be built by name — needs a static builder(), a no-arg constructor with setters, or exactly one public constructor whose arity matches the property count (1), whose parameter names are known, and whose parameter names line up with the getter-derived properties. Primary fix: compile the target class with javac -parameters or -g so its constructor arguments can be matched by name; inside a native image only -parameters keeps them. Or make it in a step, set(...).from(..., step).",
        "FIND: the processor says the target has no builder, no constructor named after its fields and no setters, though it has one only its own package reaches, and the runtime path refuses in words no chain leads"
      )
    ),
    Map.entry(
      "CONTAINER_CLASS_PAIRS: a list from a class that takes only a capacity",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$SA has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$SA has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "CONTAINER_CLASS_PAIRS: a list from a class whose no-argument constructor is private",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$SA has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$SA has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "CONTAINER_CLASS_PAIRS: a list into a class that takes only a capacity",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$TB has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$TB has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "CONTAINER_CLASS_PAIRS: a map from a class that takes only a capacity",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: io.github.eschizoid.telescope.codegen.$SA has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: io.github.eschizoid.telescope.codegen.$SA has no no-argument constructor a rebuild can call. A public one is called from anywhere, and a package-private or protected one only by a rebuild generated into its own package. Declare one, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "ENUM_CELLS: enums in an EnumSet, which no rebuild can build",
      new Difference(
        "refused: $SrcChain.CHAIN: field 'items': Deep map: java.util.EnumSet has no instance of its own, and the class a rebuild builds in its place, java.util.LinkedHashSet, is not a java.util.EnumSet. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "refused: IllegalStateException: $SrcChain.CHAIN: java.util.EnumSet has no instance of its own, and the class a rebuild builds in its place, java.util.LinkedHashSet, is not a java.util.EnumSet. Declare the field as a concrete container, or build it in a step, set(...).from(..., step).",
        "FIND: the generated mapper's refusal names the property and the engine, field 'items': Deep map:, and the runtime path's names neither, so the reader of the runtime one is not told which property"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: a date pattern the JDK does not compile is refused by name",
      new Difference(
        "refused: IllegalArgumentException: Pattern includes reserved character: '{'",
        "refused: IllegalArgumentException: Pattern includes reserved character: '{'",
        "RIGHT: the application's own constant compiles the pattern, so the JDK refuses it in its words before any chain is built, alike on both paths"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: a number pattern the JDK does not compile is refused by name",
      new Difference(
        "refused: IllegalArgumentException: Multiple decimal separators in pattern \"#.##.0\"",
        "refused: IllegalArgumentException: Multiple decimal separators in pattern \"#.##.0\"",
        "RIGHT: the application's own constant compiles the pattern, so the JDK refuses it in its words before any chain is built, alike on both paths"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T extends CharSequence> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<? super Integer>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Object>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? super java.lang.Integer>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T, U extends T> java.util.Map<T, U> forward(final T a) { return java.util.Map.of(); } from String into java.util.Map<String, ? extends Integer>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Map<String, Integer>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Map<String, ? extends java.lang.Integer>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? super T> a) { return java.util.List.of(); } from java.util.List<Integer> into java.util.List<? extends String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? extends java.lang.String>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? extends Integer[]>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Integer[]>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? extends java.lang.Integer[]>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<java.util.List<? extends T>> forward(final T a) { return java.util.List.of(); } from Integer into java.util.List<java.util.List<? extends CharSequence>>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<List<CharSequence>>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<List<? extends java.lang.CharSequence>>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<java.util.List<T>> forward(final T a) { return java.util.List.of(); } from String into java.util.List<java.util.List<? extends CharSequence>>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<List<CharSequence>>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<List<? extends java.lang.CharSequence>>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); } from String into java.util.Map<String, ? extends Number>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Map<String, Number>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Map<String, ? extends java.lang.Number>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Optional<T> forward(final T a) { return java.util.Optional.of(a); } from int into java.util.Optional<? extends Long>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, an Optional<Long>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, an Optional<? extends java.lang.Long>, takes it",
        "FIND: the processor writes the property's type with its wildcards resolved and its classes by simple name, where the runtime path writes the type as it is declared"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a forward-only target path through a class no write strategy builds",
      new Difference(
        "refused: $SrcCarrier.PATH0: set($Shape::getLabel) names $Shape::getLabel, which is no property of $Shape",
        "refused: IllegalStateException: $SrcCarrier.PATH0: $Shape is an interface, so the mapper cannot make one",
        "FIND: the processor refuses the word for naming a getter of an interface, the runtime path for an interface it cannot make: the two paths give different reasons"
      )
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a record path of three steps, null at its first object",
      new Difference(
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a record path of three steps, null at its second object",
      new Difference(
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a wrapper leaf into a primitive target and a primitive leaf into a wrapper target",
      new Difference(
        "refused: ValueRefused: m: a value is needed here ($Tgt.a is an int)",
        "refused: ValueRefused: m: a value is needed here ($Tgt.a is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a forward-only record path of three steps, null at its first object",
      new Difference(
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "NESTED_SOURCE_PATHS: a bean path of two steps through setters, a null object leaving a primitive setter unwritten",
      new Difference(
        "refused: ValueRefused: line: a value is needed here ($Tgt.count is an int)",
        "refused: ValueRefused: line: a value is needed here ($Tgt.count is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "NESTED_TARGET_PATHS: a wrapper source into a primitive leaf and a primitive source into a wrapper leaf",
      new Difference(
        "refused: ValueRefused: a: a value is needed here ($Mid.a is an int)",
        "refused: ValueRefused: a: a value is needed here ($Mid.a is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "SHORTHAND_PATHS: a source path(...) of three steps, null at its second object",
      new Difference(
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "refused: ValueRefused: customer: a value is needed here ($Tgt.zip is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "SHORTHAND_PATHS: a source path(...) of two steps through beans, a null object leaving a primitive setter unwritten",
      new Difference(
        "refused: ValueRefused: line: a value is needed here ($Tgt.count is an int)",
        "refused: ValueRefused: line: a value is needed here ($Tgt.count is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a fan-out through a transform giving null, into primitive targets",
      new Difference(
        "refused: ValueRefused: n: a value is needed here ($Tgt.x is an int)",
        "refused: ValueRefused: n: a value is needed here ($Tgt.x is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a fan-out of a null through a via row returning a primitive, into a bean's primitive properties",
      new Difference(
        "refused: ValueRefused: a: a value is needed here ($Tgt.x is an int)",
        "refused: ValueRefused: a: a value is needed here ($Tgt.x is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "COMPUTED_FROM_SOURCE: a null wrapper result into a primitive property",
      new Difference(
        "refused: ValueRefused: c: a value is needed here ($Tgt.c is an int)",
        "refused: ValueRefused: c: a value is needed here ($Tgt.c is an int)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "BUILT_IN_CELLS: a null wrapper widens to a primitive's default, and a String converts both ways on a forward-only mapper",
      new Difference(
        "refused: ValueRefused: n: a value is needed here ($Tgt.n is a long)",
        "refused: ValueRefused: n: a value is needed here ($Tgt.n is a long)",
        "RIGHT: a chain refuses a null a primitive would have to take, by design, where the older form writes the primitive's default or leaves the property as the class holds it"
      )
    ),
    Map.entry(
      "AUTO_DROPS: an unhinted source of a two-way mapper with no setter for a property backward writes",
      new Difference(
        "#0(id=\"x\", value=\"v\")",
        "#0(id=\"x\", value=\"v\")",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "BOTH_SIDES_PATHS: rows writing one leaf through a path apply in the order they came, in each direction",
      new Difference(
        "refused: $SrcCarrier.PATH0: $Dock.label is filled twice",
        "refused: IllegalStateException: $SrcCarrier.PATH0: $Dock.label is filled twice",
        "RIGHT: a chain refuses a property two words fill, where the older form applied its rows in order"
      )
    ),
    Map.entry(
      "BUILT_IN_CELLS: a widening inside a list on a mapper that converts both ways",
      new Difference(
        "#0(xs=[])",
        "#0(xs=[])",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "BUILT_IN_CELLS: a widening on a mapper that converts both ways",
      new Difference(
        "#0(n=1)",
        "#0(n=1)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "CYCLES: a nested pair on the cycle whose own bridge renames the property leading back",
      new Difference(
        "refused: $GroupCarrier.MAPPER: set($GroupDto::getChild).from($Group::getNode) gives a $Holder, which the child property, a $HolderDto, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $GroupCarrier.MAPPER: set($GroupDto::getChild).from($Group::getNode) gives a $Holder, which the child property, a $HolderDto, takes by no conversion a property of its name would",
        "GAP: a word giving an object of one class of the cell into a property of another converts it only through a mapper it names, where the older rename converted the nested pair by name; the chain needs a mapper of that pair declared and named"
      )
    ),
    Map.entry(
      "CYCLES: a nested pair whose own bridge transforms a property, on a cycle closing at a walked pair around it",
      new Difference(
        "#0(a=#1(m=#2(back=null, label=\"M\")))",
        "refused: IllegalStateException: $MidCarrier.MAPPER: set($MidDto::getBack).from($Mid::getBack, ...) is handed null for its mapper, which a mapper field holds until its class has set it: one declared after $MidCarrier.MAPPER, $MidCarrier.MAPPER itself, or one of a class whose initialisation started $MidCarrier's",
        "DEFECT: the refusal of the pair on the cycle says to leave its way back empty in the mapper of the walked pair, which fills that property with a word of its own; named by each other, the two mappers of two classes convert in generated code, and on the runtime path one holds the other while it is still null"
      )
    ),
    Map.entry(
      "ENUM_CELLS: a target enum with a constant the source lacks, below a sub-pair a lenient bridge shares, both ways",
      new Difference(
        "#0(inner=#1(status=Eb.A))",
        "#0(inner=#1(status=Eb.A))",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "ENUM_CELLS: a target enum with a constant the source lacks, both ways",
      new Difference(
        "#0(status=Eb.A)",
        "#0(status=Eb.A)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "ENUM_CELLS: a target enum with a constant the source lacks, in a list below a sub-pair a lenient bridge shares, both ways",
      new Difference(
        "#0(items=[])",
        "#0(items=[])",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "ENUM_CELLS: a target enum with a constant the source lacks, inside a list, both ways",
      new Difference(
        "#0(items=[])",
        "#0(items=[])",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "ENUM_CELLS: an enum pair below a sub-pair whose own bridge transforms it, where the sub-pair reaches back to the parent",
      new Difference(
        "#0(m=#1(status=Eb.A, back=null))",
        "#0(m=#1(status=Eb.A, back=null))",
        "RIGHT: on a cycle the way back is left empty in the pair's own mapper, which is right for any data; the older form converted the way back, here an empty list, as the lambda the refusal offers where the data never leads back does"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: a forward-only formatted row is refused by a mapper that converts both ways",
      new Difference(
        "#0(total=null)",
        "#0(total=null)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: a number pattern writing fewer digits than a value has is refused on a mapper that converts both ways",
      new Difference(
        "#0(n=\"1E0\")",
        "#0(n=\"1E0\")",
        "GAP: a chain formats through a DateTimeFormatter or DecimalFormat a step or a lambda holds, whose pattern no rule holds against the property's type when the chain is built, where the older row refused the pattern"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: a pattern naming a field the class lacks is refused",
      new Difference(
        "#0(opens=null)",
        "#0(opens=null)",
        "GAP: a chain formats through a DateTimeFormatter or DecimalFormat a step or a lambda holds, whose pattern no rule holds against the property's type when the chain is built, where the older row refused the pattern"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: a pattern whose text does not read back is refused on a mapper that converts both ways",
      new Difference(
        "#0(day=\"12/2026\")",
        "#0(day=\"12/2026\")",
        "RIGHT: the older form refused the pattern for its backward direction, and a chain formats forward only"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: a two-digit year reads another century back, and is refused on a mapper that converts both ways",
      new Difference(
        "#0(day=\"26-12-31\")",
        "#0(day=\"26-12-31\")",
        "RIGHT: the older form refused the pattern for its backward direction, and a chain formats forward only"
      )
    ),
    Map.entry(
      "FORMAT_CELLS: an Instant given no zone is refused, naming the overload that takes one",
      new Difference(
        "#0(at=null)",
        "#0(at=null)",
        "GAP: a chain formats through a DateTimeFormatter or DecimalFormat a step or a lambda holds, whose pattern no rule holds against the property's type when the chain is built, where the older row refused the pattern"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T extends CharSequence> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<? super String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Object>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? super java.lang.String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T extends Number> T forward(final java.util.List<T> a) { return a.get(0); } from java.util.List<Integer> into Comparable<Integer>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Comparable<Integer>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Comparable<Integer>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T, U extends T> java.util.List<U> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? extends Integer>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Integer>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? extends java.lang.Integer>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T, U extends T> java.util.List<U> forward(final T a) { return java.util.List.of(); } from String into java.util.List<Integer>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Integer>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Integer>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> %1$sChMap.RawSub<T> forward(final T a) { return new %1$sChMap.RawSub<T>(a); }   @SuppressWarnings({\"rawtypes\", \"unchecked\"}) public static final class RawSub<E> extends java.util.ArrayList { public RawSub(final Object e) { add(e); } } from String into java.util.List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> T forward(final T a) { return a; } from java.util.List into java.util.List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> T forward(final java.util.List<T> a) { return a.get(0); } from java.util.List<? extends String> into Comparable<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Comparable<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Comparable<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> T forward(final java.util.List<T> a) { return a.get(0); } from java.util.List<Integer> into long",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Long, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Long, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<? extends T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<? extends CharSequence>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? extends java.lang.CharSequence>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<CharSequence>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final T a) { return new java.util.ArrayList<>(java.util.List.of(a)); } from String into java.util.List<? super Integer>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Object>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? super java.lang.Integer>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }   public static final class EnumList<E extends Enum<E>> extends java.util.ArrayList<E> { public EnumList(final java.util.List<E> e) { super(e); } } from %1$sChMap.EnumList<?> into java.util.List<Comparable<?>>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Comparable<Object>>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Comparable<?>>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }   public static final class EnumList<E extends Enum<E>> extends java.util.ArrayList<E> { public EnumList(final java.util.List<E> e) { super(e); } } from %1$sChMap.EnumList<?> into java.util.List<Enum<?>>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Enum<Enum>>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Enum<?>>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }   public static final class EnumList<E extends Enum<E>> extends java.util.ArrayList<E> { public EnumList(final java.util.List<E> e) { super(e); } } from %1$sChMap.EnumList<?> into java.util.List<java.io.Serializable>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Serializable>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Serializable>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }   public static final class EnumList<E extends Enum<E>> extends java.util.ArrayList<E> { public EnumList(final java.util.List<E> e) { super(e); } } from %1$sChMap.EnumList<?> into java.util.List<java.lang.constant.Constable>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Constable>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Constable>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }   public static final class KvList<K, V extends K> extends java.util.ArrayList<V> { public KvList(final java.util.List<V> v) { super(v); } } from %1$sChMap.KvList<String, ?> into java.util.List<CharSequence>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }   public static final class KvList<K, V extends K> extends java.util.ArrayList<V> { public KvList(final java.util.List<V> v) { super(v); } } from %1$sChMap.KvList<String, ?> into java.util.List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); }   public static final class NodeList<N extends Comparable<N>> extends java.util.ArrayList<N> { public NodeList(final java.util.List<N> n) { super(n); } } from %1$sChMap.NodeList<?> into java.util.List<Comparable<?>>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Comparable<Object>>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Comparable<?>>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends T> a) { return java.util.List.copyOf(a); } from java.util.List<? extends Integer> into java.util.List<Integer>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Integer>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Integer>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends java.util.List<T>> a) { return a.get(0); } from java.util.List<? extends java.util.List<String>> into java.util.List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? extends java.util.Optional<T>> a) { return java.util.List.of(); } from java.util.List<? extends java.util.Optional<String>> into java.util.List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<? super T> a) { return java.util.List.of(); } from java.util.List<Integer> into java.util.List<? extends Number>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Number>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? extends java.lang.Number>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<T> a) { return a; } from java.util.List into java.util.List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? extends CharSequence[]>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence[]>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? extends java.lang.CharSequence[]>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? super Integer[]>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<Object>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<? super java.lang.Integer[]>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<String[]>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String[]>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String[]>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<java.util.List<? extends T>> forward(final T a) { return java.util.List.of(); } from String into java.util.List<java.util.List<? extends CharSequence>>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<List<CharSequence>>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<List<? extends java.lang.CharSequence>>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); } from String into java.util.Map<String, ? extends CharSequence>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Map<String, CharSequence>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Map<String, ? extends java.lang.CharSequence>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Optional<T> forward(final T a) { return java.util.Optional.of(a); } from int into java.util.Optional<? extends Number>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, an Optional<Number>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, an Optional<? extends java.lang.Number>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: Integer forward(final String a) { return a.length(); } from String into String",
      new Difference(
        "#0(child=\"1\")",
        "#0(child=\"1\")",
        "RIGHT: a step's value takes the built-in conversions, number to text here, where the older row refused it"
      )
    ),
    Map.entry(
      "GENERIC_RESULTS: java.util.List forward(final java.util.List<String> a) { return a; } from java.util.List<String> into java.util.List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) gives a List, which the child property, a List<String>, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) gives a List, which the child property, a List<String>, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a fan-out through a transform giving a wider type, into a record",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::x).from($Src::n, $Fn::forward) gives an Object, which the x property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::x).from($Src::n, $Fn::forward) gives an Object, which the x property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a fan-out through a via row giving a wider type, into a record",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::x).from($Src::a, $Via::forward) gives an Object, which the x property, a $Out, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::x).from($Src::a, $Via::forward) gives an Object, which the x property, a $Out, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a renamed property through a transform giving a wider type, into a bean whose one setter takes the property's type",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::n, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::n, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a renamed property through a transform giving a wider type, into a bean whose setters are overloaded",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::n, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::n, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a renamed property through a transform, into a bean whose setter is wider than its getter",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::n, $Fn::forward) gives a CharSequence, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::n, $Fn::forward) gives a CharSequence, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a CharSequence property a builder writes, with an overload for String that sorts after it",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a CharSequence, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a CharSequence, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a CharSequence property, a transform returning Object that holds a String",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a CharSequence, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a CharSequence, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a String property a builder writes, with an overload for Object, a transform returning Object",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a String property passed to a constructor, a transform returning Object that holds a String",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a String property with a variable-arity overload, a transform returning Object that holds a String",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a String property with one setter, a transform returning Object that holds a String",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a record's int component, a transform returning Number that holds an Integer",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a record's int component, a transform returning Number that is null",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward infers a list of a variable bounded by CharSequence, into a List<String> property",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward infers a list of a variable bounded by an interface, into a List<String> property",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns Object holding the child's class, into setters for it and for Object",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) gives an Object, which the child property, a $ChDto, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) gives an Object, which the child property, a $ChDto, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a list of its own variable, handed a String, into a List<CharSequence>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a list of its own variable, handed a String, into a List<String> property",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of a wildcard, into a List<String> property",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of the argument's, into a Collection<CharSequence>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Collection<CharSequence>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a Collection<CharSequence>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of the argument's, into a List<CharSequence>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<CharSequence>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of the argument's, into an ArrayList<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, an ArrayList<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, an ArrayList<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by the final class String, into a String property",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a String, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a String, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns its own variable and whose backward a variable bounded by CharSequence",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a CharSequence, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a CharSequence, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose overloaded forward infers a list of a variable bounded by CharSequence, into a List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: a via row with two forwards inferring from the argument, the one with the narrower bound into a List<String>",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) ends in a step whose method reference does not say the type it gives, so the mapper cannot check that the child property, a List<String>, takes it",
        "RIGHT: a step whose method returns a type variable says no type the chain can hold against the property, where the older row inferred it from the argument"
      )
    ),
    Map.entry(
      "RESULT_ROWS: an int property, a transform returning Number that holds an Integer",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: an int property, a transform returning Number that is null",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a Number, which the value property, an Integer, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "RESULT_ROWS: an int property, a transform returning Object that holds an Integer",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, an Integer, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, an Integer, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "SEALED_CELLS: a cycle through a case of a sealed field held by a nested pair with its own bridge",
      new Difference(
        "refused: $X.MAPPER: set($XDto::getShape).from($X::getS) gives a $Shape, which the shape property, a $ShapeDto, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $X.MAPPER: set($XDto::getShape).from($X::getS) gives a $Shape, which the shape property, a $ShapeDto, takes by no conversion a property of its name would",
        "GAP: a word giving an object of one class of the cell into a property of another converts it only through a mapper it names, where the older rename converted the nested pair by name; the chain needs a mapper of that pair declared and named"
      )
    ),
    Map.entry(
      "SEALED_CELLS: two sealed roots, one case renaming a property through its own bridge",
      new Difference(
        "refused: $SrcChain.CHAIN: no case of $Tgt can take $Bank of $Src, since each has a property $Bank lacks",
        "refused: IllegalStateException: $SrcChain.CHAIN: no case of $Tgt can take $Bank of $Src, since each has a property $Bank lacks",
        "GAP: a case of a sealed source whose own bridge renamed its properties pairs with no case, since a chain pairs cases by their property names and no word names a mapper for a case"
      )
    ),
    Map.entry(
      "SEALED_CELLS: two sealed roots, one case renaming a property through the bridge it declares beside one to another target",
      new Difference(
        "refused: $SrcChain.CHAIN: no case of $Tgt can take $Bank of $Src, since each has a property $Bank lacks",
        "refused: IllegalStateException: $SrcChain.CHAIN: no case of $Tgt can take $Bank of $Src, since each has a property $Bank lacks",
        "GAP: a case of a sealed source whose own bridge renamed its properties pairs with no case, since a chain pairs cases by their property names and no word names a mapper for a case"
      )
    ),
    Map.entry(
      "SETTER_TRANSFORMS: a forward result wider than the property's type, into a generic target whose setter is inherited",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a CharSequence, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a CharSequence, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "SETTER_TRANSFORMS: a forward result wider than the target property's type",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives an Object, which the value property, a String, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "SHARED_CONTAINED: Fsw public class FswSrc<T extends Integer> extends FswBase<FswBox<T>> {} into public class FswTgt extends FswBase<FswBox<? extends Number>> {}",
      new Difference(
        "refused: $SrcChain.CHAIN: Deep map: component 'v' is handed across unchanged from a side that holds it as io.github.eschizoid.telescope.codegen.$Box<? extends java.lang.Number> to a side that holds it as io.github.eschizoid.telescope.codegen.$Box<T>, whose class fixes the type arguments the value must fit. Nothing shows the value handed across to have arguments of those classes, and a value's type arguments, a container's elements included, are not checked as it is written, so the pair is refused. A value that is not copied across, a copied container's elements included, is held by both sides, so its arguments have to be the receiving side's own or contained by a wildcard there. Give both sides the same type arguments, hold the value through a wildcard such as ? extends, or convert it with a step on 'v', set(...).from(..., step).",
        "v=$Box[items=[1]], the input's own",
        "DEFECT: the processor refuses the chain for a value handed back from the target to the source, a direction a chain does not convert, where the runtime path converts it forward as the older lenient form does"
      )
    ),
    Map.entry(
      "SHARED_CONTAINED: Fsx public class FsxSrc<T extends FsxBox<Integer>> extends FsxBase<T> {} into public class FsxTgt extends FsxBase<FsxBox<? extends Number>> {}",
      new Difference(
        "refused: $SrcChain.CHAIN: Deep map: component 'v' is handed across unchanged from a side that holds it as io.github.eschizoid.telescope.codegen.$Box<? extends java.lang.Number> to a side that holds it as T, whose class fixes the type arguments the value must fit. Nothing shows the value handed across to have arguments of those classes, and a value's type arguments, a container's elements included, are not checked as it is written, so the pair is refused. A value that is not copied across, a copied container's elements included, is held by both sides, so its arguments have to be the receiving side's own or contained by a wildcard there. Give both sides the same type arguments, hold the value through a wildcard such as ? extends, or convert it with a step on 'v', set(...).from(..., step).",
        "v=$Box[items=[1]], the input's own",
        "DEFECT: the processor refuses the chain for a value handed back from the target to the source, a direction a chain does not convert, where the runtime path converts it forward as the older lenient form does"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a fan-out through one two-way conversion, with the runtime rows given the other way round",
      new Difference(
        "#0(x=null, y=null)",
        "#0(x=null, y=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a fan-out through via rows, with the runtime rows given the other way round",
      new Difference(
        "#0(x=null, y=null)",
        "#0(x=null, y=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a fan-out whose rows convert the property differently, by a two-way mapper",
      new Difference(
        "#0(a=null, b=null)",
        "#0(a=null, b=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property dropped and read through by a source path, with the runtime rows given the other way round",
      new Difference(
        "#0(a=null)",
        "#0(a=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property dropped and renamed, with the runtime rows given the other way round",
      new Difference(
        "#0(label=null)",
        "#0(label=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property dropped and then written into its namesake",
      new Difference(
        "#0(n=null)",
        "#0(n=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property dropped and written by a forward-only mapper, with the runtime rows given the other way round",
      new Difference(
        "#0(n=null)",
        "#0(n=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property dropped and written into a target path of two steps",
      new Difference(
        "#0(m=#1(name=null))",
        "#0(m=#1(name=null))",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property read through by a source path and dropped, by a forward-only mapper",
      new Difference(
        "#0(city=null)",
        "#0(city=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property written into a renamed target and its namesake by a two-way mapper",
      new Difference(
        "#0(label=null, n=null)",
        "#0(label=null, n=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property written into its namesake and then dropped, with the runtime rows given the other way round",
      new Difference(
        "#0(n=null)",
        "#0(n=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property written into three targets, with the runtime rows given the other way round",
      new Difference(
        "#0(a=null, b=null, c=null)",
        "#0(a=null, b=null, c=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a property written into two renamed targets by a two-way mapper",
      new Difference(
        "#0(a=null, b=null)",
        "#0(a=null, b=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a source path written into two targets by a two-way mapper",
      new Difference(
        "#0(a=null, b=null)",
        "#0(a=null, b=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a source property written into two target paths by a two-way mapper",
      new Difference(
        "#0(a=#1(name=null), b=#2(name=null))",
        "#0(a=#1(name=null), b=#2(name=null))",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a two-way source path through a bean whose setters write no property the path writes",
      new Difference(
        "#0(id=null, city=null)",
        "#0(id=null, city=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: a two-way source path through a class no write strategy builds",
      new Difference(
        "#0(label=null)",
        "#0(label=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: the same fan-out with the runtime rows given the other way round",
      new Difference(
        "#0(a=null, b=null)",
        "#0(a=null, b=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "SOURCES_CLAIMED_TWICE: the same namesake fan-out with the runtime rows given the other way round",
      new Difference(
        "#0(label=null, n=null)",
        "#0(label=null, n=null)",
        "RIGHT: a two-way mapper may not write one source property twice, since backward could not choose; a chain converts forward only"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property a path row reads, and a target property it writes",
      new Difference(
        "#0(a=null, c=null)",
        "#0(a=null, c=null)",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property beside a constant row",
      new Difference(
        "#0(a=null, c=\"k\")",
        "#0(a=null, c=\"k\")",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property beside a row given a path on both sides",
      new Difference(
        "#0(a=null, c=null)",
        "#0(a=null, c=null)",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property beside a row reading through a source path",
      new Difference(
        "#0(a=null, c=null)",
        "#0(a=null, c=null)",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property beside a row writing through a target path",
      new Difference(
        "#0(a=null, c=null)",
        "#0(a=null, c=null)",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a source property beside a toOrElse row",
      new Difference(
        "#0(a=null, c=\"d\")",
        "#0(a=null, c=\"d\")",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a target property a path row writes, and a source property it reads",
      new Difference(
        "#0(a=null, c=null)",
        "#0(a=null, c=null)",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "UNPAIRED_BESIDE: a target property whose namesake a rename reads, beside a constant row",
      new Difference(
        "#0(label=null, n=null, c=\"k\")",
        "#0(label=null, n=null, c=\"k\")",
        "RIGHT: a chain lets a source property go unread and fills a target property from the source property of its name, where the strict older form refused an unpaired property"
      )
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of Lists of a variable",
      new Difference(
        "#0(children=null)",
        "#0(children=null)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of a variable bounded by a class the mapper does not take",
      new Difference(
        "#0(children=null)",
        "#0(children=null)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of text into a Set of numbers, through a class converting one element",
      new Difference(
        "#0(children=null)",
        "#0(children=null)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List source whose element is ? extends Ch, into a mapper class whose backward takes any object",
      new Difference(
        "#0(children=null)",
        "#0(children=null)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "VIA_NEVER_FITS: a mapper whose backward returns a class the source's fixed property does not take, on a variable the target passes through",
      new Difference(
        "#0(child=#1(name=\"a\"))",
        "#0(child=#1(name=\"a\"))",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "VIA_NEVER_FITS: an Integer target, to a class whose backward takes a Comparable of another type",
      new Difference(
        "#0(children=null)",
        "#0(children=null)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a property both sides fix, to a mapper returning an interface the target's class implements",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $Named, which the child property, a $Label, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $Named, which the child property, a $Label, takes by no conversion a property of its name would",
        "GAP: a word giving an object of one class of the cell into a property of another converts it only through a mapper it names, where the older rename converted the nested pair by name; the chain needs a mapper of that pair declared and named"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a property read through a generic method bounded by the child, to a mapper overloaded for Object",
      new Difference(
        "child=ChDto:o:$Ch[name=a]",
        "child=ChDto:o:$Ch[name=a]",
        "RIGHT: javac chooses the overload a method reference names by the type the step before gives, Object through a generic method here, where the older row chose the overload by the value"
      )
    ),
    Map.entry(
      "WRITABLE_UNPAIRED: a source bean's getter-only property its builder writes",
      new Difference(
        "#0(value=\"y\")",
        "#0(value=\"y\")",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    ),
    Map.entry(
      "WRITABLE_UNPAIRED: a source bean's property with a setter",
      new Difference(
        "#0(value=null)",
        "#0(value=null)",
        "RIGHT: the older form refused for its backward direction, and a chain converts forward only"
      )
    )
  );

  /**
   * Cells that owe a refusal whose generated path and runtime path refuse for the cell's own reason
   * in words of their own, each with why the two texts rightly differ. Every other such cell gives
   * one reason on both paths.
   */
  static final Map<String, String> WORDS_DIFFER = Map.of();

  /**
   * Cells whose runtime path answers otherwise on the accessor substrate a native image uses than
   * on the JVM's, with what each path gives there and why. Read only when the column runs on that
   * substrate, where a cell here is held to it in place of its entry in {@link #DIFFERENCES}.
   */
  static final Map<String, Difference> IMAGE_DIFFERENCES = Map.of(
    "CYCLES: a nested pair whose own bridge transforms a property, on a cycle closing at a walked pair around it",
    new Difference(
      "#0(a=#1(m=#2(back=null, label=\"M\")))",
      "refused: IllegalStateException: map($Src.class).to($Tgt.class): map($A.class).to($ADto.class):" +
        " map($Mid.class).to($MidDto.class): set($MidDto::getBack).from($Mid::getBack, ...) is handed null for" +
        " its mapper, which a mapper field holds until its class has set it: one declared after" +
        " map($Mid.class).to($MidDto.class), map($Mid.class).to($MidDto.class) itself, or one of a class whose" +
        " initialisation started map($Mid.class).to($MidDto's",
      "GAP: a chain the cycle hands its mapper before the class holding that mapper has set it is resolved on" +
        " the JVM by reading the field once it is set, and the runtime path cannot read a field inside a native" +
        " image; the refusal also writes the chain's words where its sentence wants the class holding it"
    )
  );

  private ChainColumnRegisters() {}

  /** What is wrong with {@code outcome} against the registers, or null. */
  static String problem(final ChainColumn.Outcome outcome) {
    final var key = outcome.cell().key();
    return switch (outcome.verdict()) {
      case HELD -> UNSAYABLE.containsKey(key) ||
      AWAITS_NULL.contains(key) ||
      (ChainColumn.IMAGE ? IMAGE_DIFFERENCES.containsKey(key) : DIFFERENCES.containsKey(key))
        ? key + ": converts as owed, yet is registered"
        : null;
      case UNSAYABLE -> outcome.note().equals(UNSAYABLE.get(key)) ? null : key + ": cannot be said, " + outcome.note();
      case AWAITS_NULL -> AWAITS_NULL.contains(key)
        ? null
        : key + ": refused, nothing fills a target: " + outcome.generated();
      case DIFFERS -> {
        final var registered =
          ChainColumn.IMAGE && IMAGE_DIFFERENCES.containsKey(key) ? IMAGE_DIFFERENCES.get(key) : DIFFERENCES.get(key);
        yield registered != null &&
        led(registered.generated()).equals(led(outcome.generated())) &&
        led(registered.runtime()).equals(led(outcome.runtime()))
          ? null
          : key +
            ": owed " +
            outcome.owed() +
            ", generated gave " +
            outcome.generated() +
            ", runtime gave " +
            outcome.runtime() +
            (outcome.note() == null ? "" : " (" + outcome.note() + ")");
      }
    };
  }

  /**
   * {@code answer} as the registers compare it: as given on the JVM, and with the chains a refusal
   * is led by taken out on the image substrate, which names by its words a chain the JVM names by
   * its field.
   */
  private static String led(final String answer) {
    return ChainColumn.IMAGE ? ChainColumn.unled(answer) : answer;
  }

  /** The entries of {@code family} no cell in {@code seen} reached. */
  static List<String> unreached(final String family, final Set<String> seen) {
    final var out = new ArrayList<String>();
    for (final var key : UNSAYABLE.keySet())
      if (key.startsWith(family + ": ") && !seen.contains(key)) out.add(key + ": unreached");
    for (final var key : AWAITS_NULL)
      if (key.startsWith(family + ": ") && !seen.contains(key)) out.add(key + ": unreached");
    for (final var key : DIFFERENCES.keySet())
      if (key.startsWith(family + ": ") && !seen.contains(key)) out.add(key + ": unreached");
    for (final var key : WORDS_DIFFER.keySet())
      if (key.startsWith(family + ": ") && !seen.contains(key)) out.add(key + ": unreached");
    for (final var key : IMAGE_DIFFERENCES.keySet())
      if (ChainColumn.IMAGE && key.startsWith(family + ": ") && !seen.contains(key)) out.add(key + ": unreached");
    return out;
  }

  /**
   * Appends {@code outcome} to the file the {@code telescope.chainColumn.report} property names, if
   * any.
   */
  static void report(final ChainColumn.Outcome outcome) {
    final var file = System.getProperty("telescope.chainColumn.report");
    if (file == null) return;
    try {
      Files.writeString(
        Path.of(file),
        outcome.line().replace('\n', ' ') + "\n",
        StandardCharsets.UTF_8,
        StandardOpenOption.CREATE,
        StandardOpenOption.APPEND
      );
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}

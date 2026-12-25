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
      "CYCLES: a nested pair on the cycle whose own bridge computes a value",
      "GAP: compute from a supplier: a chain has to(value), made once, and using for a bean's method, and no word calls a supplier for each value"
    ),
    Map.entry(
      "CYCLES: a nested pair on the cycle whose own bridge renames the property leading back",
      "GAP: a mapper below the chain's own pair is named only by a chain of the pair holding it, which would have to be declared for every pair between"
    ),
    Map.entry(
      "CYCLES: a nested pair whose own bridge transforms a property, on a cycle closing at a walked pair around it",
      "GAP: a mapper below the chain's own pair is named only by a chain of the pair holding it, which would have to be declared for every pair between"
    ),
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
      "ENUM_CELLS: an enum pair two levels below a sub-pair a lenient bridge shares, where the lower pair's own bridge converts it",
      "GAP: a mapper below the chain's own pair is named only by a chain of the pair holding it, which would have to be declared for every pair between"
    ),
    Map.entry(
      "FORMAT_CELLS: a date formats forward and parses back",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a date pattern the JDK does not compile is refused by name",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a date that does not parse fails naming the target property, the text and the format",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a forward-only formatted row is refused by a mapper that converts both ways",
      "GAP: toFormattedNumberOneWay: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a fraction does not read back into an int",
      "GAP: toFormattedNumber: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a locale given as a call",
      "GAP: toFormattedNumberOneWay: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a null date converts to null both ways, and patch keeps the source's",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a number formats forward only in the default locale",
      "GAP: toFormattedNumberOneWay: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a number pattern the JDK does not compile is refused by name",
      "GAP: toFormattedNumber: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a number pattern writing fewer digits than a value has is refused on a mapper that converts both ways",
      "GAP: toFormattedNumber: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a number with text after it fails rather than reading the number before it",
      "GAP: toFormattedNumber: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a pattern computed when the mapper is built",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a pattern held in a constant, and one that does not read back, format forward only",
      "GAP: toFormattedOneWay: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a pattern naming a field the class lacks is refused",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a pattern whose text does not read back is refused on a mapper that converts both ways",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a two-digit year reads another century back, and is refused on a mapper that converts both ways",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: a zone given as a call",
      "GAP: toFormattedOneWay: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: an Instant given no zone is refused, naming the overload that takes one",
      "GAP: toFormattedOneWay: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: an Instant is written and read in the zone a static final field holds",
      "GAP: toFormatted: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: null text reads back into a primitive as its default, and a pattern outside ASCII is held as written",
      "GAP: toFormattedNumber: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "FORMAT_CELLS: numbers of each class format forward and parse back exactly",
      "GAP: toFormattedNumber: a format is a step of a DateTimeFormatter constant, which a row names as text"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T extends CharSequence> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<? super Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T extends CharSequence> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<? super String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T extends Comparable<T>> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from java.sql.Timestamp into java.util.List<java.sql.Timestamp>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T, U extends T> java.util.List<U> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? extends Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T, U extends T> java.util.List<U> forward(final T a) { return java.util.List.of(); } from String into java.util.List<Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T, U extends T> java.util.Map<T, U> forward(final T a) { return java.util.Map.of(); } from String into java.util.Map<String, ? extends Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T, U extends T> java.util.Map<T, U> forward(final T a) { return java.util.Map.of(); } from String into java.util.Map<String, Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> %1$sChMap.RawSub<T> forward(final T a) { return new %1$sChMap.RawSub<T>(a); }   @SuppressWarnings({\"rawtypes\", \"unchecked\"}) public static final class RawSub<E> extends java.util.ArrayList { public RawSub(final Object e) { add(e); } } from String into java.util.List<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> T forward(final T a) { return a; } from java.util.List into java.util.List<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.ArrayList<T> forward(final T a) { return new java.util.ArrayList<>(java.util.List.of(a)); } from String into java.util.List<Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Collection<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<? extends T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<? extends CharSequence>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<? extends T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.ArrayList<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<CharSequence>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final T a) { return java.util.List.of(a); } from String into java.util.List<Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final T a) { return new java.util.ArrayList<>(java.util.List.of(a)); } from String into java.util.List<? super Integer>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T> forward(final java.util.List<java.util.List<T>> a) { return a.get(0); } from java.util.List<? extends java.util.List<String>> into java.util.List<String>",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? extends CharSequence[]>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? extends Integer[]>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<? super Integer[]>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<Integer[]>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<T[]> forward(final T a) { return java.util.List.of(); } from String into java.util.List<String[]>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<java.util.List<? extends T>> forward(final T a) { return java.util.List.of(); } from Integer into java.util.List<java.util.List<? extends CharSequence>>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<java.util.List<? extends T>> forward(final T a) { return java.util.List.of(); } from String into java.util.List<java.util.List<? extends CharSequence>>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<java.util.List<T>> forward(final T a) { return java.util.List.of(); } from String into java.util.List<java.util.List<? extends CharSequence>>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.List<java.util.List<T>> forward(final T a) { return java.util.List.of(java.util.List.of(a)); } from String into java.util.List<java.util.Set<String>>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); } from String into java.util.Map<String, ? extends CharSequence>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); } from String into java.util.Map<String, ? extends Number>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "GENERIC_RESULTS: <T> java.util.Map<T, T> forward(final T a) { return java.util.Map.of(a, a); } from String into java.util.Map<String, CharSequence>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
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
      "RENAMED_CONVERSIONS: a renamed list through a via row converting each element, both ways",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a renamed property through a transform beside a value computed into the property of its own name",
      "GAP: compute from a supplier: a chain has to(value), made once, and using for a bean's method, and no word calls a supplier for each value"
    ),
    Map.entry(
      "RENAMED_CONVERSIONS: a renamed property through a via row beside a value computed into the property of its own name",
      "GAP: compute from a supplier: a chain has to(value), made once, and using for a bean's method, and no word calls a supplier for each value"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward infers a list of a variable bounded by CharSequence, into a List<String> property",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward infers a list of a variable bounded by an interface, into a List<String> property",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns ArrayList<String>, into a List<String> property",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a list of its own variable, handed a String, into a List<CharSequence>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a list of its own variable, handed a String, into a List<String> property",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of a wildcard, into a List<String> property",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of the argument's, into a Collection<CharSequence>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of the argument's, into a List<CharSequence>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns a variable bounded by a list of the argument's, into an ArrayList<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose forward returns its own variable, handed an ArrayList<String>, into a List<String> property",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row whose overloaded forward infers a list of a variable bounded by CharSequence, into a List<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "RESULT_ROWS: a via row with two forwards inferring from the argument, the one with the narrower bound into a List<String>",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "ROW_FILLED_NAMESAKES: a compute row filling a target property the source also has",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "SEALED_CELLS: a cycle through a case of a sealed field held by a nested pair with its own bridge",
      "GAP: a mapper below the chain's own pair is named only by a chain of the pair holding it, which would have to be declared for every pair between"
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
      "VIA_CONTAINERS: a List property both sides type by a variable",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property holding a null element",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property whose mapper class also converts the whole list into an inferred result",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property whose mapper class also converts the whole list into an inferred result, a source generic over its element",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property whose mapper class also converts the whole list, a source fixed to the child",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property whose mapper class also converts the whole list, a source generic over its element",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property whose mapper class converts the whole list one way declared and back inferred",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property whose source element is ? extends Ch, through the mapper class",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property whose target element is ? extends ChDto, through the mapper class",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property, a source fixed to the child",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a List property, a source generic over its element",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a Map property's values, a source fixed to the child",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a Map property's values, a source generic over its element",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a Set property, a source fixed to the child",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: a Set property, a source generic over its element",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_CONTAINERS: an Optional property, a source fixed to the child",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_CONTAINERS: an Optional property, a source generic over its element",
      "GAP: javac cannot type a step through a generic class used raw, and from takes no type witness the older row was given"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of Lists of a variable",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of Lists of the child",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of a variable bounded by a class the mapper does not take",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List of text into a Set of numbers, through a class converting one element",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List source whose element is ? extends Ch, into a mapper class whose backward takes any object",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a List source whose element is ? super Ch, through the mapper class",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a Map whose keys are a variable",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a Map whose keys are the child",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a String property, to a class whose forward takes a Comparable of another type",
      "RIGHT_REFUSAL: javac refuses a step whose parameter does not take the value, which the older row cast at run time"
    ),
    Map.entry(
      "VIA_NEVER_FITS: a child source into a List target",
      "GAP: a via class converting each element of a container: each takes a mapper, and no word makes one of a method"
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
      "CYCLES: a nested pair on the cycle whose own bridge fills a constant",
      new Difference(
        "#0(h=#1(back=null, tag=\"k\"))",
        "refused: IllegalStateException: $HolderCarrier.MAPPER: set($HolderDto::getBack).from($Holder::getBack, ...) is handed null for its mapper, which a mapper field holds until its class has set it: one declared after $HolderCarrier.MAPPER, $HolderCarrier.MAPPER itself, or one of a class whose initialisation started $HolderCarrier's",
        "GAP: a pair on a cycle with words of its own can be named only by its own field, which is null while that field is initialised; the processor's refusal of the chain suggests that very word"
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
        "#0(m=#1(status=Eb.A, back=[]))",
        "refused: IllegalStateException: $MidCarrier.MAPPER: each($MidDto::back, ...) is handed null for its mapper, which a mapper field holds until its class has set it: one declared after $MidCarrier.MAPPER, $MidCarrier.MAPPER itself, or one of a class whose initialisation started $MidCarrier's",
        "GAP: a pair on a cycle with words of its own can be named only by its own field, which is null while that field is initialised; the processor's refusal of the chain suggests that very word"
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
      "NESTED_SOURCE_PATHS: a bean path of two steps through setters, a null object leaving a primitive setter unwritten",
      new Difference(
        "#0(count=99, sku=null, total=2)",
        "#0(count=0, sku=null, total=2)",
        "DEFECT: on the runtime path a chain reading through a null object writes the primitive default through the setter, where its generated mapper and the older form leave the property unwritten"
      )
    ),
    Map.entry(
      "RAW_WRITES: a transform result into a generic record with a second constructor of the same arity",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a CharSequence, which the value property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a CharSequence, which the value property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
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
      "RENAMED_CONVERSIONS: a fan-out through a transform into a bean whose first target's setter takes the getter's type and the second's the result's",
      new Difference(
        "refused: $SrcCarrier.MAPPER: @Bridge: Property 'y' of $Tgt is read as java.lang.CharSequence, but its setter setY(java.lang.String) takes java.lang.String, so a value of the property's type cannot be written through it. Declare the setter with the getter's type, or write the property through a conversion that produces java.lang.String.",
        "#0(x=\"#7\", y=\"S:#7\")",
        "DEFECT: the generated mapper refuses a setter taking a narrower class than its getter gives, in the older form's words naming @Bridge, while the runtime path writes through it as the older form does"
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
      "RENAMED_CONVERSIONS: the same fan-out with its rows given the other way round",
      new Difference(
        "refused: $SrcCarrier.MAPPER: @Bridge: Property 'y' of $Tgt is read as java.lang.CharSequence, but its setter setY(java.lang.String) takes java.lang.String, so a value of the property's type cannot be written through it. Declare the setter with the getter's type, or write the property through a conversion that produces java.lang.String.",
        "#0(x=\"#7\", y=\"S:#7\")",
        "DEFECT: the generated mapper refuses the chain in the older form's words, naming @Bridge, where the runtime path, applying its words in the order the target declares them, writes the property once"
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
      "RESULT_ROWS: a via row whose forward returns Object holding the child's class, into setters for it and for Object",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) gives an Object, which the child property, a $ChDto, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::child, $ChMap::forward) gives an Object, which the child property, a $ChDto, takes by no conversion a property of its name would",
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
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
      "SHORTHAND_PATHS: a source path(...) of two steps through beans, a null object leaving a primitive setter unwritten",
      new Difference(
        "#0(count=99, sku=null, total=2)",
        "#0(count=0, sku=null, total=2)",
        "DEFECT: on the runtime path a chain reading through a null object writes the primitive default through the setter, where its generated mapper and the older form leave the property unwritten"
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
      "VARIABLE_TRANSFORMS: a bean property typed by the bean's variable, both ways",
      new Difference(
        "#0(value=\"<7>\") (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>])",
        "#0(value=\"<7>\")",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a bean property written and read through generic methods, into a backward taking a parameterized class",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a List<String>, which the value property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getValue).from($Src::getValue, $Fn::forward) gives a List<String>, which the value property, a T, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source list of the source's variable, both ways",
      new Difference(
        "#0(value=\"2:[1, 2]\") (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>, /io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:12: found raw type: java.util.List   missing type arguments for generic class java.util.List<E>, /io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:14: unchecked method invocation: method forward in class io.github.eschizoid.telescope.codegen.$Fn is applied to given types   required: java.util.List<java.lang.Object>   found:    java.util.List, /io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:14: unchecked conversion   required: java.util.List<java.lang.Object>   found:    java.util.List])",
        "#0(value=\"2:[1, 2]\")",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source list of the source's variable, through the transform's overload for a list",
      new Difference(
        "#0(value=2) (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>, /io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:12: found raw type: java.util.List   missing type arguments for generic class java.util.List<E>, /io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:14: unchecked method invocation: method forward in class io.github.eschizoid.telescope.codegen.$Fn is applied to given types   required: java.util.List<java.lang.Object>   found:    java.util.List, /io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:14: unchecked conversion   required: java.util.List<java.lang.Object>   found:    java.util.List])",
        "#0(value=2)",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source property typed by a variable bounded by Number, both ways",
      new Difference(
        "#0(value=\"8\") (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<T>])",
        "#0(value=\"8\")",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source property typed by the source's variable, both ways",
      new Difference(
        "#0(value=\"<7>\") (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>])",
        "#0(value=\"<7>\")",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a source property typed by the source's variable, forward only",
      new Difference(
        "#0(value=\"<7>\") (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>])",
        "#0(value=\"<7>\")",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a target property typed by the target's variable, both ways",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives an Object, which the value property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives an Object, which the value property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
      )
    ),
    Map.entry(
      "VARIABLE_TRANSFORMS: a target property typed by the target's variable, into a backward taking a parameterized class",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a List<String>, which the value property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::value).from($Src::value, $Fn::forward) gives a List<String>, which the value property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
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
        "RIGHT: set fixes the property's type, and a step declared to give a wider type is refused when the chain is built, where the older row cast the value at run time"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a property both sides pass through, to a mapper whose forward takes its own variable",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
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
      "VIA_VARIABLES: a property the source fixes and the target passes through, to a backward returning an interface",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a property the source fixes and the target passes through, to a backward returning another class",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a property the source fixes to the child and the target passes through",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::getChild).from($Src::getChild, $ChMap::forward) gives a $ChDto, which the child property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a source record typed by a variable bounded by the child, to a mapper overloaded for Object",
      new Difference(
        "child=ChDto:A (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>])",
        "child=ChDto:A",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a source record typed by a variable bounded by the child, to a mapper overloaded for String",
      new Difference(
        "child=ChDto:A (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>])",
        "child=ChDto:A",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a source record typed by its own variable bounded by the child",
      new Difference(
        "child=ChDto:A (generated code warns: [/io/github/eschizoid/telescope/codegen/$SrcCarrier_MAPPER.java:11: found raw type: io.github.eschizoid.telescope.codegen.$Src   missing type arguments for generic class io.github.eschizoid.telescope.codegen.$Src<X>])",
        "child=ChDto:A",
        "DEFECT: the generated mapper of a chain over a generic class used raw warns about raw types, which fails a build compiling generated code with -Werror; the older form generates none"
      )
    ),
    Map.entry(
      "VIA_VARIABLES: a target record typed by its own variable",
      new Difference(
        "refused: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) gives a $ChDto, which the child property, an Object, takes by no conversion a property of its name would",
        "refused: IllegalStateException: $SrcCarrier.MAPPER: set($Tgt::child).from($Src::child, $ChMap::forward) gives a $ChDto, which the child property, a Y, takes by no conversion a property of its name would",
        "DEFECT: a step giving a value of a class is refused for a property typed Object or by a type variable, which can hold any value"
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

  private ChainColumnRegisters() {}

  /** What is wrong with {@code outcome} against the registers, or null. */
  static String problem(final ChainColumn.Outcome outcome) {
    final var key = outcome.cell().key();
    return switch (outcome.verdict()) {
      case HELD -> UNSAYABLE.containsKey(key) || AWAITS_NULL.contains(key) || DIFFERENCES.containsKey(key)
        ? key + ": converts as owed, yet is registered"
        : null;
      case UNSAYABLE -> outcome.note().equals(UNSAYABLE.get(key)) ? null : key + ": cannot be said, " + outcome.note();
      case AWAITS_NULL -> AWAITS_NULL.contains(key)
        ? null
        : key + ": refused, nothing fills a target: " + outcome.generated();
      case DIFFERS -> {
        final var registered = DIFFERENCES.get(key);
        yield registered != null &&
        registered.generated().equals(outcome.generated()) &&
        registered.runtime().equals(outcome.runtime())
          ? null
          : key +
            ": owed " +
            outcome.owed() +
            ", generated gave " +
            outcome.generated() +
            ", runtime gave " +
            outcome.runtime();
      }
    };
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

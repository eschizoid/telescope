# How do I map…

Each line is a word of `map(Source.class).to(Target.class)`. `MappingHowToTest` compiles and runs every one of them,
with the annotation processor and without it.

| How do I…                                  | Write                                                                              |
| ------------------------------------------ | ---------------------------------------------------------------------------------- |
| fill a property from several of the source | `.set(Customer::greeting).from(r -> "Dear " + r.firstName() + " " + r.lastName())` |
| fall back to another property              | `.set(Contact::phone).from(r -> r.mobile() != null ? r.mobile() : r.home())`       |
| keep a list filtered or sorted             | `.set(Customer::tags).from(r -> r.tags().stream().sorted().toList())`              |
| fill a renamed property of another type    | `.set(Address::country).from(CustomerRow::countryCode)`                            |
| make a nested object of a flat row         | `.set(Customer::name).from(NAME)`, `NAME` a mapper of the row                      |
| read a value inside an object that is null | `.set(ExportRow::city).from(Customer::address, Address::city)`, steps              |

A `from` is one lambda of one expression, or method references. A lambda takes the whole source, and Java checks what it
gives against the property, type arguments included, so a lambda giving a `List<Integer>` into a `List<String>` does not
compile; leave its parameter's type out, since a typed parameter takes an overload Java checks nothing on, and the
mapper refuses it. Method references are steps, each taking what the one before gave, and a null between them gives null
without calling the rest: that is the way to read inside an object that may be null, which a lambda does not do for you.
Anything longer than one expression goes in a static method the `from` names; a lambda with a block body, or a lambda
among other steps, stops the build with the line to write. A step that fails keeps its exception and message, and the
stack trace names the mapper and the property it was filling:
`Suppressed: MappedAt: in Clinic.EVENT, set(CalendarEvent::start)`.

A renamed property converts as a property of the same name would, element by element: text fills an enum, a number or a
boolean, an `int` fills a `long`, and a `List<Integer>` fills a `Set<String>`. What converts by no such rule, a date
written as text, a `long` into an `int`, or a value into an `Optional`, is refused with the step to add, such as
`.from(CustomerRow::birthDate, LocalDate::parse)`, or the method to write. A step whose method reference does not say
the type it gives, as `List::copyOf` does not, is refused too, since nothing can check what it hands the property.

`from(NAME)` hands the whole source to another mapper, which makes the nested object; the generated code calls `NAME`'s
own, and the beans `NAME` asks come along.

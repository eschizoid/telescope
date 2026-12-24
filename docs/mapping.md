# How do I map…

Each line is a word of `map(Source.class).to(Target.class)`. `MappingHowToTest` compiles and runs every one of them,
with the annotation processor and without it.

| How do I…                                  | Write                                                             |
| ------------------------------------------ | ----------------------------------------------------------------- |
| fill a property from several of the source | `.set(Customer::greeting).from(Texts::greeting)`, a static method |
| fall back to another property              | `.set(Contact::phone).from(Texts::mobileOrHome)`, a static method |
| keep a list filtered or sorted             | `.set(Customer::tags).from(CustomerRow::tags, Texts::sorted)`     |
| fill a renamed property of another type    | `.set(Address::country).from(CustomerRow::countryCode)`           |
| make a nested object of a flat row         | `.set(Customer::name).from(NAME)`, `NAME` a mapper of the row     |
| make a flat row of nested objects          | `.set(ExportRow::city).from(Customer::address, Address::city)`    |

A static method taking the whole source is the way to read several of its properties, or to choose between them:

```java
final class Texts {

  static String greeting(CustomerRow row) {
    return "Dear " + row.firstName() + " " + row.lastName();
  }

  static String mobileOrHome(CustomerRow row) {
    return row.mobile() != null ? row.mobile() : row.home();
  }

  static List<String> sorted(List<String> tags) {
    return tags.stream().sorted().toList();
  }
}
```

A renamed property converts as a property of the same name would, element by element: text fills an enum, a number or a
boolean, an `int` fills a `long`, and a `List<Integer>` fills a `Set<String>`. What converts by no such rule, a date
written as text, a `long` into an `int`, or a value into an `Optional`, is refused with the step to add, such as
`.from(CustomerRow::birthDate, LocalDate::parse)`, or the method to write. A step whose method reference does not say
the type it gives, as `List::copyOf` does not, is refused too, since nothing can check what it hands the property.

`from(NAME)` hands the whole source to another mapper, which makes the nested object; the generated code calls `NAME`'s
own, and the beans `NAME` asks come along.

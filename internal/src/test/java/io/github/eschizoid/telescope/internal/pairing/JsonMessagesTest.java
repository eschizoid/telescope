package io.github.eschizoid.telescope.internal.pairing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The text of the refusals telescope-jackson's JSON binder gives, which it raises in these words
 * for a value, a missing key and a type it cannot read.
 */
class JsonMessagesTest {

  @Test
  @DisplayName("a refused value names its path, the reason and its position, never the value")
  void notAValue() {
    assertEquals(
      "lines[1].quantity is not a number, at line 3, column 18",
      PairingMessages.jsonNotAValue("lines[1].quantity", "lines[1].quantity", "not a number", 3, 18)
    );
    assertEquals(
      "partner.partner_id is not text, at line 1, column 30",
      PairingMessages.jsonNotAValue("partner.id", "partner.partner_id", "not text", 1, 30)
    );
    assertEquals(
      "the value is not a valid value, at line 1, column 1",
      PairingMessages.jsonNotAValue("", "", "not a valid value", 1, 1)
    );
  }

  @Test
  @DisplayName("a missing required key names where it is missing and its position, and nothing of the target")
  void missingRequired() {
    assertEquals(
      "lines[0].sku is missing, at line 1, column 24",
      PairingMessages.jsonMissingRequired("lines[0]", "lines[0]", List.of("sku"), 1, 24)
    );
    assertEquals(
      "partner_info.partner_id is missing, at line 1, column 17",
      PairingMessages.jsonMissingRequired("partner", "partner_info", List.of("partner_id"), 1, 17)
    );
    assertEquals(
      "2 values are wrong: a, b, at line 1, column 2",
      PairingMessages.jsonMissingRequired("", "", List.of("a", "b"), 1, 2)
    );
  }

  @Test
  @DisplayName("each build-time refusal names the property, the type and the way out")
  void buildTime() {
    assertEquals(
      "TelescopeJson.fromJson: component 'value' of Holder is declared T and no row names it: reason",
      PairingMessages.jsonUnbindable("component", "value", "Holder", "T", "reason")
    );
    assertEquals(
      "TelescopeJson.fromJson: a.Shape is neither a record nor a class with properties to bind, so no JSON object" +
        " can build it",
      PairingMessages.jsonNotBindable("a.Shape")
    );
    assertEquals(
      "TelescopeJson.fromJson: a row names 'x', which is not a component or property of Line. Known fields: [sku].",
      PairingMessages.jsonRowOffTarget("x", "Line", List.of("sku"))
    );
    assertEquals(
      "TelescopeJson.fromJson: two rows name 'sku' of Line; keep one",
      PairingMessages.jsonDuplicateRow("sku", "Line")
    );
    assertEquals(
      "TelescopeJson.fromJson: a row names 'zip' of Address, which Line never holds, so the row would never be read",
      PairingMessages.jsonRowNeverReached("zip", "Address", "Line")
    );
    assertEquals(
      "TelescopeJson.fromJson: 'left' and 'right' of Pair both read the key \"left\", and a JSON value is read" +
        " once; give one of them another key with @JsonProperty or a row, or drop the @JsonAlias that names it",
      PairingMessages.jsonKeyReadTwice("left", "left", "right", "Pair")
    );
    assertEquals(
      "TelescopeJson.fromJson: property 'name' of Customer is named \"f\" and \"s\" by @JsonProperty on the" +
        " members it is written through, and a JSON value is read from one key; give them one name",
      PairingMessages.jsonKeyNamedTwice("property", "name", "Customer", List.of("f", "s"))
    );
    assertEquals(
      "TelescopeJson.fromJson: Partner carries @JsonNaming on the class, which JsonBinder does not read; it" +
        " reads @JsonProperty, @JsonAlias and @JsonIgnore only. Read Partner with Jackson databind, or remove the" +
        " annotation",
      PairingMessages.jsonAnnotationUnsupported("JsonNaming", "the class", "Partner")
    );
    assertEquals(
      "TelescopeJson.fromJson: constant RED of Color carries @JsonProperty, which JsonBinder does not read; it" +
        " reads an enum constant by its exact name. Read the type holding it with Jackson databind, or remove the" +
        " annotation",
      PairingMessages.jsonEnumConstantRenamed("Color", "RED", "JsonProperty")
    );
  }

  @Test
  @DisplayName("a name takes the article its first sound takes, an initialism by its first letter's name")
  void withArticle() {
    for (final var expected : List.of(
      "an Order",
      "an int",
      "an Instant",
      "a List",
      "a UUID",
      "a URI",
      "a URL",
      "an SKU",
      "an HTTPClient",
      "an XMLNode",
      "a BigDecimal",
      "a Unit",
      "a User",
      "an Umbrella",
      "a Euro",
      "a OneOf"
    )) {
      assertEquals(expected, PairingMessages.withArticle(expected.substring(expected.indexOf(' ') + 1)));
    }
  }
}

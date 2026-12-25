package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.SETTERS;
import static io.github.eschizoid.telescope.mapping.Mapping.writeBeans;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.ContainerCopy;
import io.github.eschizoid.telescope.conversion.Reports;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Pins how a mapper fills a collection through the owner's adder, and that a refill handed the
 * target's own container leaves it as it is.
 */
class MapperIntoCollectionTest {

  record Bag(String name, List<String> tags, Set<String> codes, Map<String, Integer> counts) {}

  public static class BagEntity {

    private String name;
    private List<String> tags = new ArrayList<>();
    private Set<String> codes = new LinkedHashSet<>();
    private Map<String, Integer> counts = new HashMap<>();

    public BagEntity() {}

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public List<String> getTags() {
      return tags;
    }

    public void setTags(final List<String> tags) {
      this.tags = tags;
    }

    public Set<String> getCodes() {
      return codes;
    }

    public void setCodes(final Set<String> codes) {
      this.codes = codes;
    }

    public Map<String, Integer> getCounts() {
      return counts;
    }

    public void setCounts(final Map<String, Integer> counts) {
      this.counts = counts;
    }
  }

  @Nested
  @DisplayName("Merge — into refills the container the target holds")
  class Merge {

    @Test
    @DisplayName("a source that hands the target's own collection across leaves it as it is")
    void theSameContainerOnBothSidesIsLeftAlone() {
      final var shared = new ArrayList<>(List.of("x"));
      assertTrue(
        ContainerCopy.refill("into", "S", "T", new Object(), "tags", shared, shared, true, null, null, null, null)
      );
      assertEquals(List.of("x"), shared);
    }
  }

  public record Line(String sku) {}

  public record Order(String id, List<Line> lines) {}

  public static class LineEntity {

    private String sku;
    private OrderEntity order;

    public LineEntity() {}

    public String getSku() {
      return sku;
    }

    public void setSku(final String sku) {
      this.sku = sku;
    }

    public OrderEntity getOrder() {
      return order;
    }

    public void setOrder(final OrderEntity order) {
      this.order = order;
    }
  }

  /**
   * An entity whose collection has a getter and an adder that wires the back-reference, and no
   * setter.
   */
  public static class OrderEntity {

    private String id;
    private final List<LineEntity> lines = new ArrayList<>();

    public OrderEntity() {}

    public String getId() {
      return id;
    }

    public void setId(final String id) {
      this.id = id;
    }

    public List<LineEntity> getLines() {
      return lines;
    }

    public void addLine(final LineEntity line) {
      line.setOrder(this);
      lines.add(line);
    }
  }

  /** As {@link OrderEntity}, with a setter for its collection and no adder. */
  public static class AdderlessEntity {

    private String id;
    private List<LineEntity> lines = new ArrayList<>();

    public AdderlessEntity() {}

    public String getId() {
      return id;
    }

    public void setId(final String id) {
      this.id = id;
    }

    public List<LineEntity> getLines() {
      return lines;
    }

    public void setLines(final List<LineEntity> lines) {
      this.lines = lines;
    }
  }

  private static final Order ORDER = new Order("o", List.of(new Line("a"), new Line("b")));

  @Nested
  @DisplayName("Adders — a collection goes through the owner's adder wherever it has one")
  class Adders {

    @Test
    @DisplayName("forward fills the collection through the adder, with no row naming it, and each line points back")
    void forwardFillsThroughTheAdder() {
      final var mapper = Telescope.mapperForward(Order.class, OrderEntity.class);
      final var entity = mapper.map(ORDER);
      assertEquals(List.of("a", "b"), entity.getLines().stream().map(LineEntity::getSku).toList());
      for (final var line : entity.getLines()) assertSame(entity, line.getOrder());
    }

    @Test
    @DisplayName("a writeBeans default of setters fills the target's collection through the adder the same way")
    void aSettersDefaultFillsThroughTheAdder() {
      final var mapper = Telescope.mapperForward(Order.class, OrderEntity.class, writeBeans(SETTERS));
      final var entity = mapper.map(ORDER);
      for (final var line : entity.getLines()) assertSame(entity, line.getOrder());
    }

    @Test
    @DisplayName("a target whose collection has no adder is written through its setter, with nothing to refuse")
    void aTargetWithNoAdderIsWrittenThroughItsSetter() {
      final var entity = Telescope.mapperForward(Order.class, AdderlessEntity.class).map(ORDER);
      assertEquals(List.of("a", "b"), entity.getLines().stream().map(LineEntity::getSku).toList());
      for (final var line : entity.getLines()) assertNull(line.getOrder());
    }

    @Test
    @DisplayName("explain says the collection goes through the adder")
    void explainNamesTheAdder() {
      assertEquals(
        List.of("OrderEntity.lines: through OrderEntity.addLine(LineEntity)"),
        Reports.of(Telescope.mapperForward(Order.class, OrderEntity.class).explain())
          .collections()
          .stream()
          .map(Object::toString)
          .toList()
      );
    }
  }
}

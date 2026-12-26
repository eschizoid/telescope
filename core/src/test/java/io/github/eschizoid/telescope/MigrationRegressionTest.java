package io.github.eschizoid.telescope;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.focus.MultiPropLeafAddress;
import io.github.eschizoid.telescope.focus.NullIntermediateInner;
import io.github.eschizoid.telescope.focus.NullIntermediateOuter;
import io.github.eschizoid.telescope.focus.PrimitiveIntTarget;
import java.io.Serial;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.SynchronousQueue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Regressions for adopter-reported mapping bugs. One nested class per bug — keeps the test names
 * traceable back to each reported issue.
 */
class MigrationRegressionTest {

  @Nested
  @DisplayName("Boolean accessor — mapper construction is null-safe through Beans.propertyOf")
  class BooleanAccessorNpe {

    public static class Order {

      private boolean shipped;
      private String name;

      public boolean isShipped() {
        return shipped;
      }

      public void setShipped(final boolean shipped) {
        this.shipped = shipped;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }
    }

    public static class OrderDto {

      private boolean shipped;
      private String name;

      public boolean isShipped() {
        return shipped;
      }

      public void setShipped(final boolean shipped) {
        this.shipped = shipped;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }
    }

    public static class OrderWithCustomer {

      private Customer customer;

      public Customer getCustomer() {
        return customer;
      }

      public void setCustomer(final Customer customer) {
        this.customer = customer;
      }
    }

    public static class Customer {

      private String email;

      public String getEmail() {
        return email;
      }

      public void setEmail(final String email) {
        this.email = email;
      }
    }

    public static class FlatOrderDto {

      private String customerEmail;

      public String getCustomerEmail() {
        return customerEmail;
      }

      public void setCustomerEmail(final String customerEmail) {
        this.customerEmail = customerEmail;
      }
    }
  }

  @Nested
  @DisplayName("Null intermediate — multi-hop bean paths short-circuit instead of NPE")
  class NullIntermediateNpe {

    public static class Order {

      private Customer customer; // may be null

      public Customer getCustomer() {
        return customer;
      }

      public void setCustomer(final Customer customer) {
        this.customer = customer;
      }
    }

    public static class Customer {

      private String email;

      public String getEmail() {
        return email;
      }

      public void setEmail(final String email) {
        this.email = email;
      }
    }

    public static class OrderDto {

      private String customerEmail;

      public String getCustomerEmail() {
        return customerEmail;
      }

      public void setCustomerEmail(final String customerEmail) {
        this.customerEmail = customerEmail;
      }
    }
  }

  @Nested
  @DisplayName("Nested asymmetric pairs are lenient; top-level strictness preserved")
  class NestedStrictBijection {

    public static class ScoreResponse {

      private int firstNameScore;
      private int lastNameScore;

      public int getFirstNameScore() {
        return firstNameScore;
      }

      public void setFirstNameScore(final int v) {
        this.firstNameScore = v;
      }

      public int getLastNameScore() {
        return lastNameScore;
      }

      public void setLastNameScore(final int v) {
        this.lastNameScore = v;
      }
    }

    public static class ScoreResponseDto {

      private int firstNameScore;
      private int lastNameScore;
      private String matchingStatus; // extra field, not on source

      public int getFirstNameScore() {
        return firstNameScore;
      }

      public void setFirstNameScore(final int v) {
        this.firstNameScore = v;
      }

      public int getLastNameScore() {
        return lastNameScore;
      }

      public void setLastNameScore(final int v) {
        this.lastNameScore = v;
      }

      public String getMatchingStatus() {
        return matchingStatus;
      }

      public void setMatchingStatus(final String v) {
        this.matchingStatus = v;
      }
    }

    public static class Parent {

      private ScoreResponse scores;

      public ScoreResponse getScores() {
        return scores;
      }

      public void setScores(final ScoreResponse scores) {
        this.scores = scores;
      }
    }

    public static class ParentDto {

      private ScoreResponseDto scores;

      public ScoreResponseDto getScores() {
        return scores;
      }

      public void setScores(final ScoreResponseDto scores) {
        this.scores = scores;
      }
    }
  }

  @Nested
  @DisplayName("Primitive ↔ wrapper auto-iso with JLS-default null guard")
  class PrimitiveWrapperAutoboxing {

    public static class Source {

      private boolean active; // primitive
      private Integer count; // boxed
      private String name;

      public boolean isActive() {
        return active;
      }

      public void setActive(final boolean v) {
        this.active = v;
      }

      public Integer getCount() {
        return count;
      }

      public void setCount(final Integer v) {
        this.count = v;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }
    }

    public static class Target {

      private Boolean active; // boxed (source is primitive)
      private int count; // primitive (source is boxed)
      private String name;

      public Boolean getActive() {
        return active;
      }

      public void setActive(final Boolean v) {
        this.active = v;
      }

      public int getCount() {
        return count;
      }

      public void setCount(final int v) {
        this.count = v;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }
    }

    // Broader primitive coverage (long, double, char, short, byte, float) so a future refactor
    // of the wrap()/primitiveDefault tables doesn't silently drop a primitive variant.

    public static class WideSrc {

      private long l;
      private Double d;
      private char c;
      private Short sh;
      private byte by;
      private Float f;

      public long getL() {
        return l;
      }

      public void setL(final long l) {
        this.l = l;
      }

      public Double getD() {
        return d;
      }

      public void setD(final Double d) {
        this.d = d;
      }

      public char getC() {
        return c;
      }

      public void setC(final char c) {
        this.c = c;
      }

      public Short getSh() {
        return sh;
      }

      public void setSh(final Short sh) {
        this.sh = sh;
      }

      public byte getBy() {
        return by;
      }

      public void setBy(final byte by) {
        this.by = by;
      }

      public Float getF() {
        return f;
      }

      public void setF(final Float f) {
        this.f = f;
      }
    }

    public static class WideTgt {

      private Long l; // primitive → boxed
      private double d; // boxed → primitive
      private Character c; // primitive → boxed
      private short sh; // boxed → primitive
      private Byte by; // primitive → boxed
      private float f; // boxed → primitive

      public Long getL() {
        return l;
      }

      public void setL(final Long l) {
        this.l = l;
      }

      public double getD() {
        return d;
      }

      public void setD(final double d) {
        this.d = d;
      }

      public Character getC() {
        return c;
      }

      public void setC(final Character c) {
        this.c = c;
      }

      public short getSh() {
        return sh;
      }

      public void setSh(final short sh) {
        this.sh = sh;
      }

      public Byte getBy() {
        return by;
      }

      public void setBy(final Byte by) {
        this.by = by;
      }

      public float getF() {
        return f;
      }

      public void setF(final float f) {
        this.f = f;
      }
    }
  }

  @Nested
  @DisplayName("JDK collection subtypes — auto-iso copies elements instead of bean-recursing")
  class JdkCollectionSubtypes {

    public static class ImageUrl {

      private String url;

      public String getUrl() {
        return url;
      }

      public void setUrl(final String url) {
        this.url = url;
      }
    }

    // Custom collection wrapper — common in legacy bean codebases. Extends ArrayList so it
    // inherits a long tail of platform-module getters (isEmpty, getClass, etc.) that telescope
    // used to try to LMF-bind, hitting java.base private-lookup rejection.
    public static class ImageUrls extends ArrayList<ImageUrl> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class DocumentData {

      private ImageUrls imageUrls;

      public ImageUrls getImageUrls() {
        return imageUrls;
      }

      public void setImageUrls(final ImageUrls imageUrls) {
        this.imageUrls = imageUrls;
      }
    }

    public static class DocumentDataDto {

      private ImageUrls imageUrls;

      public ImageUrls getImageUrls() {
        return imageUrls;
      }

      public void setImageUrls(final ImageUrls imageUrls) {
        this.imageUrls = imageUrls;
      }
    }

    // Adversarial reproduction — the same-generic-type identity shortcut at the top of
    // DeepMap.computeAutoIso hides this bug when the field is identical on both sides. Force
    // different concrete types so computeAutoIso falls through to the same-kind Collection
    // branch where collectionCopyIso decides whether to copy elements via addAll.
    public static class ImageUrlsAlt extends ArrayList<ImageUrl> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class DocumentDataAlt {

      private ImageUrls imageUrls; // source type

      public ImageUrls getImageUrls() {
        return imageUrls;
      }

      public void setImageUrls(final ImageUrls imageUrls) {
        this.imageUrls = imageUrls;
      }
    }

    public static class DocumentDataDtoAlt {

      private ImageUrlsAlt imageUrls; // target type — different subclass

      public ImageUrlsAlt getImageUrls() {
        return imageUrls;
      }

      public void setImageUrls(final ImageUrlsAlt imageUrls) {
        this.imageUrls = imageUrls;
      }
    }

    // Fixture pair for the positive same-kind-List acceptance test: both StringList and
    // StringLinkedList implement List, so sameKindCollection accepts the pair and the element-
    // copy Iso runs via the target's no-arg ctor + addAll.
    public static class StringList extends ArrayList<String> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class StringLinkedList extends LinkedList<String> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class HolderList {

      private StringList items;

      public StringList getItems() {
        return items;
      }

      public void setItems(final StringList items) {
        this.items = items;
      }
    }

    public static class HolderLinkedList {

      private StringLinkedList items;

      public StringLinkedList getItems() {
        return items;
      }

      public void setItems(final StringLinkedList items) {
        this.items = items;
      }
    }

    // Fixture pair for the SortedMap positive case — both sides extend TreeMap so the new
    // sameKindMap discriminator's Sorted-vs-Sorted axis fires the copy Iso.
    public static class StringTreeMap extends TreeMap<String, String> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class StringTreeMapAlt extends TreeMap<String, String> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class HolderTreeMap {

      private StringTreeMap items;

      public StringTreeMap getItems() {
        return items;
      }

      public void setItems(final StringTreeMap items) {
        this.items = items;
      }
    }

    public static class HolderTreeMapAlt {

      private StringTreeMapAlt items;

      public StringTreeMapAlt getItems() {
        return items;
      }

      public void setItems(final StringTreeMapAlt items) {
        this.items = items;
      }
    }
  }

  @Nested
  @DisplayName("Primitive setter null-guard — null value substitutes the JLS default")
  class PrimitiveSetterNullNpe {

    public static class Source {

      private String name;

      // No `count` property — under nested-pair lenient mode, valueByName returns null for the
      // target's `count` field.

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }
    }

    public static class Target {

      private String name;
      private int count; // primitive, will receive null from valueByName

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      public int getCount() {
        return count;
      }

      public void setCount(final int count) {
        this.count = count;
      }
    }

    public static class TopSource {

      private Source nested;

      public Source getNested() {
        return nested;
      }

      public void setNested(final Source nested) {
        this.nested = nested;
      }
    }

    public static class TopTarget {

      private Target nested;

      public Target getNested() {
        return nested;
      }

      public void setNested(final Target nested) {
        this.nested = nested;
      }
    }

    public static class FlatSource {

      private String name;
      private Integer count; // boxed; will hold null at runtime
      private Boolean active; // boxed; will hold null at runtime

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      public Integer getCount() {
        return count;
      }

      public void setCount(final Integer count) {
        this.count = count;
      }

      public Boolean getActive() {
        return active;
      }

      public void setActive(final Boolean active) {
        this.active = active;
      }
    }

    public static class FlatTarget {

      private String name;
      private Integer count; // matching: boxed → boxed (no autoboxing needed)
      private Boolean active; // matching: boxed → boxed

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      public Integer getCount() {
        return count;
      }

      public void setCount(final Integer count) {
        this.count = count;
      }

      public Boolean getActive() {
        return active;
      }

      public void setActive(final Boolean active) {
        this.active = active;
      }
    }
  }

  @Nested
  @DisplayName("Getter-only target properties — a setters hint refuses a property it cannot write")
  class GetterOnlyProperties {

    // Both Source and OrderResponse have a `processed` property, so the same-name pairing writes
    // it into a target whose setters strategy has no setter for it.
    public static class Source {

      private String name;
      private boolean processed;

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      public boolean isProcessed() {
        return processed;
      }

      public void setProcessed(final boolean processed) {
        this.processed = processed;
      }
    }

    public static class OrderResponse {

      private String name;
      private boolean processed;

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      // Getter-only — no setProcessed() exists. Common shape for computed / derived properties
      // (the field is populated by an internal hook, not by external callers).
      public boolean isProcessed() {
        return processed;
      }
    }
  }

  @Nested
  @DisplayName("Mapper.map(null) returns null instead of NPE")
  class MapperNullSafe {

    record SrcRec(String id, String name) {}

    record TgtRec(String id, String name) {}

    public static class SrcBean {

      private String id;
      private String name;

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }
    }

    public static class TgtBean {

      private String id;
      private String name;

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }
    }

    @Test
    @DisplayName("Mapper.forward(null) returns null")
    void forwardMapperNullReturnsNull() {
      final var mapper = Mapper.create((SrcRec s) -> new TgtRec(s.id(), s.name()), SrcRec.class, TgtRec.class);
      assertNull(mapper.map(null));
    }
  }

  @Nested
  @DisplayName("Telescope.fieldByName(String) on a bean Telescope routes through Beans.fieldLens")
  class FieldByNameBeanDispatch {

    public static class Order {

      private String id;
      private String customerName;

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }

      public String getCustomerName() {
        return customerName;
      }

      public void setCustomerName(final String customerName) {
        this.customerName = customerName;
      }
    }

    @Test
    @DisplayName("Telescope.ofBean(Order).fieldByName(\"id\").read(order) returns the property value")
    void fieldByNameReadsBeanProperty() {
      final var src = new Order();
      src.setId("o-42");
      src.setCustomerName("alice");
      final var path = Telescope.ofBean(Order.class).<String>fieldByName("id");
      assertEquals("o-42", path.read(src));
    }

    @Test
    @DisplayName("Telescope.ofBean(Order).fieldByName(\"customerName\").update(order, fn) rebuilds via the auto-writer")
    void fieldByNameUpdatesBeanPropertyViaAutoWriter() {
      final var src = new Order();
      src.setId("o-1");
      src.setCustomerName("alice");
      final var updated = Telescope.ofBean(Order.class)
        .<String>fieldByName("customerName")
        .update(src, String::toUpperCase);
      assertEquals("ALICE", updated.getCustomerName());
      // Off-path id is carried over via readProperty during the rebuild.
      assertEquals("o-1", updated.getId());
    }

    record User(String name, int age) {}

    @Test
    @DisplayName("Records still dispatch through Records.fieldLens — backward-compat smoke")
    void fieldByNameOnRecordStillWorks() {
      final var src = new User("bob", 30);
      assertEquals("bob", Telescope.of(User.class).<String>fieldByName("name").read(src));
    }
  }

  @Nested
  @DisplayName(
    "Parameterised Collection / Map subtype pairs across DIFFERENT raw classes are " +
      "lifted into the target's concrete class"
  )
  class ParameterisedContainerSubtypeLift {

    record Inner(String id) {}

    record InnerDto(String id) {}

    public static class Outer {

      private List<Inner> items;
      private Map<String, Inner> byId;

      public List<Inner> getItems() {
        return items;
      }

      public void setItems(final List<Inner> items) {
        this.items = items;
      }

      public Map<String, Inner> getById() {
        return byId;
      }

      public void setById(final Map<String, Inner> byId) {
        this.byId = byId;
      }
    }

    public static class OuterDto {

      private ArrayList<InnerDto> items;
      private HashMap<String, InnerDto> byId;

      public ArrayList<InnerDto> getItems() {
        return items;
      }

      public void setItems(final ArrayList<InnerDto> items) {
        this.items = items;
      }

      public HashMap<String, InnerDto> getById() {
        return byId;
      }

      public void setById(final HashMap<String, InnerDto> byId) {
        this.byId = byId;
      }
    }

    // Set-side coverage — pins the SET branch of liftSetIntoTargetRaw.
    public static class HasSetInterface {

      private Set<Inner> tags;

      public Set<Inner> getTags() {
        return tags;
      }

      public void setTags(final Set<Inner> tags) {
        this.tags = tags;
      }
    }

    public static class HasHashSetConcrete {

      private HashSet<InnerDto> tags;

      public HashSet<InnerDto> getTags() {
        return tags;
      }

      public void setTags(final HashSet<InnerDto> tags) {
        this.tags = tags;
      }
    }

    // User subclass — pins the intermediateAllocator success path (privateLookupIn works in
    // the user's own package).
    public static class MyList<E> extends ArrayList<E> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class HasMyListSrc {

      private MyList<Inner> items;

      public MyList<Inner> getItems() {
        return items;
      }

      public void setItems(final MyList<Inner> items) {
        this.items = items;
      }
    }

    public static class HasArrayListTgt {

      private ArrayList<InnerDto> items;

      public ArrayList<InnerDto> getItems() {
        return items;
      }

      public void setItems(final ArrayList<InnerDto> items) {
        this.items = items;
      }
    }

    // Map user-subclass: mirror of MyList<Inner> ↔ ArrayList pinning the Map-side
    // intermediateAllocator success path.
    public static class MyMap<K, V> extends HashMap<K, V> {

      @Serial
      private static final long serialVersionUID = 1L;
    }

    public static class HasMyMapSrc {

      private MyMap<String, Inner> items;

      public MyMap<String, Inner> getItems() {
        return items;
      }

      public void setItems(final MyMap<String, Inner> items) {
        this.items = items;
      }
    }

    public static class HasHashMapTgt {

      private HashMap<String, InnerDto> items;

      public HashMap<String, InnerDto> getItems() {
        return items;
      }

      public void setItems(final HashMap<String, InnerDto> items) {
        this.items = items;
      }
    }

    // EnumMap target — built from the key class its declaration names, since it has
    // no no-arg constructor.
    enum Region {
      US,
      EU,
    }

    public static class HasEnumMapTgt {

      private EnumMap<Region, InnerDto> byRegion;

      public EnumMap<Region, InnerDto> getByRegion() {
        return byRegion;
      }

      public void setByRegion(final EnumMap<Region, InnerDto> byRegion) {
        this.byRegion = byRegion;
      }
    }

    public static class HasMapByRegionSrc {

      private Map<Region, Inner> byRegion;

      public Map<Region, Inner> getByRegion() {
        return byRegion;
      }

      public void setByRegion(final Map<Region, Inner> byRegion) {
        this.byRegion = byRegion;
      }
    }

    // Unknown JDK collection class (SynchronousQueue is in java.base, has a no-arg ctor that
    // throws-on-add, and the shared allocation table has no entry for it). The diagnostic-message
    // contract for the unknown-JDK throw is pinned by this test.
    public static class HasSyncQueueTgt {

      private SynchronousQueue<InnerDto> items;

      public SynchronousQueue<InnerDto> getItems() {
        return items;
      }

      public void setItems(final SynchronousQueue<InnerDto> items) {
        this.items = items;
      }
    }

    public static class HasListSrcForUnknown {

      private List<Inner> items;

      public List<Inner> getItems() {
        return items;
      }

      public void setItems(final List<Inner> items) {
        this.items = items;
      }
    }

    // User subclass WITHOUT a no-arg ctor — the negative side of userListSubclassToArrayListWorks.
    // The shared allocation rules find no constructor a rebuild can call, so the
    // plan-time refusal fires.
    public static class NoCtorList<E> extends ArrayList<E> {

      @Serial
      private static final long serialVersionUID = 1L;

      // Only a ctor that takes an int — no no-arg ctor, no static builder() factory.
      public NoCtorList(final int initialCapacity) {
        super(initialCapacity);
      }
    }

    public static class HasNoCtorListTgt {

      private NoCtorList<InnerDto> items;

      public NoCtorList<InnerDto> getItems() {
        return items;
      }

      public void setItems(final NoCtorList<InnerDto> items) {
        this.items = items;
      }
    }
  }

  @Nested
  @DisplayName("mapperForward is lenient by default — unmatched target → JLS default, unmatched source → ignored")
  class MapperForwardLenientByDefault {

    // Reproduces the adopter-reported "small DTO → large entity" friction shape: a 3-field source
    // record mapping into a many-field bean target. Before Enh 9 this required N drops + M
    // constants just to satisfy the strict bijection check; under the lenient default it just
    // works.
    record SmallDto(String id, String name, int quantity) {}

    public static class LargeEntity {

      // Same-name fields with the source.
      private String id;
      private String name;
      private int quantity;
      // Unmatched target fields — these should stay at JLS defaults under lenient mode.
      private String createdBy;
      private String updatedBy;
      private boolean archived;
      private int version;
      private String tenant;

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      public int getQuantity() {
        return quantity;
      }

      public void setQuantity(final int quantity) {
        this.quantity = quantity;
      }

      public String getCreatedBy() {
        return createdBy;
      }

      public void setCreatedBy(final String createdBy) {
        this.createdBy = createdBy;
      }

      public String getUpdatedBy() {
        return updatedBy;
      }

      public void setUpdatedBy(final String updatedBy) {
        this.updatedBy = updatedBy;
      }

      public boolean isArchived() {
        return archived;
      }

      public void setArchived(final boolean archived) {
        this.archived = archived;
      }

      public int getVersion() {
        return version;
      }

      public void setVersion(final int version) {
        this.version = version;
      }

      public String getTenant() {
        return tenant;
      }

      public void setTenant(final String tenant) {
        this.tenant = tenant;
      }
    }

    record SourceWithExtras(String id, String name, String extraNote, String anotherExtra) {}

    record TargetSmall(String id, String name) {}

    public static class HolderWithCustomer {

      private InnerCustomer customer;

      public InnerCustomer getCustomer() {
        return customer;
      }

      public void setCustomer(final InnerCustomer customer) {
        this.customer = customer;
      }
    }

    public static class InnerCustomer {

      private String email;

      public String getEmail() {
        return email;
      }

      public void setEmail(final String email) {
        this.email = email;
      }
    }

    public static class FlatTgt {

      private String customerEmail;
      private String otherField;

      public String getCustomerEmail() {
        return customerEmail;
      }

      public void setCustomerEmail(final String customerEmail) {
        this.customerEmail = customerEmail;
      }

      public String getOtherField() {
        return otherField;
      }

      public void setOtherField(final String otherField) {
        this.otherField = otherField;
      }
    }

    // Bean-source coverage — the existing lenient tests use record sources. The leniency gate
    // is symmetric (target-side at populateIso target loop; source-side at the symmetric source
    // loop) and works on any Reflective shape, but pinning a bean source pin guards against a
    // future refactor that accidentally couples leniency to record-only paths.
    public static class SrcBean {

      private String id;
      private String name;
      private String legacyField; // unmatched on target — should be silently ignored

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      public String getLegacyField() {
        return legacyField;
      }

      public void setLegacyField(final String legacyField) {
        this.legacyField = legacyField;
      }
    }

    public static class TgtBean {

      private String id;
      private String name;
      private String newField; // unmatched on source — JLS default

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }

      public String getName() {
        return name;
      }

      public void setName(final String name) {
        this.name = name;
      }

      public String getNewField() {
        return newField;
      }

      public void setNewField(final String newField) {
        this.newField = newField;
      }
    }
  }

  @Nested
  @DisplayName("Null intermediate through @BeanFocus codegen — holder-reader path short-circuits, no NPE")
  class NullIntermediateNpeCodegenPath {

    @Test
    @DisplayName("atomic holder-constant Telescope.find(null) yields Optional.empty instead of NPE")
    void atomicHolderConstantFindOnNullSourceIsEmpty() {
      // Direct atomic-Lens access (codegen holder constants are atomic Lens-backed Telescopes)
      // takes the Lens fast-path in Telescope#find. On a null source it must return Optional.empty
      // instead of dispatching the captured getter on a null receiver.
      final var pathToInner = Telescope.ofBean(NullIntermediateOuter.class).field(NullIntermediateOuter::getInner);
      assertEquals(Optional.empty(), pathToInner.find(null));

      // Positive control: a real source with a populated value still flows through unchanged —
      // the null-source guard is gated on `source == null`, not on the result of get(source).
      // assertSame (rather than assertEquals) pins reference-passthrough explicitly so a future
      // defensive-copy optimisation would break this assertion as the behavioural change it is.
      final var populated = new NullIntermediateOuter();
      final var inner = new NullIntermediateInner();
      inner.setName("alice");
      populated.setInner(inner);
      assertSame(inner, pathToInner.find(populated).orElseThrow());
    }

    @Test
    @DisplayName(
      "atomic holder-constant Telescope.read(null) throws NoSuchElementException carrying the first-hop field name"
    )
    void atomicHolderConstantReadOnNullSourceThrowsNoValue() {
      // Telescope#read's contract is NoSuchElementException on a missing focus; null source on
      // the atomic-Lens fast-path resolves to that empty-focus case. The exception message must
      // name the first-hop method so callers can identify which Telescope produced it.
      final var pathToInner = Telescope.ofBean(NullIntermediateOuter.class).field(NullIntermediateOuter::getInner);
      final var thrown = assertThrows(NoSuchElementException.class, () -> pathToInner.read(null));
      final var message = thrown.getMessage();
      assertTrue(
        message != null && message.contains("getInner"),
        () -> "expected message to name the first-hop method 'getInner', got: " + message
      );
    }
  }

  @Nested
  @DisplayName(
    "Null intermediate WRITE through @BeanFocus codegen — multi-hop target path auto-constructs nested intermediates"
  )
  class NullIntermediateWriteCodegenPath {

    @Test
    @DisplayName(
      "setting a focused property on a POPULATED multi-property @BeanFocus intermediate carries every off-path property forward — the guard's non-null arm does not default"
    )
    void setOnPopulatedMultiPropertyIntermediateCarriesOffPathForward() {
      // The fix is a ternary; the null-intermediate tests only exercise the `p == null` arm. This
      // pins the other arm: when the intermediate is already populated the generated lens reads
      // every off-path property off the real previous instance and carries it forward unchanged,
      // overwriting only the focused property. A regression that always took the default arm would
      // silently wipe off-path data on every write and still pass all the null-intermediate tests.
      final var path = Telescope.ofBean(MultiPropLeafAddress.class).field(MultiPropLeafAddress::getCityName);
      final var existing = new MultiPropLeafAddress();
      existing.setCityName("old");
      existing.setCountryName("US");
      existing.setZipCode(90210);
      existing.setActive(true);
      existing.setGrade('A');
      final var updated = path.set(existing, "new");
      assertEquals("new", updated.getCityName(), "focused property is overwritten with the new value");
      assertEquals("US", updated.getCountryName(), "off-path reference is carried forward, not defaulted");
      assertEquals(90210, updated.getZipCode(), "off-path primitive is carried forward, not defaulted");
      assertTrue(updated.isActive(), "off-path boolean is carried forward, not defaulted");
      assertEquals('A', updated.getGrade(), "off-path char is carried forward, not defaulted");
    }
  }

  @Nested
  @DisplayName("Primitive ↔ wrapper through @BeanFocus codegen — generated construct() JLS-default substitutes null")
  class PrimitiveWrapperUnboxCodegenPath {

    @Test
    @DisplayName(
      "setting a primitive @BeanFocus lens to null coalesces to the JLS default instead of NPE (parity with SettersWriter)"
    )
    void setPrimitiveBeanFocusLensToNullUsesJlsDefault() {
      // The generated holder lens rebuild writes the focused value straight into the setter. For a
      // primitive setter a null focus must coalesce to the JLS default rather than NPE on the
      // implicit unbox — matching the runtime SettersWriter, which skips null on primitive setters
      // so the field keeps its JLS default.
      final var bean = new PrimitiveIntTarget();
      bean.setAttemptCount(5);
      final var path = Telescope.ofBean(PrimitiveIntTarget.class).field(PrimitiveIntTarget::getAttemptCount);
      final var updated = assertDoesNotThrow(() -> path.set(bean, null));
      assertEquals(0, updated.getAttemptCount());
    }
  }

  @Nested
  @DisplayName("DeepMap#overrideTargetField is lenient on a missing source focus regardless of cause")
  class OverrideTargetFieldLeniency {}

  @Nested
  @DisplayName("DeepMap#applyForward TelescopeToTelescope path writes null on empty source focus")
  class TelescopeToTelescopeForwardLeniency {}

  @Nested
  @DisplayName("Telescope.mapperForward auto-discovers a sibling @Bridge-generated bridge constant")
  class MapperForwardAutoDiscoversBridge {

    // ---------- Fixtures local to this nested class ----------

    public static class PlainA {

      private String id;

      public PlainA() {}

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }
    }

    public static class PlainB {

      private String id;

      public PlainB() {}

      public String getId() {
        return id;
      }

      public void setId(final String id) {
        this.id = id;
      }
    }

    /**
     * Sibling target sharing the BridgeRecB shape but a different class identity — exercises the
     * probe's target-mismatch rejection branch.
     */
    public record SiblingTarget(String id, int score) {}
  }

  @Nested
  @DisplayName("@Bridge codegen — custom collection-wrapper field")
  class BridgeCustomCollectionWrapper {}

  @Nested
  @DisplayName("a same-typed to(src, tgt) rename with mismatched leaf types fails fast")
  class BidirectionalRenameLeafTypeMismatch {

    // Source carries an Integer; the target carries a String under a different name — the adopter's
    // docUpdateAttempts → numberOfAttempts shape.
    public static class AttemptsSource {

      private Integer docUpdateAttempts;

      public Integer getDocUpdateAttempts() {
        return docUpdateAttempts;
      }

      public void setDocUpdateAttempts(final Integer docUpdateAttempts) {
        this.docUpdateAttempts = docUpdateAttempts;
      }
    }

    public static class AttemptsTarget {

      private Boolean numberOfAttempts;

      public Boolean getNumberOfAttempts() {
        return numberOfAttempts;
      }

      public void setNumberOfAttempts(final Boolean numberOfAttempts) {
        this.numberOfAttempts = numberOfAttempts;
      }
    }

    // Multi-field variant: a valid same-name row and a valid rename surround the one mismatched
    // rename, so the build sees the bad row among good ones (strict bijection covers every field).
    public static class MultiRowSource {

      private String documentId;
      private Integer docUpdateAttempts;
      private String sourceSystem;

      public String getDocumentId() {
        return documentId;
      }

      public void setDocumentId(final String documentId) {
        this.documentId = documentId;
      }

      public Integer getDocUpdateAttempts() {
        return docUpdateAttempts;
      }

      public void setDocUpdateAttempts(final Integer docUpdateAttempts) {
        this.docUpdateAttempts = docUpdateAttempts;
      }

      public String getSourceSystem() {
        return sourceSystem;
      }

      public void setSourceSystem(final String sourceSystem) {
        this.sourceSystem = sourceSystem;
      }
    }

    public static class MultiRowTarget {

      private String documentId;
      private Boolean numberOfAttempts;
      private String origin;

      public String getDocumentId() {
        return documentId;
      }

      public void setDocumentId(final String documentId) {
        this.documentId = documentId;
      }

      public Boolean getNumberOfAttempts() {
        return numberOfAttempts;
      }

      public void setNumberOfAttempts(final Boolean numberOfAttempts) {
        this.numberOfAttempts = numberOfAttempts;
      }

      public String getOrigin() {
        return origin;
      }

      public void setOrigin(final String origin) {
        this.origin = origin;
      }
    }
  }
}

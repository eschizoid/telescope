package io.github.eschizoid.telescope.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a record or class as the <em>source</em> of a compile-time, reflection-free bidirectional
 * bridge to the type named by {@link #value()}. The {@code telescope-codegen} processor emits a
 * sibling class {@code <Source>Bridge} holding a {@code public static final Telescope<Source,
 * Target> BRIDGE}.
 *
 * <p>Both sides may be records or JavaBeans-style POJOs, in any combination (record&harr;record,
 * record&harr;POJO, POJO&harr;POJO). Fields are matched by name and the mapping is a
 * <strong>bijection</strong> — each side must expose the same set of field names (so a round-trip
 * is lossless). The generated forward/backward lambdas call public members directly: there is no
 * runtime reflection, no {@code java.desktop}, and no {@code setAccessible}; a name mismatch or a
 * missing construction strategy is a compile error rather than a runtime failure. Two same-named
 * fields of different enum types convert constant to constant by name; see {@link #lenient()} for
 * which constants each side needs.
 *
 * <p>Each direction reads the other side's fields (a record component {@code x()}, or a POJO getter
 * {@code getX()} / {@code isX()}) and rebuilds, auto-detecting a construction strategy at compile
 * time: a record uses its canonical constructor; a POJO uses, in priority order, a static {@code
 * builder()}, then a public constructor whose parameter names match the fields, then a public
 * no-arg constructor plus {@code setX} setters. The builder is skipped when it cannot stand in for
 * the next strategy: when it has no member named for a property that strategy would write — every
 * property when there is a name-matched constructor, otherwise every property a public setter
 * writes — since a builder silently drops a property it has no member for; and when a member named
 * for any property cannot take a value of that property's type (a varargs {@code p(String...)}
 * behind a {@code String} property), since every write through it would then fail. That is the
 * order and the rule the runtime takes with no write hint, so a POJO offering several strategies is
 * built the same way by the bridge and by {@code Telescope.mapper}.
 *
 * <p>Annotate whichever side you own. Records and classes only, and only top-level types on both
 * sides — the generated top-level {@code *Bridge} class cannot name a nested type's constructor.
 *
 * <p>This is the reflection-free, compile-checked counterpart to the runtime {@link
 * io.github.eschizoid.telescope.Telescope#map(Class, Class,
 * io.github.eschizoid.telescope.mapping.MapStep...)} — that single factory handles record↔record,
 * POJO↔POJO, and POJO↔record at any depth. On a type, the annotation declares a pair whose
 * properties line up by name; a pair that renames, converts, drops or fills a property declares its
 * rows on a mapper field instead, as below.
 *
 * <pre>{@code
 * // Source — the entity points at the DTO it bridges to:
 * @Bridge(UserDto.class)
 * record UserEntity(String id, String email) {}
 *
 * // Generated alongside (UserEntityBridge.java):
 * // public final class UserEntityBridge {
 * //   public static final Telescope<UserEntity, UserDto> BRIDGE =
 * //     Telescope.from(UserEntity.class).to(UserDto.class).using(
 * //       s -> new UserDto(s.id(), s.email()),
 * //       t -> new UserEntity(t.id(), t.email()));   // strategy auto-detected per side
 * // }
 *
 * UserDto dto = UserEntityBridge.BRIDGE.read(entity);
 * }</pre>
 *
 * <h2>On a mapper field</h2>
 *
 * <p>On a {@code static final} field initialised in place by {@code Telescope.mapper(...)} or
 * {@code Telescope.mapperForward(...)}, the annotation takes no attributes: the processor reads the
 * rows of that call and generates the bridge from them, and the factory returns a mapper over that
 * bridge whenever the processor ran. The field's class and the pair find it, once, when the mapper
 * is built; when the processor did not run, the factory builds the runtime mapper from the same
 * rows.
 *
 * <p>The annotation is kept at run time so that a factory which found no generated bridge can tell
 * a field asking for one from a plain mapper field: a {@code @Bridge} field on the runtime path is
 * logged once at {@code WARNING}, naming the field and why, and with the system property {@code
 * telescope.require-generated} set to {@code true} on the JVM, every mapper field whose own
 * initializer calls a factory and that would run on the runtime path, with or without the
 * annotation, fails its class's initialisation naming the field and the fix.
 *
 * <pre>{@code
 * import static io.github.eschizoid.telescope.Telescope.mapper;
 * import static io.github.eschizoid.telescope.mapping.Mapping.*;
 *
 * public record User(Long id, String email, Address address) {
 *   @Bridge
 *   static final Mapper<User, UserDto> DTO = mapper(User.class, UserDto.class,
 *       to(User::id, UserDto::userId),
 *       to(User::email, UserDto::contact, Emails::normalise, Emails::normalise),
 *       via(User::address, UserDto::address, Address.DTO));
 * }
 * }</pre>
 *
 * <p>The field may sit on any class or interface; the bridge is named after the pair, {@code
 * UserToUserDtoBridge} here, in the package of the class declaring the field.
 *
 * <p>The rows compiled are {@code to}, with or without converters, {@code toOneWay}, {@code
 * toOrElse}, {@code toOrElseGet}, {@code via} naming another {@code @Bridge} field, the static
 * {@code forward} and {@code backward} of one class, or the class itself, {@code drop}, {@code
 * constant} and {@code compute}, with the hints {@code writeBean} and {@code writeBeans} deciding
 * how each side is rebuilt. Accessors are method references; a converter or supplier is a reference
 * to a static method, an unbound instance method, a constructor, or a method of a {@code static
 * final} field, and a supplier may also be a {@code static final} field holding one; a constant or
 * default is a literal or an enum constant. Any other row or argument is refused at compile time by
 * name. A field's bridge is its pair's own bridge, so a pair is declared once. The class that
 * declares the field builds every other mapper as a static field initialised in place by {@code
 * Telescope.mapper} or {@code mapperForward}, naming literal classes of a pair no {@code @Bridge}
 * field of the class declares; any other call to either factory in the class, or reference to one,
 * is refused at compile time. A nested class is a class of its own.
 *
 * @see io.github.eschizoid.telescope.Telescope#map(Class, Class,
 *     io.github.eschizoid.telescope.mapping.MapStep...)
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.TYPE, ElementType.FIELD })
@Repeatable(Bridges.class)
public @interface Bridge {
  /**
   * Model-anchored target. Required when the annotation sits on the source type itself:
   * {@code @Bridge(UserDto.class) record UserEntity(...)}. Defaults to {@link Void} so that the
   * carrier-class form ({@link #source()} + {@link #target()}, where the annotation sits on a third
   * class that names both sides) can omit it.
   */
  Class<?> value() default Void.class;

  /**
   * Carrier-form source — the type the generated {@code BRIDGE} reads from. Set this (plus {@link
   * #target()}) when the annotation cannot live on the source itself because source and target live
   * in modules with no compile-time visibility to one another. The carrier class declared by
   * {@code @Bridge(source = X.class, target = Y.class)} carries no behaviour; it exists only to
   * declare the pair. The generated {@code <Carrier>Bridge} class is emitted in the carrier's
   * package, NOT in the source's package (the carrier's module is the only one that sees both
   * sides).
   *
   * <p>When {@code source} is left at its default ({@code Void.class}), the model-anchored form is
   * used: the annotated element IS the source, and the target comes from {@link #value()}.
   *
   * <p>The {@code as<Target>()} Path hop generated by {@code @Focus} / {@code @BeanFocus} is only
   * emitted for the model-anchored form — carrier bridges have no source-side {@code <Source>Path}
   * to attach the hop to. Adopters reference {@code <Carrier>Bridge.BRIDGE} directly via {@code
   * Telescope.from(...).to(...).using(BRIDGE)} or {@code Telescope.of(Source.class) .then(BRIDGE)}.
   *
   * @see #target()
   */
  Class<?> source() default Void.class;

  /**
   * Carrier-form target — the type the generated {@code BRIDGE} writes to. Paired with {@link
   * #source()}. Required when {@code source} is set; ignored otherwise (the model-anchored form
   * uses {@link #value()} for the target).
   *
   * @see #source()
   */
  Class<?> target() default Void.class;

  /**
   * Override for the POJO construction strategy when emitting the target's rebuild block. Records
   * always use the canonical constructor and ignore this setting. Default {@link
   * WriteStrategy#AUTO} runs the priority ladder (static builder() → name-matched ctor → no-arg +
   * setters); the other values force one specific strategy and surface a precise compile error when
   * the POJO doesn't expose the required shape. Mirrors the runtime {@code Mapping.writeBean(cls,
   * strategy)} row.
   */
  WriteStrategy writeStrategy() default WriteStrategy.AUTO;

  /**
   * Skip the strict-bijection check. When {@code lenient = true}, the processor emits writes only
   * for the same-name matches that exist on both sides; unmatched target components take their JLS
   * default (zero for primitives, {@code null} for every reference type, collections included);
   * unmatched source components are silently ignored.
   *
   * <p>Designed for the small-DTO → large-entity pattern (e.g. mapping a 7-field DTO into a
   * 135-field entity whose 128 unmatched slots should stay at default). Without {@code lenient},
   * each of those 128 slots would need a row of its own, a {@code drop} or a {@code constant} on a
   * mapper field, to satisfy the bijection. A mapper field built by {@code
   * Telescope.mapperForward(...)} is lenient in the same way.
   *
   * <p><b>Round-trip-loss warning, by direction name.</b> {@code lenient = true} produces a
   * <em>partial-Iso</em>. The forward direction {@code BRIDGE.read(source)} is fine — unmatched
   * Target fields take JLS defaults, which is the whole point. The backward direction {@code
   * BRIDGE.set(source, target)} is the lossy one: every {@code Source}-side field that has no
   * {@code Target} counterpart comes back populated at the JLS default ({@code null} for every
   * reference type, zero for primitives), regardless of what the original Source held. A collection
   * slot comes back {@code null}, not empty. Adopters who rely on backward round-trip safety must
   * NOT set {@code lenient}. The generated {@code <X>Bridge} class javadoc carries a matching
   * warning so the asymmetry is unambiguous in IDE auto-complete.
   *
   * <p>Same-name matches still go through their normal type-safety pipeline — {@code lenient} only
   * removes the bijection-completeness check, never the per-pair type checks.
   *
   * <p>An enum pair converts by constant name. A strict bridge needs a counterpart for every
   * constant on each side; a lenient one needs one for every source constant only, so a target enum
   * with extra constants is accepted, and its backward sends such a constant to null.
   */
  boolean lenient() default false;
}

package io.github.eschizoid.telescope;

import static io.github.eschizoid.telescope.mapping.Mapping.to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * A plain {@code to(src, tgt)} row between two properties of different enum types converts by
 * constant name, both ways, and the mapper refuses at build a pair whose constants do not all line
 * up in each direction it converts.
 */
class RenamedEnumRowTest {

  enum EntityStatus {
    ACTIVE,
    SUSPENDED,
    CLOSED,
  }

  enum DtoState {
    ACTIVE,
    SUSPENDED,
    CLOSED,
  }

  enum DtoStateMissingClosed {
    ACTIVE,
    SUSPENDED,
  }

  enum DtoStateExtraPending {
    ACTIVE,
    SUSPENDED,
    CLOSED,
    PENDING,
  }

  record UserEntity(String id, EntityStatus status) {}

  record UserDto(String id, DtoState state) {}

  record UserDtoMissing(String id, DtoStateMissingClosed state) {}

  record UserDtoExtra(String id, DtoStateExtraPending state) {}

  @Nested
  @DisplayName("enums with identical constants line up by name")
  class HappyPath {

    @Test
    @DisplayName("every constant converts through the renamed property")
    void roundTrip() {
      final var mapper = Telescope.mapperForward(
        UserEntity.class,
        UserDto.class,
        to(UserEntity::status, UserDto::state)
      );
      for (final var status : EntityStatus.values()) {
        final var entity = new UserEntity("u1", status);
        final var dto = mapper.map(entity);
        assertEquals(status.name(), dto.state().name());
      }
    }

    @Test
    @DisplayName("a null constant converts to null")
    void nullPropagates() {
      final var mapper = Telescope.mapperForward(
        UserEntity.class,
        UserDto.class,
        to(UserEntity::status, UserDto::state)
      );
      assertNull(mapper.map(new UserEntity("u1", null)).state());
    }
  }

  @Nested
  @DisplayName("constants that do not line up are refused when the mapper is built")
  class Exhaustiveness {

    @Test
    @DisplayName("a source constant the target lacks is named")
    void missingOnTarget() {
      final var ex = assertThrows(IllegalStateException.class, () ->
        Telescope.mapperForward(UserEntity.class, UserDtoMissing.class, to(UserEntity::status, UserDtoMissing::state))
      );
      assertTrue(ex.getMessage().contains("no constant named CLOSED"), ex::getMessage);
      assertTrue(ex.getMessage().contains("DtoStateMissingClosed"), ex::getMessage);
    }

    @Test
    @DisplayName("a forward-only mapper takes a target with a constant the source lacks")
    void forwardOnlyTakesAnExtraTargetConstant() {
      final var mapper = Telescope.mapperForward(
        UserEntity.class,
        UserDtoExtra.class,
        to(UserEntity::status, UserDtoExtra::state)
      );
      assertEquals(DtoStateExtraPending.CLOSED, mapper.map(new UserEntity("u1", EntityStatus.CLOSED)).state());
    }
  }
}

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
    @DisplayName("every constant converts forward and back through the renamed property")
    void roundTrip() {
      final var mapper = Telescope.mapper(UserEntity.class, UserDto.class, to(UserEntity::status, UserDto::state));
      for (final var status : EntityStatus.values()) {
        final var entity = new UserEntity("u1", status);
        final var dto = mapper.forward(entity);
        assertEquals(status.name(), dto.state().name());
        assertEquals(entity, mapper.backward(dto));
      }
    }

    @Test
    @DisplayName("a null constant converts to null both ways")
    void nullPropagates() {
      final var mapper = Telescope.mapper(UserEntity.class, UserDto.class, to(UserEntity::status, UserDto::state));
      assertNull(mapper.forward(new UserEntity("u1", null)).state());
      assertNull(mapper.backward(new UserDto("u1", null)).status());
    }
  }

  @Nested
  @DisplayName("constants that do not line up are refused when the mapper is built")
  class Exhaustiveness {

    @Test
    @DisplayName("a source constant the target lacks is named")
    void missingOnTarget() {
      final var ex = assertThrows(IllegalStateException.class, () ->
        Telescope.mapper(UserEntity.class, UserDtoMissing.class, to(UserEntity::status, UserDtoMissing::state))
      );
      assertTrue(ex.getMessage().contains("no constant named CLOSED"), ex::getMessage);
      assertTrue(ex.getMessage().contains("DtoStateMissingClosed"), ex::getMessage);
    }

    @Test
    @DisplayName("a target constant the source lacks is named, since the way back needs it")
    void missingOnSource() {
      final var ex = assertThrows(IllegalStateException.class, () ->
        Telescope.mapper(UserEntity.class, UserDtoExtra.class, to(UserEntity::status, UserDtoExtra::state))
      );
      assertTrue(ex.getMessage().contains("no constant named PENDING"), ex::getMessage);
      assertTrue(ex.getMessage().contains("backward direction"), ex::getMessage);
    }

    @Test
    @DisplayName("a forward-only mapper takes a target with a constant the source lacks")
    void forwardOnlyTakesAnExtraTargetConstant() {
      final var mapper = Telescope.mapperForward(
        UserEntity.class,
        UserDtoExtra.class,
        to(UserEntity::status, UserDtoExtra::state)
      );
      assertEquals(DtoStateExtraPending.CLOSED, mapper.forward(new UserEntity("u1", EntityStatus.CLOSED)).state());
    }
  }
}

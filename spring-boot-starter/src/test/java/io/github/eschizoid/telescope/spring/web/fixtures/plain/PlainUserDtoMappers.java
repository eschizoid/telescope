package io.github.eschizoid.telescope.spring.web.fixtures.plain;

import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.spring.web.fixtures.User;
import io.github.eschizoid.telescope.spring.web.fixtures.UserDto;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Maps a user's name to the DTO's full name. */
@Configuration(proxyBeanMethods = false)
public class PlainUserDtoMappers {

  /** Default constructor invoked by Spring's bean factory. */
  public PlainUserDtoMappers() {}

  @Bean
  Mapper<User, UserDto> plainUserDto() {
    return Telescope.mapper(User.class, UserDto.class, to(User::name, UserDto::fullName));
  }
}

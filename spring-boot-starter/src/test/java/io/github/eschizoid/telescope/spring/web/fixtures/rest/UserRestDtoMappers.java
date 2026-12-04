package io.github.eschizoid.telescope.spring.web.fixtures.rest;

import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.spring.web.fixtures.UserDto;
import io.github.eschizoid.telescope.spring.web.fixtures.UserRestDto;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Maps the DTO's full name to the REST DTO's name. */
@Configuration(proxyBeanMethods = false)
public class UserRestDtoMappers {

  /** Default constructor invoked by Spring's bean factory. */
  public UserRestDtoMappers() {}

  @Bean
  Mapper<UserDto, UserRestDto> userRestDto() {
    return Telescope.mapper(UserDto.class, UserRestDto.class, to(UserDto::fullName, UserRestDto::name));
  }
}

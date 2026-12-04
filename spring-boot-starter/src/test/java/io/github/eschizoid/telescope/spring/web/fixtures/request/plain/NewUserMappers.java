package io.github.eschizoid.telescope.spring.web.fixtures.request.plain;

import static io.github.eschizoid.telescope.mapping.Mapping.to;

import io.github.eschizoid.telescope.Telescope;
import io.github.eschizoid.telescope.conversion.Mapper;
import io.github.eschizoid.telescope.spring.web.fixtures.request.CreateUserRequest;
import io.github.eschizoid.telescope.spring.web.fixtures.request.NewUser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Renames both components and lower-cases the email, which no direct JSON read into NewUser
 * produces.
 */
@Configuration(proxyBeanMethods = false)
public class NewUserMappers {

  /** Default constructor invoked by Spring's bean factory. */
  public NewUserMappers() {}

  @Bean
  Mapper<CreateUserRequest, NewUser> newUser() {
    return Telescope.mapper(
      CreateUserRequest.class,
      NewUser.class,
      to(CreateUserRequest::displayName, NewUser::name),
      to(CreateUserRequest::emailAddress, NewUser::email, String::toLowerCase, email -> email)
    );
  }
}

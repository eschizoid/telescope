package io.github.eschizoid.telescope.consumer;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

/**
 * The README's resource as the consumer compiles it: the service commits, and each response is
 * mapped through {@code DTO} afterwards.
 */
@SpringBootTest(classes = HeroApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class OrderResourceTest extends OrderResourceContract {}

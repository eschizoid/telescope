package io.github.eschizoid.telescope.consumer;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

/**
 * The entity guide's resource with Spring Boot's default, Open Session In View on: the controller
 * still holds the transaction, and every answer is the one it gives with the property off.
 */
@SpringBootTest(classes = HeroApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class OrderResourceWithOpenSessionInViewTest extends OrderResourceContract {}

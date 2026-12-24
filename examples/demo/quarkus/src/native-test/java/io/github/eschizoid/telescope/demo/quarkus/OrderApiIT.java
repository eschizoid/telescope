package io.github.eschizoid.telescope.demo.quarkus;

import io.quarkus.test.junit.QuarkusIntegrationTest;

/**
 * Every call {@link OrderApiTest} makes, against the native executable. The shipping label maps
 * through the bean of a {@code @Bridge} field in the warehouse's own package, which the image
 * builds at run time from the field's generated provider, found only through the service provider
 * registration the telescope extension makes.
 */
@QuarkusIntegrationTest
class OrderApiIT extends OrderApiTest {}

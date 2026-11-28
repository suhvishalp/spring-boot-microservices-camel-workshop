package com.shopcentral.catalog.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;

/**
 * A test of the persistence layer only: entities, Spring Data repositories, Flyway and a {@code JdbcTemplate},
 * no web server and none of our services. Every test runs in a transaction that is rolled back, so the seed
 * is intact for the next one.
 *
 * <p>{@code replace = NONE}: {@code @DataJpaTest} would otherwise look for an embedded database. Ours is the
 * MySQL container, the same one the full tests use.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MySqlContainerConfiguration.class)
public @interface JpaSliceTest {
}

package dev.dropline.catalog.support;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Postgres and Redis for all integration tests, started <b>once per JVM</b> ("singleton containers").
 *
 * <p>Before, every IT class declared its own {@code @Container}, so each class started (and stopped) fresh
 * containers. Here they start in a static initializer the first time any subclass is loaded and live until
 * the JVM exits (Testcontainers' Ryuk container removes them afterwards). No {@code @Testcontainers} /
 * {@code @Container}: those would stop them after each class.
 *
 * <p>{@code @ServiceConnection} makes Spring Boot point the DataSource and Redis client at the containers,
 * with no manual property wiring. Spring also caches application contexts between test classes with the
 * same configuration, so a shared container + shared context makes the whole IT suite much faster.
 *
 * <p>Tests that share containers must not depend on an empty database or cache: clean up what you rely on
 * (see {@code EventCachingIT#setUp}).
 */
public abstract class SharedContainers {

    @ServiceConnection
    protected static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17");

    @ServiceConnection(name = "redis")
    protected static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7").withExposedPorts(6379);

    static {
        POSTGRES.start();
        REDIS.start();
    }
}

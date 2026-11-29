package dev.dropline.catalog.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import dev.dropline.catalog.support.AbstractIntegrationTest;
import java.util.Arrays;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * All Flyway migrations apply on a clean Postgres (the shared container starts empty), and the schema they
 * create is what Hibernate expects ({@code ddl-auto: validate} would already fail the context otherwise).
 */
class FlywayMigrationIT extends AbstractIntegrationTest {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldApplyEveryMigrationSuccessfully() {
        var info = flyway.info();

        assertThat(info.pending()).as("pending migrations").isEmpty();
        assertThat(info.applied()).isNotEmpty();
        assertThat(Arrays.stream(info.applied()).map(MigrationInfo::getState))
                .as("state of every applied migration")
                .containsOnly(MigrationState.SUCCESS);
    }

    @Test
    void shouldCreateTheCatalogTables() {
        var tables = jdbc.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                """, String.class);

        assertThat(tables).contains("venue", "event", "price_tier", "seat", "flyway_schema_history");
    }

    @Test
    void shouldStoreTheVenueLayoutAsJsonb() {
        var type = jdbc.queryForObject("""
                SELECT data_type
                FROM information_schema.columns
                WHERE table_name = 'venue' AND column_name = 'layout'
                """, String.class);

        assertThat(type).isEqualTo("jsonb");
    }

    @Test
    void shouldPreventTwoSeatsAtTheSamePlace() {
        var constraints = jdbc.queryForList("""
                SELECT constraint_name
                FROM information_schema.table_constraints
                WHERE table_name = 'seat' AND constraint_type = 'UNIQUE'
                """, String.class);

        assertThat(constraints).contains("uq_seat_event_location");
    }
}

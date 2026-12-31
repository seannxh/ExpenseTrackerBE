package com.springboot.api.expensetracker;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Builds the schema only from the migrations, then lets Hibernate validate it against every entity, the way production
 * starts. If an entity changes without a migration, the app context fails to start and this test fails.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:flywaytest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "spring.flyway.enabled=true",
        // Production's dialect, so the id table hibernate_sequence is checked as MySQL uses it.
        "spring.jpa.database-platform=org.hibernate.dialect.MySQLDialect",
        "spring.jpa.hibernate.ddl-auto=validate"})
@ActiveProfiles("test")
class FlywayMigrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired Flyway flyway;

    @Test
    void everyMigrationRanAndTheSchemaMatchesTheEntities() {
        List<Map<String, Object>> history = jdbc.queryForList(
                "SELECT \"version\", \"success\" FROM \"flyway_schema_history\" WHERE \"version\" IS NOT NULL "
                        + "ORDER BY \"installed_rank\"");
        assertEquals(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15"), history.stream().map(r -> String.valueOf(r.get("version"))).toList());
        assertTrue(history.stream().allMatch(r -> Boolean.TRUE.equals(r.get("success"))));
        assertEquals(0, flyway.info().pending().length);
    }

    @Test
    void amountsAreExactDecimalsAfterV2() {
        Map<String, Object> column = jdbc.queryForMap("SELECT DATA_TYPE, NUMERIC_PRECISION, NUMERIC_SCALE "
                + "FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'expense_model' AND COLUMN_NAME = 'amount'");
        assertTrue(String.valueOf(column.get("DATA_TYPE")).toUpperCase().matches(".*(DEC|NUMERIC).*"), column.toString());
        assertEquals(12, ((Number) column.get("NUMERIC_PRECISION")).intValue());
        assertEquals(2, ((Number) column.get("NUMERIC_SCALE")).intValue());
    }

    @Test
    void anExistingDatabaseIsBaselinedNotRebuilt() {
        // What production looks like: tables made by ddl-auto=update, no Flyway history, amount still DOUBLE.
        String url = "jdbc:h2:mem:existingdb;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        JdbcTemplate existing = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(url, "sa", ""));
        existing.execute("CREATE TABLE expense_model (id BIGINT NOT NULL PRIMARY KEY, amount DOUBLE PRECISION)");
        existing.update("INSERT INTO expense_model (id, amount) VALUES (1, 19.99)");
        existing.execute("CREATE TABLE user_details (id BIGINT NOT NULL PRIMARY KEY)");
        existing.execute("CREATE TABLE bank_connections (id BIGINT NOT NULL PRIMARY KEY)");
        existing.execute("CREATE TABLE direct_messages (id BIGINT NOT NULL PRIMARY KEY, body VARCHAR(1000))");
        existing.update("INSERT INTO direct_messages (id, body) VALUES (1, 'sent before encryption')");

        Flyway flyway = Flyway.configure().dataSource(url, "sa", "").baselineOnMigrate(true).baselineVersion("1").load();
        // The app records the baseline itself with plain SQL, because TiDB rejects Flyway's CREATE TABLE ... AS SELECT.
        FlywayBaselineConfig.recordBaselineIfNeeded(flyway);
        assertEquals(1, existing.queryForObject("SELECT COUNT(*) FROM \"flyway_schema_history\"", Integer.class));
        flyway.migrate();
        FlywayBaselineConfig.recordBaselineIfNeeded(flyway); // a second start changes nothing

        List<String> steps = existing.queryForList("SELECT \"version\" || ' ' || \"type\" FROM \"flyway_schema_history\" "
                + "WHERE \"version\" IS NOT NULL ORDER BY \"installed_rank\"", String.class);
        assertEquals(List.of("1 BASELINE", "2 SQL", "3 SQL", "4 SQL", "5 SQL", "6 SQL", "7 SQL", "8 SQL", "9 SQL", "10 SQL", "11 SQL", "12 SQL", "13 SQL", "14 SQL", "15 SQL"), steps, "V1 is only recorded as the baseline; the rest run");
        assertEquals("sent before encryption",
                existing.queryForObject("SELECT body FROM direct_messages WHERE id = 1", String.class));
        assertEquals(0, existing.queryForObject(
                "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_NAME = 'watched_items'", Integer.class),
                "V1 must not create tables on an existing database");
        assertEquals(new java.math.BigDecimal("19.99"),
                existing.queryForObject("SELECT amount FROM expense_model WHERE id = 1", java.math.BigDecimal.class));
    }
}

package com.springboot.api.expensetracker;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.Configuration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Records the baseline in Flyway's history table with plain SQL before Flyway runs.
 *
 * <p>On an existing database, Flyway's MySQL support creates the history table and its baseline row in one
 * {@code CREATE TABLE ... AS SELECT} statement. TiDB (our hosted database) rejects that ("not implemented yet"), so the
 * app couldn't start. Here the table is made with a plain {@code CREATE TABLE} and the baseline row is inserted, which is
 * exactly what Flyway would have written. Flyway then sees version 1 as the baseline and runs the newer migrations as
 * usual. A brand-new, empty database is left to Flyway, which builds it from V1 without that statement.
 */
@org.springframework.context.annotation.Configuration
public class FlywayBaselineConfig {

    @Bean
    FlywayMigrationStrategy baselineThenMigrate() {
        return flyway -> {
            recordBaselineIfNeeded(flyway);
            flyway.migrate();
        };
    }

    /** Writes the baseline row when the database already has tables but no Flyway history yet. */
    public static void recordBaselineIfNeeded(Flyway flyway) {
        Configuration config = flyway.getConfiguration();
        if (!config.isBaselineOnMigrate()) return;
        DataSource dataSource = config.getDataSource();
        String table = config.getTable();
        try (Connection c = dataSource.getConnection()) {
            boolean historyExists = false;
            boolean otherTables = false;
            DatabaseMetaData meta = c.getMetaData();
            try (ResultSet rs = meta.getTables(c.getCatalog(), c.getSchema(), "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    if (rs.getString("TABLE_NAME").equalsIgnoreCase(table)) historyExists = true;
                    else otherTables = true;
                }
            }
            if (!otherTables) return; // empty database: Flyway builds everything from V1
            String q = "`" + table + "`";
            try (Statement s = c.createStatement()) {
                if (!historyExists) {
                    s.execute("CREATE TABLE " + q + " ("
                            + "`installed_rank` INT NOT NULL, `version` VARCHAR(50), `description` VARCHAR(200) NOT NULL, "
                            + "`type` VARCHAR(20) NOT NULL, `script` VARCHAR(1000) NOT NULL, `checksum` INT, "
                            + "`installed_by` VARCHAR(100) NOT NULL, `installed_on` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                            + "`execution_time` INT NOT NULL, `success` BOOL NOT NULL, "
                            + "CONSTRAINT `" + table + "_pk` PRIMARY KEY (`installed_rank`)) ENGINE=InnoDB");
                    s.execute("CREATE INDEX `" + table + "_s_idx` ON " + q + " (`success`)");
                }
                try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + q)) {
                    if (rs.next() && rs.getInt(1) > 0) return; // history already recorded
                }
            }
            String user = config.getInstalledBy() != null ? config.getInstalledBy() : meta.getUserName();
            if (user == null || user.isBlank()) user = "app";
            int at = user.indexOf('@');
            if (at > 0) user = user.substring(0, at);
            try (PreparedStatement p = c.prepareStatement("INSERT INTO " + q
                    + " (`installed_rank`, `version`, `description`, `type`, `script`, `checksum`, `installed_by`,"
                    + " `execution_time`, `success`) VALUES (1, ?, ?, 'BASELINE', ?, NULL, ?, 0, TRUE)")) {
                p.setString(1, config.getBaselineVersion().getVersion());
                p.setString(2, config.getBaselineDescription());
                p.setString(3, config.getBaselineDescription());
                p.setString(4, user.length() > 100 ? user.substring(0, 100) : user);
                p.executeUpdate();
            }
            if (!c.getAutoCommit()) c.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("Couldn't record the Flyway baseline", e);
        }
    }
}

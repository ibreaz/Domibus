package eu.domibus.core;

import com.zaxxer.hikari.HikariDataSource;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.datasource.DataSourceConstants;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.DomibusMTTestDatasourceConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_GENERAL_SCHEMA;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that opening a physical connection preserves existing general and tenant test schemas.
 *
 * @author Ion Perpegel
 * @since 5.2.2
 */
class MultiTenantTestDatasourceIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(MultiTenantTestDatasourceIT.class);

    @Autowired
    @Qualifier(DataSourceConstants.DOMIBUS_JDBC_DATA_SOURCE)
    private DataSource dataSource;

    @Test
    void newPhysicalConnectionPreservesGeneralAndTenantSchemas() throws Exception {
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        List<String> schemas = List.of(domibusPropertyProvider.getProperty(DOMIBUS_DATABASE_GENERAL_SCHEMA),
                DomibusMTTestDatasourceConfiguration.SCHEMA_DEFAULT, DomibusMTTestDatasourceConfiguration.SCHEMA_RED);
        String markerTable = "IT_CONNECTION_" + UUID.randomUUID().toString().replace("-", "");

        // These test-only tables probe database lifecycle; no Domibus business entities are fabricated.
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            try {
                for (String schema : schemas) {
                    statement.execute("CREATE TABLE " + schema + "." + markerTable + " (MARKER INT)");
                    statement.executeUpdate("INSERT INTO " + schema + "." + markerTable + " VALUES (1)");
                }
                connection.commit();

                LOG.info("Opening a new physical connection to verify existing test schemas are not reinitialized");
                // Bypass pool reuse so this assertion always exercises a newly opened physical connection.
                try (Connection newConnection = DriverManager.getConnection(pool.getJdbcUrl(), pool.getUsername(), pool.getPassword());
                     Statement verification = newConnection.createStatement()) {
                    for (String schema : schemas) {
                        try (ResultSet result = verification.executeQuery("SELECT MARKER FROM " + schema + "." + markerTable)) {
                            assertTrue(result.next(), "Existing data must survive in schema " + schema);
                            assertEquals(1, result.getInt(1), "Existing data must remain unchanged in schema " + schema);
                        }
                    }
                }
            } finally {
                LOG.info("Removing connection-lifecycle test tables [{}]", markerTable);
                for (String schema : schemas) {
                    statement.execute("DROP TABLE IF EXISTS " + schema + "." + markerTable);
                }
                connection.commit();
            }
        }
    }
}

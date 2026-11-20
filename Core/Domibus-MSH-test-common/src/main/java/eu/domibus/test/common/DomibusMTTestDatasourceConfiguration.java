package eu.domibus.test.common;

import com.zaxxer.hikari.HikariDataSource;
import eu.domibus.api.datasource.DataSourceConstants;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import net.ttddyy.dsproxy.listener.logging.SLF4JQueryLoggingListener;
import net.ttddyy.dsproxy.listener.logging.SLF4JLogLevel;
import net.ttddyy.dsproxy.support.ProxyDataSourceBuilder;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.IOUtils;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.InputStreamSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import javax.sql.DataSource;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.TimeZone;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_GENERAL_SCHEMA;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * @author Ion Perpegel
 * @since 5.1
 */
@Configuration
public class DomibusMTTestDatasourceConfiguration {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusMTTestDatasourceConfiguration.class);
    public static final String SCHEMA_DEFAULT = "test_domain1";
    public static final String SCHEMA_RED = "test_domain2";



    @Autowired
    protected DomibusPropertyProvider domibusPropertyProvider;

    @Bean
    public AnnotationConfigWebApplicationContext annotationConfigWebApplicationContext() {
        return new AnnotationConfigWebApplicationContext();
    }

    @Primary
    @Bean(name = {DataSourceConstants.DOMIBUS_JDBC_DATA_SOURCE, DataSourceConstants.DOMIBUS_JDBC_QUARTZ_DATA_SOURCE}, destroyMethod = "close")
    public DataSource domibusDatasource() {
        HikariDataSource dataSource = createDataSource();

        SLF4JQueryLoggingListener loggingListener = new SLF4JQueryLoggingListener();
        loggingListener.setQueryLogEntryCreator(new InlineQueryLogEntryCreator());
        return ProxyDataSourceBuilder
                .create(dataSource)
                .countQuery()
                .logQueryBySlf4j(SLF4JLogLevel.INFO)
                .name("domibusDatasourceProxy")
                .listener(loggingListener)
                .build();
    }

    private HikariDataSource createDataSource() {
        // Complete schema creation before the pool can open connections for application/test queries.
        JdbcDataSource h2DataSource = createH2Datasource();

        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        // no INIT in this URL: pooled connections must not re-run the scripts
        dataSource.setJdbcUrl(h2DataSource.getUrl());
        dataSource.setUsername(h2DataSource.getUser());
        dataSource.setPassword(h2DataSource.getPassword());
        // the scripts leave the connection on the last schema they create; keep it as the default schema for the pooled connections
        dataSource.setConnectionInitSql("SET SCHEMA " + SCHEMA_RED);
        dataSource.setAutoCommit(false);

        dataSource.setConnectionTestQuery("SELECT 1");
        dataSource.setMaxLifetime(5 * 1000L);
        dataSource.setConnectionTimeout(5 * 1000L);
        dataSource.setIdleTimeout(5 * 1000L);
        dataSource.setMaximumPoolSize(100);
        return dataSource;
    }

    private JdbcDataSource createH2Datasource() {
        JdbcDataSource result = new JdbcDataSource();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        String schemaH2ScriptFullPath = writeScriptFromClasspathToLocalDirectory("schema-h2.sql", "config/database");

        String generalSchemaName = "test_general_" + System.currentTimeMillis();
        LOG.info(highlightInfo("Using schema [" + generalSchemaName + "]"));

        //Enable logs for H2 with ';TRACE_LEVEL_FILE=4' at the end of databaseUrlTemplate
        final String databaseUrlTemplate = "jdbc:h2:mem:%s;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=false;CASE_INSENSITIVE_IDENTIFIERS=TRUE;" +
                "NON_KEYWORDS=DAY,VALUE;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_LOCK_TIMEOUT=3000";

        System.setProperty(DOMIBUS_DATABASE_GENERAL_SCHEMA, generalSchemaName);
        // Keep the fixture database named even when a single-tenant context overrides the general schema property.
        String databaseUrl = String.format(databaseUrlTemplate, generalSchemaName);
        LOG.info("Using database URL [{}]", databaseUrl);

        result.setUrl(databaseUrl);
        result.setUser("sa");
        result.setPassword("");
        initializeDatabase(result, generalSchemaName, schemaH2ScriptFullPath);
        return result;
    }

    /**
     * Initializes the general schema, both tenant schemas and Spring Session tables once for this test database.
     *
     * <p>EDELIVERY-17392: H2 executes a JDBC URL's {@code INIT} commands for every new physical connection,
     * not just when the database is first created. Previously, pool expansion reran these scripts, including
     * {@code DROP ALL OBJECTS}, while other connections were already in use. Queries could encounter missing
     * tables, and domain validation could cache a domain list without {@code default}, causing subsequent
     * crypto initialization and Split & Join tests to fail.</p>
     *
     * <p>Run the same scripts synchronously on the unpooled datasource before exposing the pool, and keep
     * its JDBC URL free of initialization commands. {@code DB_CLOSE_DELAY=-1} preserves the initialized
     * in-memory database when this initialization connection closes.</p>
     */
    private void initializeDatabase(DataSource dataSource, String generalSchemaName, String schemaH2ScriptFullPath) {
        LOG.info("Initializing test database schemas once before starting the connection pool [{}]", generalSchemaName);
        String scripts = createGeneralSchemaSqlScripts(generalSchemaName)
                + createDomainSQLScripts(SCHEMA_DEFAULT)
                + createDomainSQLScripts(SCHEMA_RED)
                + "runscript from '" + FilenameUtils.separatorsToUnix(schemaH2ScriptFullPath) + "';";
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        populator.setSqlScriptEncoding(StandardCharsets.UTF_8.name());
        populator.addScript(new ByteArrayResource(scripts.getBytes(StandardCharsets.UTF_8)));
        populator.execute(dataSource);
        LOG.info("Finished initializing test database schemas [{}]", generalSchemaName);
    }

    private String createGeneralSchemaSqlScripts(String name) {
        String script = "DROP ALL OBJECTS;\n" +
                "DROP TABLE IF EXISTS SPRING_SESSION_ATTRIBUTES;\n" +
                "DROP TABLE IF EXISTS SPRING_SESSION;\n" +
                "CREATE SCHEMA IF NOT EXISTS " + name + ";\n" +
                "SET SCHEMA " + name + ";";
        String generalSchemaCreateScript = writeScriptToLocalDirectory(script, "create_" + name + "_schema.sql");
        String generalSchemaDDLScript = writeScriptFromClasspathToLocalDirectory("domibus-h2-multi-tenancy.sql", "test-sql-scripts");
        String generalSchemaDataScript = writeScriptFromClasspathToLocalDirectory("domibus-h2-multi-tenancy-data.sql", "test-sql-scripts");

        return createSQLScripts(generalSchemaCreateScript, generalSchemaDDLScript, generalSchemaDataScript);
    }

    private String createDomainSQLScripts(String name) {
        String script = "CREATE SCHEMA IF NOT EXISTS " + name + ";\n" +
                "SET SCHEMA " + name + ";";
        String domainSchemaCreateScript = writeScriptToLocalDirectory(script, "create_" + name + "_schema.sql");
        String domainSchemaDDLScript = writeScriptFromClasspathToLocalDirectory("domibus-h2.sql", "test-sql-scripts");
        String domainSchemaDataScript = writeScriptFromClasspathToLocalDirectory("domibus-h2-data.sql", "test-sql-scripts");

        return createSQLScripts(domainSchemaCreateScript, domainSchemaDDLScript, domainSchemaDataScript);
    }

    private String createSQLScripts(String createScript, String ddlScript, String dataScript) {
        return "runscript from '" + FilenameUtils.separatorsToUnix(createScript) + "';"
                + "runscript from '" + FilenameUtils.separatorsToUnix(ddlScript) + "';"
                + "runscript from '" + FilenameUtils.separatorsToUnix(dataScript) + "';";
    }

    private String writeScriptToLocalDirectory(String script, String scriptName) {
        ByteArrayResource sourceRes = new ByteArrayResource(script.getBytes());

        return writeScript(scriptName, sourceRes);
    }

    private String writeScriptFromClasspathToLocalDirectory(String scriptName, String scriptDirectory) {
        String sourceScriptPath = scriptDirectory + "/" + scriptName;
        URL resource = this.getClass().getResource(sourceScriptPath);
        if (resource != null) {
            LOG.info("write script from resource [{}]", resource.getPath());
        }
        ClassPathResource sourceRes = new ClassPathResource(sourceScriptPath);

        try {
            LOG.info("write script from sourceRes [{}]", sourceRes.getURL());
        } catch (IOException e) {
            LOG.error("resource not found [{}]", sourceScriptPath);
        }
        return writeScript(scriptName, sourceRes);
    }

    private static String writeScript(String scriptName, InputStreamSource sourceRes) {

        final File testSqlScriptsDirectory = new File("target/test-sql-scripts");
        final File domibusScript = new File(testSqlScriptsDirectory, scriptName);
        String scriptFullPath = null;
        try {
            scriptFullPath = domibusScript.getCanonicalPath();
        } catch (IOException e) {
            LOG.error(e.getMessage(), e);
            fail("Could not get the full path for script [" + domibusScript + "]");
        }

        try (InputStream inputStream = sourceRes.getInputStream()) {
            LOG.debug("Database: Writing file [{}]", domibusScript);
            final byte[] data = IOUtils.toByteArray(inputStream);
            FileUtils.writeByteArrayToFile(domibusScript, data);
        } catch (IOException e) {
            LOG.error(e.getMessage(), e);
            fail("Could not write script from resource [" + sourceRes + "] to the local file [" + domibusScript + "]");
        }
        return scriptFullPath;
    }

    private static String highlightInfo(String message) {
        return "\n\n\n"+
                "**************** INFO **************** INFO **************** INFO **************** \n"+
                message+"\n"+
                "*******************************************************************************************\n\n\n";
    }


}

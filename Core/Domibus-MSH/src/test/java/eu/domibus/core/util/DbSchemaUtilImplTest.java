package eu.domibus.core.util;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DataBaseEngine;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.util.FaultyDatabaseSchemaNameException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.scheduling.SchedulingTaskExecutor;

import jakarta.persistence.*;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_DATABASE_SCHEMA;
import static org.mockito.Mockito.*;

/**
 * @author Lucian FURCA
 * @since 5.1
 */
@SuppressWarnings({"SqlDialectInspection", "SqlNoDataSourceInspection"})
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DbSchemaUtilImplTest {

    private static final String DOMAIN = "domain";

    private static final String DOMAIN_DB_SCHEMA = "domibus_domain";

    private DbSchemaUtilImpl dbSchemaUtilImpl;

    @Mock
    private DataSource dataSource;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Mock
    private EntityManagerFactory entityManagerFactory;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    protected SchedulingTaskExecutor schedulingTaskExecutor;

    @Mock
    private EntityManager entityManager;

    @Mock
    private EntityTransaction transaction;

    @Mock
    private Query query;

    @Mock
    Map<Domain, String> domainSchemas;

    @Mock
    Connection connection;

    @Mock
    Statement statement;

    @BeforeEach
    public void init() {
        Mockito.lenient().when(entityManagerFactory.createEntityManager()).thenReturn(entityManager);
        dbSchemaUtilImpl = new DbSchemaUtilImpl(dataSource, domibusConfigurationService,
                domibusPropertyProvider, schedulingTaskExecutor);
    }

    @Test
    public void givenDatabaseSchemaWhenDatabaseEngineIsOracleThenCorrespondingSqlIsGenerated() {
        //given
        String databaseSchema = DOMAIN_DB_SCHEMA;

        //when
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.ORACLE);
        String actual = dbSchemaUtilImpl.getSchemaChangeSQL(databaseSchema);

        //then
        Assertions.assertEquals("ALTER SESSION SET CURRENT_SCHEMA = " + databaseSchema, actual);
    }

    @Test
    public void givenDatabaseSchemaWhenDatabaseEngineIsMySqlThenCorrespondingSqlIsGenerated() {
        //given
        String databaseSchema = DOMAIN_DB_SCHEMA;

        //when
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.MYSQL);
        String actual = dbSchemaUtilImpl.getSchemaChangeSQL(databaseSchema);

        //then
        Assertions.assertEquals("USE " + databaseSchema, actual);
    }

    @Test
    public void givenDatabaseSchemaWhenDatabaseEngineIsH2ThenCorrespondingSqlIsGenerated() {
        //given
        String databaseSchema = DOMAIN_DB_SCHEMA;

        //when
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.H2);
        String actual = dbSchemaUtilImpl.getSchemaChangeSQL(databaseSchema);

        //then
        Assertions.assertEquals("SET SCHEMA " + databaseSchema, actual);
    }

    @Test
    public void givenDomainWithValidDbSchemaWhenTestingOnMySqlValidityTrueShouldBeReturned() throws SQLException {
        Domain domain = new Domain(DOMAIN, DOMAIN);
        dbSchemaUtilImpl.domainSchemas = domainSchemas;

        //when
        Mockito.when(dataSource.getConnection()).thenReturn(connection);
        Mockito.when(connection.createStatement()).thenReturn(statement);
        Mockito.when(domainSchemas.get(domain)).thenReturn(DOMAIN_DB_SCHEMA);
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.MYSQL);
        Mockito.when(statement.execute("USE " + DOMAIN_DB_SCHEMA)).thenReturn(true);
        boolean actualResult = dbSchemaUtilImpl.doIsDatabaseSchemaForDomainValid(domain);

        //then
        Assertions.assertTrue(actualResult);
    }

    @Test
    public void givenDomainWithValidDbSchemaWhenTestingOnH2ValidityTrueShouldBeReturned() throws SQLException {
        Domain domain = new Domain(DOMAIN, DOMAIN);
        dbSchemaUtilImpl.domainSchemas = domainSchemas;

        //when
        Mockito.when(dataSource.getConnection()).thenReturn(connection);
        Mockito.when(connection.createStatement()).thenReturn(statement);
        Mockito.when(domainSchemas.get(domain)).thenReturn(DOMAIN_DB_SCHEMA);
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.H2);
        Mockito.when(statement.execute("SET SCHEMA " + DOMAIN_DB_SCHEMA)).thenReturn(true);
        boolean actualResult = dbSchemaUtilImpl.doIsDatabaseSchemaForDomainValid(domain);

        //then
        Assertions.assertTrue(actualResult);
    }

    @Test
    public void givenDomainWithValidDbSchemaWhenTestingOnOracleValidityTrueShouldBeReturned() throws SQLException {
        //given
        Domain domain = new Domain(DOMAIN, DOMAIN);
        dbSchemaUtilImpl.domainSchemas = domainSchemas;

        //when
        Mockito.when(dataSource.getConnection()).thenReturn(connection);
        Mockito.when(connection.createStatement()).thenReturn(statement);
        Mockito.when(domainSchemas.get(domain)).thenReturn(DOMAIN_DB_SCHEMA);
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.ORACLE);
        Mockito.when(statement.execute("ALTER SESSION SET CURRENT_SCHEMA = " + DOMAIN_DB_SCHEMA)).thenReturn(true);
        boolean actualResult = dbSchemaUtilImpl.doIsDatabaseSchemaForDomainValid(domain);

        //then
        Assertions.assertTrue(actualResult);
    }

    @Test
    public void givenDomainWithFaultyDbSchemaWhenTestingValidityFalseShouldBeReturned() throws SQLException {
        //given
        Domain domain = new Domain(DOMAIN, DOMAIN);
        dbSchemaUtilImpl.domainSchemas = domainSchemas;

        //when
        Mockito.when(dataSource.getConnection()).thenReturn(connection);
        Mockito.when(connection.createStatement()).thenReturn(statement);
        Mockito.when(domainSchemas.get(domain)).thenReturn(DOMAIN_DB_SCHEMA);
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.MYSQL);
        Mockito.when(statement.execute("USE " + DOMAIN_DB_SCHEMA)).thenThrow(PersistenceException.class);
        boolean actualResult = dbSchemaUtilImpl.doIsDatabaseSchemaForDomainValid(domain);

        //then
        Assertions.assertFalse(actualResult);
    }

    @Test
    void givenDomainWithDbSchemaNameThatFailsSanityCheckWhenTestingThenFaultyDatabaseSchemaNameExceptionShouldBeThrown() {
        String dbSchemaName = "default'; select * from tb_user";
        Mockito.when(domibusConfigurationService.getDataBaseEngine()).thenReturn(DataBaseEngine.valueOf("MYSQL"));
        Assertions.assertThrows(FaultyDatabaseSchemaNameException.class, () -> dbSchemaUtilImpl.getSchemaChangeSQL(dbSchemaName));
    }

    @SuppressWarnings("MismatchedQueryAndUpdateOfCollection")
    @Test
    @Disabled("EDELIVERY-16821")
    public void getDatabaseSchemaWhenItIsAlreadyCached() {
        Domain defaultDomain = DomainService.DEFAULT_DOMAIN;
        dbSchemaUtilImpl.domainSchemas = domainSchemas;

        Map<Domain, String> domainSchemas = new HashMap<>();
        domainSchemas.put(defaultDomain, "defaultSchema");
        when(dbSchemaUtilImpl.getDBSchemaFromPropertyFile(defaultDomain)).thenReturn("defaultSchema");

        dbSchemaUtilImpl.getDatabaseSchema(defaultDomain);
        verify(domibusPropertyProvider, never()).getProperty(defaultDomain, DOMIBUS_DATABASE_SCHEMA);
    }

    @Test
    @Disabled("EDELIVERY-16821")
    public void getDatabaseSchema() {
        Domain defaultDomain = DomainService.DEFAULT_DOMAIN;
        dbSchemaUtilImpl.domainSchemas = new HashMap<>();
        String defaultSchema = "defaultSchema";
        when(dbSchemaUtilImpl.getDBSchemaFromPropertyFile(defaultDomain)).thenReturn(defaultSchema);

        //first call puts the schema in the cache
        Assertions.assertEquals(defaultSchema, dbSchemaUtilImpl.getDatabaseSchema(defaultDomain));

        //second call retrieves the schema in the cache
        Assertions.assertEquals(defaultSchema, dbSchemaUtilImpl.getDatabaseSchema(defaultDomain));
        dbSchemaUtilImpl.getDBSchemaFromPropertyFile(defaultDomain);
    }

    @Test
    public void getGeneralSchemaWhenItIsAlreadyCached() {
        dbSchemaUtilImpl.generalSchema = "generalSchema";

        dbSchemaUtilImpl.getGeneralSchema();
        verify(domibusPropertyProvider, never()).getProperty(DomainService.GENERAL_SCHEMA_PROPERTY);
    }

    @Test
    public void getGeneralSchema() {
        String generalSchema = "generalSchema";
        when(domibusPropertyProvider.getProperty(DomainService.GENERAL_SCHEMA_PROPERTY)).thenReturn(generalSchema);

        //first call puts the schema in the cache
        Assertions.assertEquals(generalSchema, dbSchemaUtilImpl.getGeneralSchema());

        //second call retrieves the schema in the cache
        Assertions.assertEquals(generalSchema, dbSchemaUtilImpl.getGeneralSchema());
        verify(domibusPropertyProvider).getProperty(DomainService.GENERAL_SCHEMA_PROPERTY);
    }

    @Test
    public void givenDbSchemaNameWithFaultyCharactersWhenSanityCheckingThenNameCheckShouldFail() {
        String dbSchemaName = "default' and select * from tb_user";
        Assertions.assertFalse(dbSchemaUtilImpl.isDatabaseSchemaNameSane(dbSchemaName));
    }

    @Test
    public void givenDbSchemaNameInCorrectFormatWhenSanityCheckingThenCheckNameShouldSucceed() {
        String dbSchemaName = "blue_default_scheme";
        Assertions.assertTrue(dbSchemaUtilImpl.isDatabaseSchemaNameSane(dbSchemaName));
    }
}

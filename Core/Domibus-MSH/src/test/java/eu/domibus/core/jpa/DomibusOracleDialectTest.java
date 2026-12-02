package eu.domibus.core.jpa;

import eu.domibus.api.property.DataBaseEngine;
import org.hibernate.boot.model.TypeContributions;
import org.hibernate.boot.registry.classloading.internal.ClassLoaderServiceImpl;
import org.hibernate.boot.registry.classloading.spi.ClassLoaderService;
import org.hibernate.dialect.DatabaseVersion;
import org.hibernate.engine.config.spi.ConfigurationService;
import org.hibernate.service.ServiceRegistry;
import org.hibernate.type.descriptor.jdbc.JdbcType;
import org.hibernate.type.descriptor.jdbc.VarcharJdbcType;
import org.hibernate.type.spi.TypeConfiguration;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.Types;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link DomibusOracleDialect}.
 *
 * @author Ioana Dragusanu
 * @since 5.2.4
 */
public class DomibusOracleDialectTest {

    private DomibusOracleDialect dialect;
    private TypeConfiguration typeConfiguration;

    @BeforeEach
    public void setUp() {
        dialect = new DomibusOracleDialect();
        typeConfiguration = new TypeConfiguration();
    }

    @Test
    public void testContributeTypesRegistersTimestampDescriptor() {
        TypeContributions typeContributions = () -> typeConfiguration;
        ServiceRegistry serviceRegistry = Mockito.mock(ServiceRegistry.class);
        ConfigurationService configurationService = Mockito.mock(ConfigurationService.class);
        // behave like an empty configuration: every setting resolves to the default supplied by the dialect
        when(configurationService.getSetting(anyString(), any(ConfigurationService.Converter.class), any())).thenAnswer(invocation -> invocation.getArgument(2));
        when(serviceRegistry.requireService(ConfigurationService.class)).thenReturn(configurationService);
        when(serviceRegistry.requireService(ClassLoaderService.class)).thenReturn(new ClassLoaderServiceImpl());

        dialect.contributeTypes(typeContributions, serviceRegistry);

        JdbcType descriptor = typeConfiguration.getJdbcTypeRegistry().getDescriptor(Types.TIMESTAMP);
        Assertions.assertSame(DomibusOracleTimestampTypeDescriptor.INSTANCE, descriptor);
    }

    @Test
    public void testResolveSqlTypeDescriptorTimestamp() {
        JdbcType descriptor = dialect.resolveSqlTypeDescriptor("TIMESTAMP", Types.TIMESTAMP, 0, 9, typeConfiguration.getJdbcTypeRegistry());
        Assertions.assertSame(DomibusOracleTimestampTypeDescriptor.INSTANCE, descriptor);
    }

    @Test
    public void testResolveSqlTypeDescriptorOther() {
        JdbcType descriptor = dialect.resolveSqlTypeDescriptor("VARCHAR2", Types.VARCHAR, 255, 0, typeConfiguration.getJdbcTypeRegistry());
        Assertions.assertSame(VarcharJdbcType.INSTANCE, descriptor);
    }

    @Test
    public void testDatabaseVersionConstructor() {
        DomibusOracleDialect versionedDialect = new DomibusOracleDialect(DatabaseVersion.make(19, 0));
        Assertions.assertEquals(19, versionedDialect.getVersion().getDatabaseMajorVersion());
    }

    @Test
    public void testDataBaseEngineResolution() {
        DataBaseEngine engine = DataBaseEngine.getDatabaseEngine(DomibusOracleDialect.class.getName());
        Assertions.assertEquals(DataBaseEngine.ORACLE, engine);
    }
}

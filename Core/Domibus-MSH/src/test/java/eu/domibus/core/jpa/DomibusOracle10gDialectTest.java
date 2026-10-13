package eu.domibus.core.jpa;

import eu.domibus.api.property.DataBaseEngine;
import org.hibernate.type.descriptor.sql.BitTypeDescriptor;
import org.hibernate.type.descriptor.sql.SqlTypeDescriptor;
import org.hibernate.type.descriptor.sql.TimestampTypeDescriptor;
import org.hibernate.type.descriptor.sql.VarcharTypeDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Types;

/**
 * Unit tests for {@link DomibusOracle10gDialect}.
 *
 * @author Ioana Dragusanu
 * @since 5.2.4
 */
public class DomibusOracle10gDialectTest {

    private DomibusOracle10gDialect dialect;

    @BeforeEach
    public void setUp() {
        dialect = new DomibusOracle10gDialect();
    }

    @Test
    public void testRemapSqlTypeDescriptorTimestamp() {
        SqlTypeDescriptor remapped = dialect.remapSqlTypeDescriptor(TimestampTypeDescriptor.INSTANCE);
        Assertions.assertSame(DomibusOracleTimestampTypeDescriptor.INSTANCE, remapped);
    }

    @Test
    public void testRemapSqlTypeDescriptorOther() {
        SqlTypeDescriptor remapped = dialect.remapSqlTypeDescriptor(VarcharTypeDescriptor.INSTANCE);
        Assertions.assertSame(VarcharTypeDescriptor.INSTANCE, remapped);
    }

    @Test
    public void testGetSqlTypeDescriptorOverrideTimestamp() {
        SqlTypeDescriptor descriptor = dialect.getSqlTypeDescriptorOverride(Types.TIMESTAMP);
        Assertions.assertSame(DomibusOracleTimestampTypeDescriptor.INSTANCE, descriptor);
    }

    @Test
    public void testGetSqlTypeDescriptorOverrideBoolean() {
        SqlTypeDescriptor descriptor = dialect.getSqlTypeDescriptorOverride(Types.BOOLEAN);
        Assertions.assertSame(BitTypeDescriptor.INSTANCE, descriptor);
    }

    @Test
    public void testDataBaseEngineResolution() {
        DataBaseEngine engine = DataBaseEngine.getDatabaseEngine(DomibusOracle10gDialect.class.getName());
        Assertions.assertEquals(DataBaseEngine.ORACLE, engine);
    }
}

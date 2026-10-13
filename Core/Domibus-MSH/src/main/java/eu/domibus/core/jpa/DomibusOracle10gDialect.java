package eu.domibus.core.jpa;

import org.hibernate.dialect.Oracle10gDialect;
import org.hibernate.type.descriptor.sql.SqlTypeDescriptor;

import java.sql.Types;

/**
 * Custom Oracle dialect extending {@link Oracle10gDialect} to fix Oracle TIMESTAMP binding issue
 * causing child cursor explosion and long database locks (EDELIVERY-17017, EDELIVERY-16952).
 *
 * @author Ioana Dragusanu
 * @since 5.2.4
 */
public class DomibusOracle10gDialect extends Oracle10gDialect {

    public DomibusOracle10gDialect() {
        super();
    }

    @Override
    public SqlTypeDescriptor remapSqlTypeDescriptor(SqlTypeDescriptor sqlTypeDescriptor) {
        if (sqlTypeDescriptor != null && sqlTypeDescriptor.getSqlType() == Types.TIMESTAMP) {
            return DomibusOracleTimestampTypeDescriptor.INSTANCE;
        }
        return super.remapSqlTypeDescriptor(sqlTypeDescriptor);
    }

    @Override
    protected SqlTypeDescriptor getSqlTypeDescriptorOverride(int sqlType) {
        if (sqlType == Types.TIMESTAMP) {
            return DomibusOracleTimestampTypeDescriptor.INSTANCE;
        }
        return super.getSqlTypeDescriptorOverride(sqlType);
    }
}

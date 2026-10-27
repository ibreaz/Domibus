package eu.domibus.core.jpa;

import org.hibernate.boot.model.TypeContributions;
import org.hibernate.dialect.DatabaseVersion;
import org.hibernate.dialect.OracleDialect;
import org.hibernate.engine.jdbc.dialect.spi.DialectResolutionInfo;
import org.hibernate.service.ServiceRegistry;
import org.hibernate.type.descriptor.jdbc.JdbcType;
import org.hibernate.type.descriptor.jdbc.spi.JdbcTypeRegistry;

import java.sql.Types;

/**
 * Custom Oracle dialect extending {@link OracleDialect} to fix Oracle TIMESTAMP binding issue
 * causing child cursor explosion and long database locks (EDELIVERY-17017, EDELIVERY-16952).
 *
 * @author Ioana Dragusanu
 * @since 5.2.4
 */
public class DomibusOracleDialect extends OracleDialect {

    public DomibusOracleDialect() {
        super();
    }

    public DomibusOracleDialect(DatabaseVersion version) {
        super(version);
    }

    public DomibusOracleDialect(DialectResolutionInfo info) {
        super(info);
    }

    @Override
    public void contributeTypes(TypeContributions typeContributions, ServiceRegistry serviceRegistry) {
        super.contributeTypes(typeContributions, serviceRegistry);
        typeContributions.contributeJdbcType(DomibusOracleTimestampTypeDescriptor.INSTANCE);
    }

    @Override
    public JdbcType resolveSqlTypeDescriptor(String columnTypeName, int jdbcTypeCode, int precision, int scale, JdbcTypeRegistry jdbcTypeRegistry) {
        if (jdbcTypeCode == Types.TIMESTAMP) {
            return DomibusOracleTimestampTypeDescriptor.INSTANCE;
        }
        return super.resolveSqlTypeDescriptor(columnTypeName, jdbcTypeCode, precision, scale, jdbcTypeRegistry);
    }
}

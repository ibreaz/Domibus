package eu.domibus.core.jpa;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.hibernate.internal.CoreLogging;
import org.hibernate.type.descriptor.JdbcTypeNameMapper;
import org.hibernate.type.descriptor.ValueBinder;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JavaTypeDescriptor;
import org.hibernate.type.descriptor.sql.BasicBinder;
import org.hibernate.type.descriptor.sql.TimestampTypeDescriptor;
import org.jboss.logging.Logger;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

/**
 * Custom {@link TimestampTypeDescriptor} for Oracle that forces binding null timestamp values
 * with an explicit scale (9) via {@code setObject(..., null, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE)}
 * instead of {@code setNull(..., Types.TIMESTAMP)}.
 * This prevents the scale 0 &lt;-&gt; 9 alternation on Oracle bind metadata that causes child cursor explosion
 * (Bind mismatch 14) and database mutex contention (EDELIVERY-17017, EDELIVERY-16952).
 *
 * @author Ioana Dragusanu
 * @since 5.2.4
 */
public class DomibusOracleTimestampTypeDescriptor extends TimestampTypeDescriptor {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusOracleTimestampTypeDescriptor.class);
    private static final Logger HIBERNATE_LOG = CoreLogging.logger(BasicBinder.class);

    public static final int DEFAULT_TIMESTAMP_SCALE = 9;
    public static final DomibusOracleTimestampTypeDescriptor INSTANCE = new DomibusOracleTimestampTypeDescriptor();

    @Override
    public <X> ValueBinder<X> getBinder(final JavaTypeDescriptor<X> javaTypeDescriptor) {
        ValueBinder<X> delegate = super.getBinder(javaTypeDescriptor);
        return new ValueBinder<X>() {
            @Override
            public void bind(PreparedStatement st, X value, int index, WrapperOptions options) throws SQLException {
                if (value == null) {
                    if (HIBERNATE_LOG.isTraceEnabled()) {
                        HIBERNATE_LOG.trace(String.format("binding parameter [%s] as [%s] - [null]", index, JdbcTypeNameMapper.getTypeName(getSqlType())));
                    }
                    st.setObject(index, null, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
                } else {
                    delegate.bind(st, value, index, options);
                }
            }

            @Override
            public void bind(CallableStatement st, X value, String name, WrapperOptions options) throws SQLException {
                if (value == null) {
                    if (HIBERNATE_LOG.isTraceEnabled()) {
                        HIBERNATE_LOG.trace(String.format("binding parameter [%s] as [%s] - [null]", name, JdbcTypeNameMapper.getTypeName(getSqlType())));
                    }
                    st.setObject(name, null, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
                } else {
                    delegate.bind(st, value, name, options);
                }
            }
        };
    }
}

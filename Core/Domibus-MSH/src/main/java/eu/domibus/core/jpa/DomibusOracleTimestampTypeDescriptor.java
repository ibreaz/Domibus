package eu.domibus.core.jpa;

import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import org.hibernate.type.descriptor.ValueBinder;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.descriptor.jdbc.BasicBinder;
import org.hibernate.type.descriptor.jdbc.TimestampJdbcType;

import java.lang.reflect.Constructor;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.Calendar;

/**
 * Custom {@link TimestampJdbcType} for Oracle that binds timestamp values with a consistent explicit scale (9)
 * for both null and populated timestamps, preserving UTC timezone handling.
 * This prevents the scale 0 &lt;-&gt; 9 alternation on Oracle bind metadata (oacscl) that causes child cursor explosion
 * (Bind mismatch 14) and database mutex contention (EDELIVERY-17017, EDELIVERY-16952).
 *
 * @author Ioana Dragusanu
 * @since 5.2.4
 */
public class DomibusOracleTimestampTypeDescriptor extends TimestampJdbcType {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DomibusOracleTimestampTypeDescriptor.class);

    public static final int DEFAULT_TIMESTAMP_SCALE = 9;
    public static final DomibusOracleTimestampTypeDescriptor INSTANCE = new DomibusOracleTimestampTypeDescriptor();

    static Constructor<?> oracleTimestampConstructor;

    static {
        Constructor<?> ctor = null;
        try {
            Class<?> clazz = Class.forName("oracle.sql.TIMESTAMP");
            ctor = clazz.getConstructor(Timestamp.class, Calendar.class);
        } catch (Throwable t) {
            LOG.warn("Could not initialize oracle.sql.TIMESTAMP constructor", t);
            ctor = null;
        }
        oracleTimestampConstructor = ctor;
    }

    @Override
    public <X> ValueBinder<X> getBinder(final JavaType<X> javaType) {
        return new BasicBinder<>(javaType, this) {
            @Override
            protected void doBindNull(PreparedStatement st, int index, WrapperOptions options) throws SQLException {
                st.setObject(index, null, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
            }

            @Override
            protected void doBindNull(CallableStatement st, String name, WrapperOptions options) throws SQLException {
                st.setObject(name, null, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
            }

            @Override
            protected void doBind(PreparedStatement st, X value, int index, WrapperOptions options) throws SQLException {
                final Timestamp timestamp = javaType.unwrap(value, Timestamp.class, options);
                Calendar calendar = getCalendar(value, options);
                Object targetObject = wrapIfOracleTimestamp(timestamp, calendar);

                if (targetObject != null) {
                    try {
                        st.setObject(index, targetObject, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
                        return;
                    } catch (SQLException e) {
                        LOG.debug("Could not bind oracle.sql.TIMESTAMP via setObject with scale; falling back to setTimestamp", e);
                    }
                }

                if (calendar != null) {
                    st.setTimestamp(index, timestamp, calendar);
                } else {
                    st.setObject(index, timestamp, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
                }
            }

            @Override
            protected void doBind(CallableStatement st, X value, String name, WrapperOptions options) throws SQLException {
                final Timestamp timestamp = javaType.unwrap(value, Timestamp.class, options);
                Calendar calendar = getCalendar(value, options);
                Object targetObject = wrapIfOracleTimestamp(timestamp, calendar);

                if (targetObject != null) {
                    try {
                        st.setObject(name, targetObject, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
                        return;
                    } catch (SQLException e) {
                        LOG.debug("Could not bind oracle.sql.TIMESTAMP via setObject with scale on CallableStatement; falling back to setTimestamp", e);
                    }
                }

                if (calendar != null) {
                    st.setTimestamp(name, timestamp, calendar);
                } else {
                    st.setObject(name, timestamp, Types.TIMESTAMP, DEFAULT_TIMESTAMP_SCALE);
                }
            }
        };
    }

    private static Calendar getCalendar(Object value, WrapperOptions options) {
        if (value instanceof Calendar) {
            return (Calendar) value;
        }
        if (options != null && options.getJdbcTimeZone() != null) {
            return Calendar.getInstance(options.getJdbcTimeZone());
        }
        return null;
    }

    private static Object wrapIfOracleTimestamp(Timestamp timestamp, Calendar calendar) {
        if (oracleTimestampConstructor != null && calendar != null) {
            try {
                return oracleTimestampConstructor.newInstance(timestamp, calendar);
            } catch (Throwable t) {
                LOG.trace("Could not create oracle.sql.TIMESTAMP instance", t);
            }
        }
        return null;
    }
}

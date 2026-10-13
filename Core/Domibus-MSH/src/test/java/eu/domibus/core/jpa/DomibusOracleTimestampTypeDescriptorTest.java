package eu.domibus.core.jpa;

import org.hibernate.type.descriptor.ValueBinder;
import org.hibernate.type.descriptor.ValueExtractor;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JdbcTimestampTypeDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Constructor;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link DomibusOracleTimestampTypeDescriptor}.
 *
 * @author Ioana Dragusanu
 * @since 5.2.4
 */
@ExtendWith(MockitoExtension.class)
public class DomibusOracleTimestampTypeDescriptorTest {

    private final DomibusOracleTimestampTypeDescriptor descriptor = DomibusOracleTimestampTypeDescriptor.INSTANCE;

    @Mock
    private PreparedStatement preparedStatement;

    @Mock
    private CallableStatement callableStatement;

    @Mock
    private WrapperOptions options;

    private ValueBinder<Date> dateBinder;

    @BeforeEach
    public void setUp() {
        dateBinder = descriptor.getBinder(JdbcTimestampTypeDescriptor.INSTANCE);
    }

    @Test
    public void testGetSqlType() {
        Assertions.assertEquals(Types.TIMESTAMP, descriptor.getSqlType());
    }

    @Test
    public void testCanBeRemapped() {
        Assertions.assertTrue(descriptor.canBeRemapped());
    }

    @Test
    public void testGetExtractor() {
        ValueExtractor<Date> extractor = descriptor.getExtractor(JdbcTimestampTypeDescriptor.INSTANCE);
        Assertions.assertNotNull(extractor);
    }

    @Test
    public void testBindPreparedStatementNull() throws SQLException {
        dateBinder.bind(preparedStatement, null, 1, options);

        verify(preparedStatement, times(1)).setObject(1, null, Types.TIMESTAMP, DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE);
        verify(preparedStatement, never()).setNull(anyInt(), anyInt());
    }

    @Test
    public void testBindPreparedStatementNonNullWithoutCalendar() throws SQLException {
        when(options.getJdbcTimeZone()).thenReturn(null);
        Timestamp timestamp = new Timestamp(System.currentTimeMillis());

        dateBinder.bind(preparedStatement, timestamp, 2, options);

        verify(preparedStatement, times(1)).setObject(2, timestamp, Types.TIMESTAMP, DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE);
        verify(preparedStatement, never()).setNull(anyInt(), anyInt());
    }

    @Test
    public void testBindPreparedStatementNonNullWithCalendarFallback() throws SQLException {
        when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
        Timestamp timestamp = new Timestamp(System.currentTimeMillis());

        dateBinder.bind(preparedStatement, timestamp, 2, options);

        verify(preparedStatement, times(1)).setTimestamp(eq(2), eq(timestamp), any(Calendar.class));
        verify(preparedStatement, never()).setNull(anyInt(), anyInt());
    }

    @Test
    public void testBindPreparedStatementNonNullWithOracleConstructor() throws Exception {
        Constructor<?> originalCtor = DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor;
        try {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = DummyOracleTimestamp.class.getConstructor(Timestamp.class, Calendar.class);
            when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
            Timestamp timestamp = new Timestamp(System.currentTimeMillis());

            dateBinder.bind(preparedStatement, timestamp, 2, options);

            ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
            verify(preparedStatement, times(1)).setObject(eq(2), captor.capture(), eq(Types.TIMESTAMP), eq(DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE));
            Assertions.assertTrue(captor.getValue() instanceof DummyOracleTimestamp);
            verify(preparedStatement, never()).setNull(anyInt(), anyInt());
        } finally {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = originalCtor;
        }
    }

    @Test
    public void testBindPreparedStatementNonNullFallbackWhenSetObjectThrows() throws Exception {
        Constructor<?> originalCtor = DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor;
        try {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = DummyOracleTimestamp.class.getConstructor(Timestamp.class, Calendar.class);
            when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
            Timestamp timestamp = new Timestamp(System.currentTimeMillis());
            doThrow(new SQLException("setObject not supported")).when(preparedStatement)
                    .setObject(eq(2), any(), eq(Types.TIMESTAMP), eq(DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE));

            dateBinder.bind(preparedStatement, timestamp, 2, options);

            verify(preparedStatement, times(1)).setTimestamp(eq(2), eq(timestamp), any(Calendar.class));
        } finally {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = originalCtor;
        }
    }

    @Test
    public void testBindPreparedStatementNonNullDate() throws SQLException {
        when(options.getJdbcTimeZone()).thenReturn(null);
        Date date = new Date();

        dateBinder.bind(preparedStatement, date, 3, options);

        verify(preparedStatement, times(1)).setObject(eq(3), any(Timestamp.class), eq(Types.TIMESTAMP), eq(DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE));
        verify(preparedStatement, never()).setNull(anyInt(), anyInt());
    }

    @Test
    public void testBindCallableStatementNull() throws SQLException {
        dateBinder.bind(callableStatement, null, "param1", options);

        verify(callableStatement, times(1)).setObject("param1", null, Types.TIMESTAMP, DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE);
        verify(callableStatement, never()).setNull(anyString(), anyInt());
    }

    @Test
    public void testBindCallableStatementNonNullWithoutCalendar() throws SQLException {
        when(options.getJdbcTimeZone()).thenReturn(null);
        Timestamp timestamp = new Timestamp(System.currentTimeMillis());

        dateBinder.bind(callableStatement, timestamp, "param2", options);

        verify(callableStatement, times(1)).setObject("param2", timestamp, Types.TIMESTAMP, DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE);
        verify(callableStatement, never()).setNull(anyString(), anyInt());
    }

    @Test
    public void testBindCallableStatementNonNullWithCalendarFallback() throws SQLException {
        when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
        Timestamp timestamp = new Timestamp(System.currentTimeMillis());

        dateBinder.bind(callableStatement, timestamp, "param2", options);

        verify(callableStatement, times(1)).setTimestamp(eq("param2"), eq(timestamp), any(Calendar.class));
        verify(callableStatement, never()).setNull(anyString(), anyInt());
    }

    @Test
    public void testBindCallableStatementNonNullWithOracleConstructor() throws Exception {
        Constructor<?> originalCtor = DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor;
        try {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = DummyOracleTimestamp.class.getConstructor(Timestamp.class, Calendar.class);
            when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
            Timestamp timestamp = new Timestamp(System.currentTimeMillis());

            dateBinder.bind(callableStatement, timestamp, "param2", options);

            ArgumentCaptor<Object> captor = ArgumentCaptor.forClass(Object.class);
            verify(callableStatement, times(1)).setObject(eq("param2"), captor.capture(), eq(Types.TIMESTAMP), eq(DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE));
            Assertions.assertTrue(captor.getValue() instanceof DummyOracleTimestamp);
            verify(callableStatement, never()).setNull(anyString(), anyInt());
        } finally {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = originalCtor;
        }
    }

    @Test
    public void testBindCallableStatementNonNullFallbackWhenSetObjectThrows() throws Exception {
        Constructor<?> originalCtor = DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor;
        try {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = DummyOracleTimestamp.class.getConstructor(Timestamp.class, Calendar.class);
            when(options.getJdbcTimeZone()).thenReturn(TimeZone.getTimeZone("UTC"));
            Timestamp timestamp = new Timestamp(System.currentTimeMillis());
            doThrow(new SQLException("setObject not supported")).when(callableStatement)
                    .setObject(eq("param2"), any(), eq(Types.TIMESTAMP), eq(DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE));

            dateBinder.bind(callableStatement, timestamp, "param2", options);

            verify(callableStatement, times(1)).setTimestamp(eq("param2"), eq(timestamp), any(Calendar.class));
        } finally {
            DomibusOracleTimestampTypeDescriptor.oracleTimestampConstructor = originalCtor;
        }
    }

    public static class DummyOracleTimestamp {
        public DummyOracleTimestamp(Timestamp timestamp, Calendar calendar) {}
    }
}

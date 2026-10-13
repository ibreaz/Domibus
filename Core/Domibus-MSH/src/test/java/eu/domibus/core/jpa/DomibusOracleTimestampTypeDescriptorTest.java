package eu.domibus.core.jpa;

import org.hibernate.type.descriptor.ValueBinder;
import org.hibernate.type.descriptor.ValueExtractor;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JdbcTimestampTypeDescriptor;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.Date;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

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
    public void testBindPreparedStatementNonNullTimestamp() throws SQLException {
        Timestamp timestamp = new Timestamp(System.currentTimeMillis());

        dateBinder.bind(preparedStatement, timestamp, 2, options);

        verify(preparedStatement, times(1)).setTimestamp(2, timestamp);
        verify(preparedStatement, never()).setObject(anyInt(), any(), anyInt(), anyInt());
        verify(preparedStatement, never()).setNull(anyInt(), anyInt());
    }

    @Test
    public void testBindPreparedStatementNonNullDate() throws SQLException {
        Date date = new Date();

        dateBinder.bind(preparedStatement, date, 3, options);

        verify(preparedStatement, times(1)).setTimestamp(eq(3), any(Timestamp.class));
        verify(preparedStatement, never()).setObject(anyInt(), any(), anyInt(), anyInt());
        verify(preparedStatement, never()).setNull(anyInt(), anyInt());
    }

    @Test
    public void testBindCallableStatementNull() throws SQLException {
        dateBinder.bind(callableStatement, null, "param1", options);

        verify(callableStatement, times(1)).setObject("param1", null, Types.TIMESTAMP, DomibusOracleTimestampTypeDescriptor.DEFAULT_TIMESTAMP_SCALE);
        verify(callableStatement, never()).setNull(anyString(), anyInt());
    }

    @Test
    public void testBindCallableStatementNonNullTimestamp() throws SQLException {
        Timestamp timestamp = new Timestamp(System.currentTimeMillis());

        dateBinder.bind(callableStatement, timestamp, "param2", options);

        verify(callableStatement, times(1)).setTimestamp("param2", timestamp);
        verify(callableStatement, never()).setObject(anyString(), any(), anyInt(), anyInt());
        verify(callableStatement, never()).setNull(anyString(), anyInt());
    }
}

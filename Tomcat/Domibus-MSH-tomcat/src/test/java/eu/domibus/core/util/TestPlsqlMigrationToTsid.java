package eu.domibus.core.util;

import io.hypersistence.tsid.TSID;
import mockit.integration.junit5.JMockitExtension;
import org.apache.commons.lang3.math.NumberUtils;
import org.hibernate.HibernateException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Tests the Plsql migration from the primary keys generated in 5.1 to the new Tsid generator
 * Set the connection constants before running
 * @author G. Maier
 * @since 5.2
 */

@ExtendWith(JMockitExtension.class)
@Disabled(value = "The tests should run on a physical database")
public class TestPlsqlMigrationToTsid {

    //    CONNECTION CONSTANTS:

    private static String URL = "your-jdbc-url-of-domibus-schema";
    private static String USERNAME = "your-domibus-username";
    private static String PASSWORD = "your-password";

    private static long customEpoch = Instant.parse("2020-01-01T00:00:00.000Z").toEpochMilli();
    static final int RANDOM_BITS = 22;
    static final long oneHourMillis = 3600000;

    @org.junit.jupiter.api.Test
    public void test() {
        Clock clock = Clock.system(ZoneId.systemDefault());
        long time = clock.millis();
        long timePart1 = getTimePart(time);
        long timePart2 = getTimePart(time+oneHourMillis);
        long timePart3 = getTimePart(time+oneHourMillis*2);
        System.out.println("t1="+timePart1);
        System.out.println(timePart3 - timePart2);
        System.out.println(timePart2 - timePart1);
        System.out.println((timePart3 - timePart1)/2f);

        TSID.Factory tsidFactory = TSID.Factory.builder()
                .withRandomFunction(TSID.Factory.THREAD_LOCAL_RANDOM_FUNCTION)
                .build();
        final TSID tsid = tsidFactory.generate();
        System.out.println("t2="+ tsid.toLong());

        System.out.println(new Date(TSID.from(478308).getUnixMilliseconds()));
        System.out.println(new Date(tsid.getUnixMilliseconds()));
    }

    private static long getTimePart(long time) {
        time = time - customEpoch;
        return time << RANDOM_BITS;
    }

    @org.junit.jupiter.api.Test
    public void testStoreProcedureTsidGenerator(){
        System.out.println("Connecting database ...");

        try (Connection con = DriverManager.getConnection(URL, USERNAME, PASSWORD)) {
            System.out.println("Database connected!");
            testUUID_TO_DATETIME(con);
//            testDATETIME_TO_TSID(con); FIXME
//            todo: test UUID_TO_TSID: uuid datetime = tsid datetime etc
            testUUID_TO_TSID(con);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot connect the database!", e);
        }
    }

    private void testUUID_TO_TSID(Connection con) {
        Arrays.asList(19700101, 197001010000000001L, 1, 2)
                .forEach( specialId -> {
                    long actualTsid = -1;
                    try (CallableStatement cStmt = con.prepareCall("{? = call UUID_TO_TSID(?)}")) {
                        cStmt.registerOutParameter(1, Types.BIGINT);
                        cStmt.setLong(2, specialId.longValue());
                        cStmt.execute();
                        actualTsid = cStmt.getLong(1);
                    } catch (SQLException e) {
                        throw new RuntimeException(e);
                    }
                    Assertions.assertEquals(specialId.longValue(), actualTsid, "Special ids should not be converted");
                });
    }

    private void testDATETIME_TO_TSID(Connection con) throws SQLException {
        TSID.Factory tsidFactory = TSID.Factory.builder()
                .withRandomFunction(TSID.Factory.THREAD_LOCAL_RANDOM_FUNCTION)
                .build();
        final TSID tsid = tsidFactory.generate();

        long actualTsid = -1;
        Timestamp timestamp = Timestamp.from(tsid.getInstant());
        try(CallableStatement cStmt = con.prepareCall("{? = call DATETIME_TO_TSID(?)}")) {
            cStmt.registerOutParameter(1, Types.BIGINT);
            cStmt.setTimestamp(2, timestamp);
            cStmt.execute();
            actualTsid = cStmt.getLong(1);
        }
        Assertions.assertEquals(new Date(new TsidUtilImpl().getDateFromTsid(tsid.toLong())), new Date(new TsidUtilImpl().getDateFromTsid(actualTsid)), "test DATETIME_TO_TSID failed: datetime=" + timestamp);
    }

    private void testUUID_TO_DATETIME(Connection con) throws SQLException {
        try(CallableStatement cStmt = con.prepareCall("{? = call UUID_TO_DATETIME(?)}")) {
            cStmt.registerOutParameter(1, Types.TIMESTAMP);
            cStmt.setLong(2, OldUuidGenerator.generateDomibus("24073014"));
            cStmt.execute();
            Timestamp timestamp = cStmt.getTimestamp(1);
            LocalDateTime dateTime = timestamp.toLocalDateTime();
            Assertions.assertEquals(2024, dateTime.getYear());
            Assertions.assertEquals(Month.JULY, dateTime.getMonth());
            Assertions.assertEquals(30, dateTime.getDayOfMonth());
            Assertions.assertEquals(14, dateTime.getHour());
        }
    }
}

class OldUuidGenerator {
    static String DATETIME_FORMAT_DEFAULT = "yyMMddHH";
    long MAX_DATETIME_NUMBER = 99999999L;

    String MAX = "9999999999";
    long MAX_INCREMENT_NUMBER = 9999999999L;

    static String MIN = "0000000000";

    public static DateTimeFormatter dtf = DateTimeFormatter.ofPattern(DATETIME_FORMAT_DEFAULT, Locale.ENGLISH);

    static ZoneId zoneId = ZoneId.of("UTC");

    /**
     * @param seqStr format yyMMddHH
     * @return
     * @throws HibernateException
     */
    public static long generateDomibus(String seqStr) throws HibernateException {
        String paddedSequence = MIN + generate();
        // add 10 right digits to the date
        seqStr += paddedSequence.substring(paddedSequence.length() - MIN.length());
        return NumberUtils.toLong(seqStr);
    }

    static long lastId = 0;
    private static long generate() {
        return lastId++;
    }

    private static LocalDateTime getCurrentDate() {
        return LocalDateTime.now(zoneId);
    }

    public static void main(String[] args) {
        for (int i = 0; i < 10; i++) {
            System.out.println(generateDomibus("24070"+i));
        }
    }
}
package eu.domibus.plugin.ws.jaxb;


import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;

/**
 * @author Sebastian-Ion TINCU
 */

public class DateTimeAdapterTest {
    private final DateTimeAdapter dateTimeAdapter = new DateTimeAdapter();

    @Test
    public void testUnmarshall_returnsNullDateTimeForNullInputString() {
        // GIVEN
        String input = null;

        // WHEN
        LocalDateTime result = dateTimeAdapter.unmarshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when unmarshalling a null input string");
    }

    @Test
    public void testUnmarshall_returnsParsedDateTimeForNonNullInputString() {
        // GIVEN
        String input = "2019-04-17T09:34:36";
        LocalDateTime expectedDateTime = LocalDateTime.parse(input);

        // WHEN
        LocalDateTime result = dateTimeAdapter.unmarshal(input);

        // THEN
        Assertions.assertEquals(expectedDateTime, result, "Should have returned the parsed date time when unmarshalling a non-null input string");
    }

    @Test
    public void testMarshal_returnsNullFormattedDateTimeForNullInputDateTime() {
        // GIVEN
        LocalDateTime input = null;

        // WHEN
        String result = dateTimeAdapter.marshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when marshalling a null input date time");
    }

    @Test
    public void testMarshall_returnsFormattedDateTimeForNonNullInputDateTime() {
        // GIVEN
        LocalDateTime inputDate = LocalDateTime.of(2019, 4, 17, 9, 34, 36);
        String formattedDateTime = "2019-04-17T09:34:36";

        // WHEN
        String result = dateTimeAdapter.marshal(inputDate);

        // THEN
        Assertions.assertEquals(formattedDateTime, result, "Should have returned the formatted date time when marshalling a non-null input date time");
    }
}


package eu.domibus.plugin.ws.jaxb;


import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * @author Sebastian-Ion TINCU
 */

public class DateAdapterTest {
    private final DateAdapter dateAdapter = new DateAdapter();

    @Test
    public void testUnmarshall_returnsNullDateForNullInputString() throws Exception {
        // GIVEN
        String input = null;

        // WHEN
        LocalDate result = dateAdapter.unmarshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when unmarshalling a null input string");
    }


    @Test
    public void testUnmarshall_returnsParsedDateForNonNullInputString() throws Exception {
        // GIVEN
        String input = "2019-04-17";
        LocalDate expectedDate = LocalDate.parse(input);

        // WHEN
        LocalDate result = dateAdapter.unmarshal(input);

        // THEN
        Assertions.assertEquals(expectedDate, result, "Should have returned the parsed date when unmarshalling a non-null input string");
    }


    @Test
    public void testMarshal_returnsNullFormattedDateForNullInputDate() throws Exception {
        // GIVEN
        LocalDate input = null;

        // WHEN
        String result = dateAdapter.marshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when marshalling a null input date");
    }



    @Test
    public void testMarshall_returnsFormattedDateForNonNullInputDate() throws Exception {
        // GIVEN
        LocalDate inputDate = LocalDate.of(2019, 4, 17);
        String formattedDate = "2019-04-17";

        // WHEN
        String result = dateAdapter.marshal(inputDate);

        // THEN
        Assertions.assertEquals(formattedDate, result, "Should have returned the formatted date when marshalling a non-null input date");
    }
}

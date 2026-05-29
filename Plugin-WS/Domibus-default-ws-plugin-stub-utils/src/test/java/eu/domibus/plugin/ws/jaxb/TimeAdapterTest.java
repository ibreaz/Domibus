package eu.domibus.plugin.ws.jaxb;


import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import java.time.LocalTime;

/**
 * @author Sebastian-Ion TINCU
 */

public class TimeAdapterTest {
    private final TimeAdapter timeAdapter = new TimeAdapter();

    @Test
    public void testUnmarshall_returnsNullTimeForNullInputString() throws Exception {
        // GIVEN
        String input = null;
        // WHEN
        LocalTime result = timeAdapter.unmarshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when unmarshalling a null input string");
    }


    @Test
    public void testUnmarshall_returnsParsedTimeForNonNullInputString() throws Exception {
        // GIVEN
        String input = "09:34:36";
        LocalTime expectedTime = LocalTime.parse(input);

        // WHEN
        LocalTime result = timeAdapter.unmarshal(input);

        // THEN
        Assertions.assertEquals(expectedTime, result, "Should have returned the parsed time when unmarshalling a non-null input string");
    }


    @Test
    public void testMarshal_returnsNullFormattedTimeForNullInputTime() {
        // GIVEN
        LocalTime input = null;

        // WHEN
        String result = timeAdapter.marshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when marshalling a null input time");
    }



    @Test
    public void testMarshall_returnsFormattedTimeForNonNullInputTime() {
        // GIVEN
        LocalTime input = LocalTime.of(9, 34, 36);
        String formattedTime = "09:34:36";

        // WHEN
        String result = timeAdapter.marshal(input);

        // THEN
        Assertions.assertEquals(formattedTime, result, "Should have returned the formatted time when marshalling a non-null input time");
    }
}

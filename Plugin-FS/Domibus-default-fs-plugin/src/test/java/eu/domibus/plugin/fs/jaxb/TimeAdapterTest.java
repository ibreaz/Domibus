package eu.domibus.plugin.fs.jaxb;

import eu.domibus.plugin.convert.StringToTemporalAccessorConverter;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import static org.mockito.Mockito.when;

/**
 * @author Soumya Chandran
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class TimeAdapterTest {

    @Mock
    private StringToTemporalAccessorConverter converter;

    @InjectMocks
    private TimeAdapter timeAdapter;

    @BeforeEach
    public void setup() throws IllegalAccessException {
        FieldUtils.writeField(timeAdapter, "converter", converter, true);
    }

    @Test
    public void testUnmarshall_returnsNullTimeForNullInputString() throws Exception {
        // GIVEN
        String input = null;
        when(converter.convert(input)).thenReturn(null);

        // WHEN
        LocalTime result = timeAdapter.unmarshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when unmarshalling a null input string");
    }

    @Test
    public void testUnmarshall_returnsParsedTimeForNonNullInputString(@Mock LocalTime parsedTime) throws Exception {
        // GIVEN
        String input = "09:34:36";
        when(converter.convert(input)).thenReturn(parsedTime);

        // WHEN
        LocalTime result = timeAdapter.unmarshal(input);

        // THEN
        Assertions.assertSame(parsedTime, result, "Should have returned the parsed time when unmarshalling a non-null input string");
    }

    @Test
    public void testMarshal_returnsNullFormattedTimeForNullInputTime() throws Exception {
        // GIVEN
        LocalTime input = null;

        // WHEN
        String result = timeAdapter.marshal(input);

        // THEN
        Assertions.assertNull(result, "Should have returned null when marshalling a null input time");
    }


    @Test
    public void testMarshall_returnsFormattedTimeForNonNullInputTime(@Mock LocalTime input) throws Exception {
        // GIVEN
        String formattedTime = "09:34:36";
        when(input.format(DateTimeFormatter.ISO_TIME)).thenReturn(formattedTime);

        // WHEN
        String result = timeAdapter.marshal(input);

        // THEN
        Assertions.assertEquals(formattedTime, result, "Should have returned the formatted time when marshalling a non-null input time");
    }
}

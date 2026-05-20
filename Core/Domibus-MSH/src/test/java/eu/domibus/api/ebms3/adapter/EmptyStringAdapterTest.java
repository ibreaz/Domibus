package eu.domibus.api.ebms3.adapter;

import eu.domibus.api.ebms3.adapter.EmptyStringAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class EmptyStringAdapterTest {

    @InjectMocks
    EmptyStringAdapter emptyStringAdapter;

    @Test
    public void testUnmarshalling() {
        String emptyString = "";
        String spaceString = " ";
        String spacesString = "  ";
        String notTrimmedString = " test\ntest\ttest ";
        String trimmedString = "test test test";

        assertEquals(null, emptyStringAdapter.unmarshal(null));
        assertEquals(" ", emptyStringAdapter.unmarshal(emptyString));
        assertEquals(" ", emptyStringAdapter.unmarshal(spaceString));
        assertEquals(" ", emptyStringAdapter.unmarshal(spacesString));
        assertEquals(trimmedString, emptyStringAdapter.unmarshal(notTrimmedString));
    }

    @Test
    public void testMarshalling() {
        String emptyString = "";
        String spaceString = " ";

        assertEquals(null, emptyStringAdapter.marshal(null));
        assertEquals("", emptyStringAdapter.marshal(emptyString));
        assertEquals("", emptyStringAdapter.marshal(spaceString));
    }

}

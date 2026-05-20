package eu.domibus.core.csv.serializer;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

import static eu.domibus.core.csv.serializer.CsvSerializer.LIST_DELIMITER;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class CsvSerializerListTest {

    @InjectMocks
    CsvSerializerList cvsSerializerList;

    @Test
    public void canHandle() {
        Assertions.assertFalse(cvsSerializerList.canHandle(new HashMap<>()));
        Assertions.assertTrue(cvsSerializerList.canHandle(new ArrayList<>()));
    }

    @Test
    public void serialize() {
        Assertions.assertEquals(cvsSerializerList.serialize(new ArrayList<>()), "");
        Assertions.assertEquals(cvsSerializerList.serialize(Arrays.asList("1", "2")), "1" + LIST_DELIMITER +  "2");
    }
}

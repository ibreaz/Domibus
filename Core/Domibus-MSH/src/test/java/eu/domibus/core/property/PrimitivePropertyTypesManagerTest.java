package eu.domibus.core.property;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;


@ExtendWith(MockitoExtension.class)
@Disabled("EDELIVERY-6896")
public class PrimitivePropertyTypesManagerTest {

    @Mock
    Properties domibusDefaultProperties;

    @InjectMocks
    PrimitivePropertyTypesManager primitivePropertyTypesManager;

    private final String propertyName = "domibus.property.name";

    @Test
    public void getIntInternal_number() {
        String customValue = "100";
        Integer res = primitivePropertyTypesManager.getIntegerValue(propertyName, customValue);
        assertEquals(Integer.valueOf(customValue), res);
    }

    @Test
    public void getIntInternal_null_and_not_number() {
        Integer defaultVal = 23;
        PrimitivePropertyTypesManager spy = Mockito.spy(primitivePropertyTypesManager);
        Mockito.doReturn(defaultVal).when(spy).getDefaultIntegerValue(propertyName);

        Integer res1 = spy.getIntegerValue(propertyName, null);
        Integer res2 = spy.getIntegerValue(propertyName, "aaaa");

        Mockito.verify(spy, Mockito.times(2)).getDefaultIntegerValue(propertyName);
        assertEquals(defaultVal, res1);
        assertEquals(defaultVal, res2);
    }

    @Test
    public void getLongInternal_number() {
        String customValue = "100";
        Long res = primitivePropertyTypesManager.getLongValue(propertyName, customValue);
        assertEquals(Long.valueOf(customValue), res);
    }

    @Test
    public void getLongInternal_null_and_not_number() {
        Long defaultVal = 23L;
        PrimitivePropertyTypesManager spy = Mockito.spy(primitivePropertyTypesManager);
        Mockito.doReturn(defaultVal).when(spy).getDefaultLongValue(propertyName);

        Long res1 = spy.getLongValue(propertyName, null);
        Long res2 = spy.getLongValue(propertyName, "aaaa");

        Mockito.verify(spy, Mockito.times(2)).getDefaultLongValue(propertyName);
        assertEquals(defaultVal, res1);
        assertEquals(defaultVal, res2);
    }

    @Test
    public void getBooleanInternal_ok() {
        String customValue = "true";
        Boolean res = primitivePropertyTypesManager.getBooleanValue(propertyName, customValue);
        assertEquals(Boolean.valueOf(customValue), res);
    }

    @Test
    public void getLongInternal_null_and_not_ok() {
        Boolean defaultVal = false;
        PrimitivePropertyTypesManager spy = Mockito.spy(primitivePropertyTypesManager);
        Mockito.doReturn(defaultVal).when(spy).getDefaultBooleanValue(propertyName);

        Boolean res1 = spy.getBooleanValue(propertyName, null);
        Boolean res2 = spy.getBooleanValue(propertyName, "aaaa");

        Mockito.verify(spy, Mockito.times(2)).getDefaultBooleanValue(propertyName);
        assertEquals(defaultVal, res1);
        assertEquals(defaultVal, res2);
    }
}

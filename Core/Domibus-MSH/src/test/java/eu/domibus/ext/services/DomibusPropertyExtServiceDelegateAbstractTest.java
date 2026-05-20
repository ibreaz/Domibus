package eu.domibus.ext.services;

import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusPropertyExtServiceDelegateAbstractTest {

    public static final String KEY_1 = "key1";
    public static final String KEY_2 = "key2";
    @InjectMocks
    protected DomibusPropertyExtServiceDelegateAbstract domibusPropertyExtServiceDelegateAbstract;

    @Mock
    protected DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    protected DomainExtService domainExtService;

    @Mock
    protected DomibusConfigurationExtService domibusConfigurationExtService;

    Map<String, DomibusPropertyMetadataDTO> props = Stream.of(new String[][]{
            {KEY_1, "value1"},
            {KEY_2, "value2"},
    }).collect(Collectors.collectingAndThen(
            Collectors.toMap(data -> data[0], data -> new DomibusPropertyMetadataDTO(data[1])),
            Collections::<String, DomibusPropertyMetadataDTO>unmodifiableMap));
    ;


    @Test
    public void getKnownPropertyValue_global() {
        String propValue = "propValue";
        props.get(KEY_1).setStoredGlobally(true);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);
        when(domibusPropertyExtService.getProperty(KEY_1)).thenReturn(propValue);

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownPropertyValue_local() {
        String propValue = "propValue";
        props.get(KEY_1).setStoredGlobally(false);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);
        when(domibusPropertyExtServiceDelegateAbstract.onGetLocalPropertyValue(KEY_1)).thenReturn(propValue);

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownIntegerPropertyValue_global() {
        Integer propValue = 1;
        props.get(KEY_1).setStoredGlobally(true);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);
        when(domibusPropertyExtService.getIntegerProperty(KEY_1)).thenReturn(propValue);

        Integer result = domibusPropertyExtServiceDelegateAbstract.getKnownIntegerPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownIntegerPropertyValue_local() {
        Integer propValue = 1;
        props.get(KEY_1).setStoredGlobally(false);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);
        when(domibusPropertyExtServiceDelegateAbstract.onGetLocalIntegerPropertyValue(eq(KEY_1), any(DomibusPropertyMetadataDTO.class))).thenReturn(propValue);

        Integer result = domibusPropertyExtServiceDelegateAbstract.getKnownIntegerPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownBooleanPropertyValue_local() {
        boolean propValue = true;

        props.get(KEY_1).setStoredGlobally(false);

        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);

        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);

        when(domibusPropertyExtServiceDelegateAbstract.onGetLocalBooleanPropertyValue(eq(KEY_1), any(DomibusPropertyMetadataDTO.class))).thenReturn(propValue);

        boolean result = domibusPropertyExtServiceDelegateAbstract.getKnownBooleanPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownBooleanPropertyValue_global() {
        boolean propValue = true;
        props.get(KEY_1).setStoredGlobally(propValue);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);
        when(domibusPropertyExtService.getBooleanProperty(KEY_1)).thenReturn(propValue);

        boolean result = domibusPropertyExtServiceDelegateAbstract.getKnownBooleanPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void setKnownPropertyValue_global(@Mock DomainDTO domain) {
        String propertyValue = "propValue";
        String domainCode = "domainCode";
        String propertyName = "propertyName";
        boolean broadcast = true;

        props.get(KEY_1).setStoredGlobally(true);

        when(domibusPropertyExtService.getProperty(domain, KEY_1)).thenReturn("different");

        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);

        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);

        when(domainExtService.getDomain(domainCode)).thenReturn(domain);

        domibusPropertyExtServiceDelegateAbstract.setKnownPropertyValue(domainCode, KEY_1, propertyValue, broadcast);
        verify(domibusPropertyExtService).setProperty(domain, KEY_1, propertyValue, broadcast);
        verify(domibusPropertyExtService).setProperty(domain, KEY_1, propertyValue, broadcast);
    }

    @Test
    public void setKnownPropertyValue2_global() {
        String propertyValue = "propValue";
        String propertyName = "propertyName";
        props.get(KEY_1).setStoredGlobally(true);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);

        domibusPropertyExtServiceDelegateAbstract.setKnownPropertyValue(KEY_1, propertyValue);
        verify(domibusPropertyExtService).setProperty(KEY_1, propertyValue);
    }

    @Test
    public void setKnownPropertyValue2_local() {
        String propertyValue = "propValue";
        String propertyName = "propertyName";
        props.get(KEY_1).setStoredGlobally(false);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);

        domibusPropertyExtServiceDelegateAbstract.setKnownPropertyValue(KEY_1, propertyValue);
        verify(domibusPropertyExtServiceDelegateAbstract).onSetLocalPropertyValue(KEY_1, propertyValue);
        verify(domibusPropertyExtService, never()).setProperty(KEY_1, propertyValue);
    }

    @Test
    public void getKnownPropertyValue_domain_global(@Mock DomainDTO domain) {
        String propValue = "propValue";
        String domainCode = "domainCode";
        props.get(KEY_1).setStoredGlobally(true);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);
        when(domainExtService.getDomain(domainCode)).thenReturn(domain);
        when(domibusPropertyExtService.getProperty(domain, KEY_1)).thenReturn(propValue);

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(domainCode, KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownPropertyValue_domain_local() {
        String propValue = "propValue";
        String domainCode = "domainCode";
        props.get(KEY_1).setStoredGlobally(false);
        when(domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(KEY_1)).thenReturn(true);
        when(domibusPropertyExtServiceDelegateAbstract.getKnownProperties()).thenReturn(props);
        when(domibusPropertyExtServiceDelegateAbstract.onGetLocalPropertyValue(domainCode, KEY_1)).thenReturn(propValue);

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(domainCode, KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void onGetLocalPropertyValue_domain() {
        String result = domibusPropertyExtServiceDelegateAbstract.onGetLocalPropertyValue("domain", "property");
        assertNull(result);
    }

    @Test
    public void onGetLocalIntegerPropertyValue(@Mock DomibusPropertyMetadataDTO propMeta) {
        String property = "";
        Integer integer = domibusPropertyExtServiceDelegateAbstract.onGetLocalIntegerPropertyValue(property, propMeta);
        assertEquals(Integer.valueOf(0), integer);
    }

    @Test
    public void onGetLocalBooleanPropertyValue(@Mock DomibusPropertyMetadataDTO propMeta) {
        String property = "";
        Boolean b = domibusPropertyExtServiceDelegateAbstract.onGetLocalBooleanPropertyValue(property, propMeta);
        assertNull(b);
    }

    @Test
    public void onGetLocalPropertyValue() {
        String result = domibusPropertyExtServiceDelegateAbstract.onGetLocalPropertyValue("property");
        assertNull(result);
    }

}

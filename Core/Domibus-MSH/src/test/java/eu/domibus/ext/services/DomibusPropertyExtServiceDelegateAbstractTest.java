package eu.domibus.ext.services;

import eu.domibus.ext.domain.DomainDTO;
import eu.domibus.ext.domain.DomibusPropertyMetadataDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

@SuppressWarnings("ResultOfMethodCallIgnored")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusPropertyExtServiceDelegateAbstractTest {

    public static final String KEY_1 = "key1";
    public static final String KEY_2 = "key2";
    public static final String DYNAMIC_TEMPLATE = "wsplugin.push.rules.[ruleName].endpoint";
    public static final String DYNAMIC_PROPERTY = "wsplugin.push.rules.all.endpoint";
    @InjectMocks
    protected DomibusPropertyExtServiceDelegateAbstractTestingImpl domibusPropertyExtServiceDelegateAbstract = new DomibusPropertyExtServiceDelegateAbstractTestingImpl();

    @Mock
    protected DomibusPropertyExtService domibusPropertyExtService;

    @Mock
    protected DomainExtService domainExtService;

    @Mock
    protected DomibusConfigurationExtService domibusConfigurationExtService;

    @Spy
    protected ComposablePropertyMetadataResolver composablePropertyMetadataResolver = new ComposablePropertyMetadataResolver();

    Map<String, DomibusPropertyMetadataDTO> props;

    @BeforeEach
    void setUp() {
        props = new HashMap<>();
        props.put(KEY_1, new DomibusPropertyMetadataDTO("value1"));
        props.put(KEY_2, new DomibusPropertyMetadataDTO("value2"));
        domibusPropertyExtServiceDelegateAbstract.setKnownProperties(props);
        domibusPropertyExtServiceDelegateAbstract.resetLocalState();
    }


    @Test
    public void getKnownPropertyValue_global() {
        String propValue = "propValue";
        props.get(KEY_1).setStoredGlobally(true);
        when(domibusPropertyExtService.getProperty(KEY_1)).thenReturn(propValue);

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownPropertyValue_local() {
        String propValue = "propValue";
        props.get(KEY_1).setStoredGlobally(false);
        domibusPropertyExtServiceDelegateAbstract.localPropertyValue = propValue;

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownIntegerPropertyValue_global() {
        Integer propValue = 1;
        props.get(KEY_1).setStoredGlobally(true);
        when(domibusPropertyExtService.getIntegerProperty(KEY_1)).thenReturn(propValue);

        Integer result = domibusPropertyExtServiceDelegateAbstract.getKnownIntegerPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownIntegerPropertyValue_local() {
        Integer propValue = 1;
        props.get(KEY_1).setStoredGlobally(false);
        domibusPropertyExtServiceDelegateAbstract.localIntegerPropertyValue = propValue;

        Integer result = domibusPropertyExtServiceDelegateAbstract.getKnownIntegerPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownBooleanPropertyValue_local() {
        boolean propValue = true;

        props.get(KEY_1).setStoredGlobally(false);
        domibusPropertyExtServiceDelegateAbstract.localBooleanPropertyValue = propValue;

        boolean result = domibusPropertyExtServiceDelegateAbstract.getKnownBooleanPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownBooleanPropertyValue_global() {
        boolean propValue = true;
        props.get(KEY_1).setStoredGlobally(propValue);
        when(domibusPropertyExtService.getBooleanProperty(KEY_1)).thenReturn(propValue);

        boolean result = domibusPropertyExtServiceDelegateAbstract.getKnownBooleanPropertyValue(KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void setKnownPropertyValue_global(@Mock DomainDTO domain) {
        String propertyValue = "propValue";
        String domainCode = "domainCode";
        boolean broadcast = true;

        props.get(KEY_1).setStoredGlobally(true);

        when(domibusPropertyExtService.getProperty(domain, KEY_1)).thenReturn("different");

        when(domainExtService.getDomain(domainCode)).thenReturn(domain);

        domibusPropertyExtServiceDelegateAbstract.setKnownPropertyValue(domainCode, KEY_1, propertyValue, broadcast);
        verify(domibusPropertyExtService).setProperty(domain, KEY_1, propertyValue, broadcast);
    }

    @Test
    public void setKnownPropertyValue2_global() {
        String propertyValue = "propValue";
        props.get(KEY_1).setStoredGlobally(true);
        when(domibusPropertyExtService.getProperty(KEY_1)).thenReturn("different");

        domibusPropertyExtServiceDelegateAbstract.setKnownPropertyValue(KEY_1, propertyValue);
        verify(domibusPropertyExtService).setProperty(KEY_1, propertyValue);
    }

    @Test
    public void setKnownPropertyValue2_local() {
        String propertyValue = "propValue";
        props.get(KEY_1).setStoredGlobally(false);

        domibusPropertyExtServiceDelegateAbstract.setKnownPropertyValue(KEY_1, propertyValue);
        assertEquals(KEY_1, domibusPropertyExtServiceDelegateAbstract.lastLocalPropertyName);
        assertEquals(propertyValue, domibusPropertyExtServiceDelegateAbstract.lastLocalPropertyValue);
        verify(domibusPropertyExtService, never()).setProperty(KEY_1, propertyValue);
    }

    @Test
    public void getKnownPropertyValue_domain_global(@Mock DomainDTO domain) {
        String propValue = "propValue";
        String domainCode = "domainCode";
        props.get(KEY_1).setStoredGlobally(true);
        when(domainExtService.getDomain(domainCode)).thenReturn(domain);
        when(domibusPropertyExtService.getProperty(domain, KEY_1)).thenReturn(propValue);

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(domainCode, KEY_1);

        assertEquals(propValue, result);
    }

    @Test
    public void getKnownPropertyValue_domain_local(@Mock DomainDTO domain) {
        String propValue = "propValue";
        String domainCode = "domainCode";
        props.get(KEY_1).setStoredGlobally(false);
        domibusPropertyExtServiceDelegateAbstract.localDomainPropertyValue = propValue;
        when(domainExtService.getDomain(domainCode)).thenReturn(domain);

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

    @Test
    public void hasKnownProperty_dynamicTemplateMatch() {
        props.put(DYNAMIC_TEMPLATE, new DomibusPropertyMetadataDTO(DYNAMIC_TEMPLATE));

        boolean result = domibusPropertyExtServiceDelegateAbstract.hasKnownProperty(DYNAMIC_PROPERTY);

        assertEquals(true, result);
    }

    @Test
    public void getKnownPropertyValue_dynamicTemplateMatch_global() {
        String propValue = "http://localhost:8080/backend";
        DomibusPropertyMetadataDTO dynamicMetadata = new DomibusPropertyMetadataDTO(DYNAMIC_TEMPLATE);
        dynamicMetadata.setStoredGlobally(true);
        props.put(DYNAMIC_TEMPLATE, dynamicMetadata);
        when(domibusPropertyExtService.getProperty(DYNAMIC_PROPERTY)).thenReturn(propValue);

        String result = domibusPropertyExtServiceDelegateAbstract.getKnownPropertyValue(DYNAMIC_PROPERTY);

        assertEquals(propValue, result);
    }

    public class DomibusPropertyExtServiceDelegateAbstractTestingImpl extends DomibusPropertyExtServiceDelegateAbstract {

        private Map<String, DomibusPropertyMetadataDTO> knownProperties = Map.of();
        private String localPropertyValue;
        private Integer localIntegerPropertyValue;
        private Boolean localBooleanPropertyValue;
        private String localDomainPropertyValue;
        private String lastLocalPropertyName;
        private String lastLocalPropertyValue;

        void setKnownProperties(Map<String, DomibusPropertyMetadataDTO> knownProperties) {
            this.knownProperties = knownProperties;
        }

        void resetLocalState() {
            this.localPropertyValue = null;
            this.localIntegerPropertyValue = null;
            this.localBooleanPropertyValue = null;
            this.localDomainPropertyValue = null;
            this.lastLocalPropertyName = null;
            this.lastLocalPropertyValue = null;
        }


        @Override
        public Map<String, DomibusPropertyMetadataDTO> getKnownProperties() {
            return knownProperties;
        }

        @Override
        protected String onGetLocalPropertyValue(String propertyName) {
            return localPropertyValue != null ? localPropertyValue : super.onGetLocalPropertyValue(propertyName);
        }

        @Override
        protected Integer onGetLocalIntegerPropertyValue(String propertyName, DomibusPropertyMetadataDTO propMeta) {
            return localIntegerPropertyValue != null ? localIntegerPropertyValue : super.onGetLocalIntegerPropertyValue(propertyName, propMeta);
        }

        @Override
        protected Boolean onGetLocalBooleanPropertyValue(String propertyName, DomibusPropertyMetadataDTO propMeta) {
            return localBooleanPropertyValue != null ? localBooleanPropertyValue : super.onGetLocalBooleanPropertyValue(propertyName, propMeta);
        }

        @Override
        protected String onGetLocalPropertyValue(String domainCode, String propertyName) {
            return localDomainPropertyValue != null ? localDomainPropertyValue : super.onGetLocalPropertyValue(domainCode, propertyName);
        }

        @Override
        protected void onSetLocalPropertyValue(String propertyName, String propertyValue) {
            this.lastLocalPropertyName = propertyName;
            this.lastLocalPropertyValue = propertyValue;
        }

        @Override
        protected String getPropertiesFileName() {
            return "";
        }
    }
}

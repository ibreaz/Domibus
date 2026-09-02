package eu.domibus.core.property;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.*;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.core.rest.validators.DomibusPropertyValueValidator;
import eu.domibus.core.rest.validators.FieldBlacklistValidator;
import eu.domibus.ext.services.ComposablePropertyMetadataResolver;
import org.apache.commons.collections.map.HashedMap;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;
import static eu.domibus.core.property.DomibusPropertyResourceHelperImpl.ACCEPTED_CHARACTERS_IN_PROPERTY_NAMES;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class DomibusPropertyResourceHelperImplTest {

    @InjectMocks
    DomibusPropertyResourceHelperImpl configurationPropertyResourceHelper;

    @Mock
    protected DomainContextProvider domainContextProvider;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    private AuthUtils authUtils;

    @Mock
    protected DomibusTaskExecutor domainTaskExecutor;

    @Captor
    ArgumentCaptor argCaptor;

    @Mock
    GlobalPropertyMetadataManager globalPropertyMetadataManager;

    @Mock
    DomibusPropertyValueValidator domibusPropertyValueValidator;

    @Mock
    private FieldBlacklistValidator propertyNameBlacklistValidator;

    @Mock
    private ComposablePropertyMetadataResolver composablePropertyMetadataResolver;

    @Mock
    DomibusPropertyWriteValidator domibusPropertyWriteValidator;

    Map<String, DomibusPropertyMetadata> props1, props2, allProps;
    List<DomibusPropertyMetadata> propertiesMetadataList;

    @BeforeEach
    public void setUp() {
        ComposablePropertyMetadataResolver realComposablePropertyMetadataResolver = new ComposablePropertyMetadataResolver();
        lenient().when(composablePropertyMetadataResolver.containsComposableSegmentPlaceholder(anyString()))
            .thenAnswer(invocation -> realComposablePropertyMetadataResolver.containsComposableSegmentPlaceholder(invocation.getArgument(0)));

        props1 = Arrays.stream(new DomibusPropertyMetadata[]{
                new DomibusPropertyMetadata(DOMIBUS_UI_TITLE_NAME, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_SEND_MESSAGE_MESSAGE_ID_PATTERN, DomibusPropertyMetadata.Usage.DOMAIN, false),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_PASSWORD_POLICY_PATTERN, DomibusPropertyMetadata.Usage.DOMAIN, true),
        }).collect(Collectors.toMap(x -> x.getName(), x -> x));

        props2 = Arrays.stream(new DomibusPropertyMetadata[]{
                new DomibusPropertyMetadata(DOMIBUS_UI_SUPPORT_TEAM_NAME, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PLUGIN_PASSWORD_POLICY_VALIDATION_MESSAGE, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_EXPIRATION, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DEFAULT_PASSWORD_EXPIRATION, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(DOMIBUS_PASSWORD_POLICY_PLUGIN_DONT_REUSE_LAST, DomibusPropertyMetadata.Usage.DOMAIN, true),
        }).collect(Collectors.toMap(x -> x.getName(), x -> x));

        allProps = new HashedMap();
        allProps.putAll(props1);
        allProps.putAll(props2);

        propertiesMetadataList = props1.values().stream().collect(Collectors.toList());
    }

    @Test
    public void getAllWritableProperties() {
        String name = "domibus.ui";
        String testValue = "My Domibus value";
        Boolean showDomain = true;

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(name);
        filter.setShowDomain(showDomain);
        filter.setWritable(true);

        List<DomibusProperty> properties = propertiesMetadataList.stream().map(el -> {
            DomibusProperty res = new DomibusProperty();
            res.setMetadata(el);
            res.setValue(testValue);
            return res;
        }).collect(Collectors.toList());

        when(globalPropertyMetadataManager.getAllProperties()).thenReturn(allProps);

        DomibusPropertyResourceHelperImpl spyHelper = spy(configurationPropertyResourceHelper);
        doReturn(propertiesMetadataList).when(spyHelper).filterProperties(allProps, filter);
        doReturn(properties).when(spyHelper).getPropertyValues(propertiesMetadataList);

        filter.setType(testValue);
        List<DomibusProperty> actual = spyHelper.getAllProperties(filter);

        Assertions.assertEquals(3, actual.size());
        Assertions.assertEquals(true, actual.stream().anyMatch(el -> el.getMetadata().getName().equals(DOMIBUS_UI_TITLE_NAME)));
        Assertions.assertEquals(testValue, actual.stream().filter(el -> el.getMetadata().getName().equals(DOMIBUS_UI_TITLE_NAME)).findFirst().get().getValue());
    }

    @Test
    public void setPropertyValue() {
        String name = DOMIBUS_UI_TITLE_NAME;
        boolean isDomain = true;
        String value = "propValue";
        when(domibusPropertyWriteValidator.validatePropertyWrite(name, value))
                .thenReturn(new DomibusPropertyMetadata(name, DomibusPropertyMetadata.Usage.DOMAIN, true));

        DomibusPropertyResourceHelperImpl spyHelper = spy(configurationPropertyResourceHelper);

        spyHelper.setPropertyValue(name, isDomain, value);
        verify(domibusPropertyProvider).setProperty(name, value);
        verify(spyHelper).validatePropertyWrite(name, value);
    }

    @Test
    void setPropertyValueError() {
        String name = DOMIBUS_UI_TITLE_NAME;
        boolean isDomain = false;
        String value = "propValue";
        when(authUtils.isSuperAdmin()).thenReturn(false);
        when(domibusPropertyWriteValidator.validatePropertyWrite(name, value))
                .thenReturn(new DomibusPropertyMetadata(name, DomibusPropertyMetadata.Usage.DOMAIN, true));

        DomibusPropertyResourceHelperImpl spyHelper = spy(configurationPropertyResourceHelper);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> spyHelper.setPropertyValue(name, isDomain, value));
        verify(domibusPropertyProvider, never()).setProperty(name, value);
        verify(spyHelper).validatePropertyWrite(name, value);
    }

    @Test
    public void setPropertyValueGlobal() throws Exception {
        String name = "some.global.property";
        boolean isDomain = false;
        String value = "propValue";
        when(authUtils.isSuperAdmin()).thenReturn(true);
        when(domibusPropertyWriteValidator.validatePropertyWrite(name, value))
                .thenReturn(new DomibusPropertyMetadata(name, DomibusPropertyMetadata.Usage.DOMAIN, true));

        DomibusPropertyResourceHelperImpl spyHelper = spy(configurationPropertyResourceHelper);

        spyHelper.setPropertyValue(name, isDomain, value);
        mockExecutorSubmitVoid();
        verify(domibusPropertyProvider).setProperty(name, value);
        verify(spyHelper).validatePropertyWrite(name, value);
    }

    @Test
    public void getPropertyValues() {

        when(domibusPropertyProvider.getProperty(propertiesMetadataList.get(0).getName())).thenReturn("val1");

        List<DomibusProperty> actual = configurationPropertyResourceHelper.getPropertyValues(propertiesMetadataList);

        Assertions.assertEquals(3, actual.size());
        Assertions.assertEquals("val1", actual.get(0).getValue());
        verify(domibusPropertyProvider).getProperty(propertiesMetadataList.get(0).getName());
        verify(domibusPropertyProvider).getProperty(propertiesMetadataList.get(1).getName());
        verify(domibusPropertyProvider).getProperty(propertiesMetadataList.get(2).getName());
    }

    @Test
    public void getNestedProperties(@Mock DomibusPropertyMetadata propMeta,
            @Mock DomibusProperty prop1,
            @Mock DomibusProperty prop2,
            @Mock DomibusProperty parentProp) {

        List<String> nestedProps = Arrays.asList("prop1", "prop2");

        String propName = "domibus.property.name";
        when(propMeta.getName()).thenReturn(propName);

        when(domibusPropertyProvider.getNestedProperties(propName)).thenReturn(nestedProps);

        DomibusPropertyResourceHelperImpl spyHelper = spy(configurationPropertyResourceHelper);
        doReturn(parentProp).when(spyHelper).getProperty(propName);
        doReturn(prop1).when(spyHelper).getProperty(propName + ".prop1");
        doReturn(prop2).when(spyHelper).getProperty(propName + ".prop2");

        List<DomibusProperty> actual = spyHelper.getNestedProperties(propMeta);

        Assertions.assertEquals(3, actual.size());
        Assertions.assertEquals(parentProp, actual.get(0));
        Assertions.assertEquals(prop1, actual.get(1));
        Assertions.assertEquals(prop2, actual.get(2));
    }

    @Test
    public void filterProperties() {
        String name = "domibus.ui";
        Boolean showDomain = true;

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(name);
        filter.setShowDomain(showDomain);
        filter.setWritable(true);
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);

        List<DomibusPropertyMetadata> actual = configurationPropertyResourceHelper.filterProperties(props1, filter);

        Assertions.assertEquals(1, actual.size());
        Assertions.assertTrue(actual.stream().anyMatch(el -> el.getName().equals(DOMIBUS_UI_TITLE_NAME)));
    }

    @Test
    public void filterPropertiesSingleTenancy() {
        String name = "domibus.ui";
        Boolean showDomain = false;

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(name);
        filter.setShowDomain(showDomain);
        filter.setWritable(true);
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(false);

        List<DomibusPropertyMetadata> actual = configurationPropertyResourceHelper.filterProperties(props1, filter);

        Assertions.assertEquals(1, actual.size());
        Assertions.assertTrue(actual.stream().anyMatch(el -> el.getName().equals(DOMIBUS_UI_TITLE_NAME)));
    }

    @Test
    public void filterProperties_excludesUnresolvedComposableTemplates() {
        String templateName = "wsplugin.push.rules.[ruleName]";
        String concreteName = "wsplugin.push.rules.received_success";

        Map<String, DomibusPropertyMetadata> props = Arrays.stream(new DomibusPropertyMetadata[]{
                new DomibusPropertyMetadata(templateName, DomibusPropertyMetadata.Usage.DOMAIN, true),
                new DomibusPropertyMetadata(concreteName, DomibusPropertyMetadata.Usage.DOMAIN, true)
        }).collect(Collectors.toMap(DomibusPropertyMetadata::getName, x -> x));

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setShowDomain(true);
        filter.setWritable(true);
        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);

        List<DomibusPropertyMetadata> actual = configurationPropertyResourceHelper.filterProperties(props, filter);

        Assertions.assertEquals(1, actual.size());
        Assertions.assertEquals(concreteName, actual.get(0).getName());
    }

    @Test
    public void getValueAndCreateProperty(@Mock DomibusPropertyMetadata propMeta) {
        String propertyValue = "prop value";
        when(domibusPropertyProvider.getProperty(propMeta.getName())).thenReturn(propertyValue);

        DomibusProperty actual = configurationPropertyResourceHelper.getValueAndCreateProperty(propMeta);

        Assertions.assertNotNull(actual);
        Assertions.assertEquals(propertyValue, actual.getValue());
    }

    @Test
    public void getPropertyMetadata(@Mock DomibusPropertyMetadata propMeta) {
        String propertyName = "propName";
        when(globalPropertyMetadataManager.hasKnownProperty(propertyName)).thenReturn(true);
        when(globalPropertyMetadataManager.getPropertyMetadata(propertyName)).thenReturn(propMeta);

        DomibusPropertyMetadata result = configurationPropertyResourceHelper.getPropertyMetadata(propertyName);
        Assertions.assertEquals(propMeta, result);
        verify(globalPropertyMetadataManager).getPropertyMetadata(propertyName);
    }

    @Test
    public void getPropertyMetadataComposable(@Mock DomibusPropertyMetadata propMeta) {
        String propertyName = "propName";
        when(globalPropertyMetadataManager.hasKnownProperty(propertyName)).thenReturn(false);

        DomibusPropertyMetadata result = configurationPropertyResourceHelper.getPropertyMetadata(propertyName);
        Assertions.assertNull(result);
        verify(globalPropertyMetadataManager, never()).getPropertyMetadata(propertyName);
        verify(globalPropertyMetadataManager, never()).getComposableProperty(propertyName);
    }

    @Test
    public void getPropertyMetadataNull(@Mock DomibusProperty prop, @Mock DomibusPropertyMetadata propMeta) {
        String propertyName = "propName";
        when(globalPropertyMetadataManager.hasKnownProperty(propertyName)).thenReturn(false);
        when(globalPropertyMetadataManager.getComposableProperty(propertyName)).thenReturn(null);

        DomibusPropertyMetadata result = configurationPropertyResourceHelper.getPropertyMetadata(propertyName);
        Assertions.assertEquals(null, result);
        verify(globalPropertyMetadataManager, never()).getPropertyMetadata(propertyName);
    }

    @Test
    public void validatePropertyName(@Mock DomibusProperty prop, @Mock DomibusPropertyMetadata propMeta) {
        String propertyName = "propName";
        when(propMeta.isComposable()).thenReturn(true);

        configurationPropertyResourceHelper.validatePropertyName(propMeta, propertyName);
        verify(propertyNameBlacklistValidator).validate(propertyName, ACCEPTED_CHARACTERS_IN_PROPERTY_NAMES);
    }

    @Test
    public void validatePropertyNameSkip(@Mock DomibusProperty prop, @Mock DomibusPropertyMetadata propMeta) {
        String propertyName = "propName";
        when(propMeta.isComposable()).thenReturn(false);

        configurationPropertyResourceHelper.validatePropertyName(propMeta, propertyName);
        verify(propertyNameBlacklistValidator, never()).validate(propertyName, ACCEPTED_CHARACTERS_IN_PROPERTY_NAMES);
    }

    @Test
    public void validatePropertyValue(@Mock DomibusProperty prop, @Mock DomibusPropertyMetadata propMeta) {
        String propertyName = "propName";
        String propertyValue = "prop value";
        DomibusPropertyResourceHelperImpl spyHelper = spy(configurationPropertyResourceHelper);
        doReturn(prop).when(spyHelper).createProperty(propMeta, propertyValue, propertyValue);

        spyHelper.validatePropertyValue(propertyValue, propMeta);
        verify(domibusPropertyValueValidator).validate(prop);
    }

    @Test
    void validatePropertyLengthNotOK() {
        String propertyName = "propName";
        String propertyValue = "value too long";
        int maxLength = 10;
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROPERTY_LENGTH_MAX)).thenReturn(maxLength);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.validatePropertyLength(propertyName, propertyValue));
    }

    @Test
    public void validatePropertyLengthOK() {
        String propertyName = "propName";
        String propertyValue = "short val";
        int maxLength = 10;
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROPERTY_LENGTH_MAX)).thenReturn(maxLength);

        configurationPropertyResourceHelper.validatePropertyLength(propertyName, propertyValue);
    }

    @Test
    public void validatePropertyLengthItself() {
        String propertyName = DOMIBUS_PROPERTY_LENGTH_MAX;
        String propertyValue = "prop value 1";

        configurationPropertyResourceHelper.validatePropertyLength(propertyName, propertyValue);
    }

    @Test
    public void validatePropertyLengthNegativeLength() {
        String propertyName = "propName";
        String propertyValue = "prop value 1";
        when(domibusPropertyProvider.getIntegerProperty(DOMIBUS_PROPERTY_LENGTH_MAX)).thenReturn(0);

        configurationPropertyResourceHelper.validatePropertyLength(propertyName, propertyValue);
    }

    @Test
    public void validateProperty(@Mock DomibusProperty prop, @Mock DomibusPropertyMetadata propMeta) {
        String propertyName = "propName";
        String propertyValue = "prop value";
        // the metadata/length/value/range checks now live in DomibusPropertyWriteValidator;
        // the helper delegates to it and keeps only the global and property-name checks
        when(domibusPropertyWriteValidator.validatePropertyWrite(propertyName, propertyValue)).thenReturn(propMeta);

        DomibusPropertyResourceHelperImpl spyHelper = spy(configurationPropertyResourceHelper);

        spyHelper.validatePropertyWrite(propertyName, propertyValue);

        verify(domibusPropertyWriteValidator).validatePropertyWrite(propertyName, propertyValue);
        verify(spyHelper).validatePropertyName(propMeta, propertyName);
    }

    @Test
    void validatePropertyMetadataNotWritable(@Mock DomibusPropertyMetadata prop) {
        String propertyName = "propName";
        when(prop.isWritable()).thenReturn(false);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.validatePropertyMetadata(propertyName, prop));
    }

    @Test
    void validatePropertyMetadataComposable(@Mock DomibusPropertyMetadata prop) {
        String propertyName = "propName";
        when(prop.isWritable()).thenReturn(true);
        when(prop.getName()).thenReturn(propertyName);
        when(prop.isComposable()).thenReturn(true);

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.validatePropertyMetadata(propertyName, prop));
    }

    @Test
    void validatePropertyMetadataNotExistent() {
        String propertyName = "propName";

        Assertions.assertThrows(DomibusPropertyException.class,
                () -> configurationPropertyResourceHelper.validatePropertyMetadata(propertyName, null));
    }

    @Test
    void getPropertyUnknown() {
        String propName = "some.unknown.property";
        when(globalPropertyMetadataManager.hasKnownProperty(propName)).thenReturn(false);

        Assertions.assertThrows(DomibusPropertyException.class, () -> configurationPropertyResourceHelper.getProperty(propName));
    }

    @Test
    public void initSortMap() {
        configurationPropertyResourceHelper.initSortMap();

        Assertions.assertEquals(configurationPropertyResourceHelper.sortingComparatorsMap.size(), 8);
        Assertions.assertTrue(configurationPropertyResourceHelper.sortingComparatorsMap.containsKey(new DomibusPropertyResourceHelperImpl.SortMapKey("name", true)));
        Assertions.assertTrue(configurationPropertyResourceHelper.sortingComparatorsMap.containsKey(new DomibusPropertyResourceHelperImpl.SortMapKey("type", true)));
        Assertions.assertTrue(configurationPropertyResourceHelper.sortingComparatorsMap.containsKey(new DomibusPropertyResourceHelperImpl.SortMapKey("module", true)));
        Assertions.assertTrue(configurationPropertyResourceHelper.sortingComparatorsMap.containsKey(new DomibusPropertyResourceHelperImpl.SortMapKey("usageText", true)));
    }

    private <T> T mockExecutorSubmit() throws Exception {
        Mockito.verify(domainTaskExecutor).submit((Callable) argCaptor.capture());
        Callable<T> callable = (Callable<T>) argCaptor.getValue();
        return callable.call();
    }

    private void mockExecutorSubmitVoid() {
        Mockito.verify(domainTaskExecutor).submit((Runnable) argCaptor.capture());
        Runnable runnable = (Runnable) argCaptor.getValue();
        runnable.run();
    }


    @Test
    public void validatePositiveDecimalMaxValue(@Mock DomibusPropertyMetadata propMeta) {
        String propValue = "2147483647.99";
        try {
            configurationPropertyResourceHelper.validatePositiveDecimalMaxValue(propValue, propMeta);
        } catch (DomibusPropertyException ex) {
            Assertions.assertEquals(ex.getMessage(), "Invalid property value. The value [2147483647.99] is greater than the maximum decimal value allowed");
        }
    }

    @Test
    public void validatePositiveIntegerMaxValue(@Mock DomibusPropertyMetadata propMeta) {
        String propValue = "2147483649";
        try {
            configurationPropertyResourceHelper.validatePositiveIntegerMaxValue(propValue, propMeta);
        } catch (DomibusPropertyException ex) {
            Assertions.assertEquals(ex.getMessage(), "Invalid property value. The value [2147483649] is greater than the maximum integer value allowed");
        }
    }

    @Test
    public void validateNumericPropertyValueRange(@Mock DomibusPropertyMetadata propMeta) {
        String propValue = "-9223372036854775809";

        try {
            configurationPropertyResourceHelper.validateNumericPropertyValueRange(propValue, propMeta);
        } catch (DomibusPropertyException ex) {
            Assertions.assertEquals(ex.getMessage(), "Invalid property value. The value [-9223372036854775809] is not in the long value range");
        }
    }
}

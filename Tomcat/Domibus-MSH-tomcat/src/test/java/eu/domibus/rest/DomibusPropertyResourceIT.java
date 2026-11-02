package eu.domibus.rest;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusProperty;
import eu.domibus.api.property.DomibusPropertyException;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyResourceHelper;
import eu.domibus.web.rest.DomibusPropertyResource;
import eu.domibus.web.rest.ro.ChildPropertiesCreateRO;
import eu.domibus.web.rest.ro.ChildPropertyMetadataRO;
import eu.domibus.web.rest.ro.DomibusPropertyRO;
import eu.domibus.web.rest.ro.ErrorRO;
import eu.domibus.web.rest.ro.PropertyFilterRequestRO;
import eu.domibus.web.rest.ro.PropertyResponseRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.test.context.support.WithMockUser;

import java.util.List;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.*;


public class DomibusPropertyResourceIT extends AbstractTomcatTestIT {

    private static final Domain RED_DOMAIN = new Domain("red", "Red");

    @Autowired
    DomibusPropertyResourceHelper domibusPropertyResourceHelper;

    @Autowired
    DomibusPropertyResource domibusPropertyResource;

    @Autowired
    DomainContextProvider domainContextProvider;

    @Test
    public void testFind() {
        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName("title");
        filter.setShowDomain(true);
        filter.setWritable(true);

        List<DomibusProperty> list = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertTrue(list.size() > 0);

        filter.setName("domibus.ui.title.name");
        List<DomibusProperty> list2 = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertEquals(1, list2.size());
    }

    @Test
    public void testSet() {

        String name = DOMIBUS_UI_TITLE_NAME;

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(name);
        filter.setShowDomain(true);
        filter.setWritable(true);

        List<DomibusProperty> list = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertEquals(1, list.size());

        String originalValue = list.get(0).getValue();
        String newValue = originalValue + "MODIFIED";

        domibusPropertyResourceHelper.setPropertyValue(name, true, newValue);

        list = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertEquals(1, list.size());

        String actualValue = list.get(0).getValue();
        Assertions.assertEquals(newValue, actualValue);
    }

    @Test
    public void testSetCronExpression() {

        String name = DOMIBUS_RETENTION_WORKER_CRON_EXPRESSION;
        String newValue = "0 0/5 * * * ?"; // every 5 minutes

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(name);
        filter.setShowDomain(true);
        filter.setWritable(true);

        domibusPropertyResourceHelper.setPropertyValue(name, true, newValue);

        List<DomibusProperty> list = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertEquals(1, list.size());

        String actualValue = list.get(0).getValue();
        Assertions.assertEquals(newValue, actualValue);
    }

    @Test
    public void testSetConcurrency() {
        String name = DOMIBUS_PULL_QUEUE_CONCURENCY;

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(name);
        filter.setShowDomain(true);
        filter.setWritable(true);

        String newValue = "1-1";

        domibusPropertyResourceHelper.setPropertyValue(name, true, newValue);

        List<DomibusProperty> list = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertEquals(1, list.size());
        String actualValue = list.get(0).getValue();
        Assertions.assertEquals(newValue, actualValue);

        //wrong value
        list = domibusPropertyResourceHelper.getAllProperties(filter);
        String oldValue = list.get(0).getValue();
        String wrongValue = "1-1-";

        try {
            domibusPropertyResourceHelper.setPropertyValue(name, true, wrongValue);
        } catch (DomibusPropertyException ex) {
            list = domibusPropertyResourceHelper.getAllProperties(filter);
            Assertions.assertEquals(1, list.size());
            actualValue = list.get(0).getValue();
            Assertions.assertEquals(oldValue, actualValue);
        }
    }

    @Test
    public void testSetNumeric() {
        String name = DOMIBUS_ALERT_CERT_EXPIRED_DURATION_DAYS;

        DomibusPropertiesFilter filter = new DomibusPropertiesFilter();
        filter.setName(name);
        filter.setShowDomain(true);
        filter.setWritable(true);

        //correct value
        String newValue = "-15";

        domibusPropertyResourceHelper.setPropertyValue(name, true, newValue);

        List<DomibusProperty> list = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertEquals(1, list.size());
        String actualValue = list.get(0).getValue();
        Assertions.assertEquals(newValue, actualValue);

        //correct value
        newValue = "-0.23";

        domibusPropertyResourceHelper.setPropertyValue(name, true, newValue);

        list = domibusPropertyResourceHelper.getAllProperties(filter);
        Assertions.assertEquals(1, list.size());
        actualValue = list.get(0).getValue();
        Assertions.assertEquals(newValue, actualValue);
        
        //wrong value
        list = domibusPropertyResourceHelper.getAllProperties(filter);
        String oldValue = list.get(0).getValue();
        String wrongValue = "11q";

        try {
            domibusPropertyResourceHelper.setPropertyValue(name, true, wrongValue);
        } catch (DomibusPropertyException ex) {
            list = domibusPropertyResourceHelper.getAllProperties(filter);
            Assertions.assertEquals(1, list.size());
            actualValue = list.get(0).getValue();
            Assertions.assertEquals(oldValue, actualValue);
        }
    }

    @Test
    public void testGetProperty() {
        DomibusProperty prop = domibusPropertyResourceHelper.getProperty(DOMIBUS_UI_TITLE_NAME);
        Assertions.assertNotNull(prop);
        Assertions.assertEquals(DOMIBUS_UI_TITLE_NAME, prop.getMetadata().getName());
    }

    @Test
    @WithMockUser(username = "admin", roles = {"AP_ADMIN"})
    public void createAndDeleteChildProperties_restResource_isolatedPerDomain() {
        Domain defaultDomain = domainContextProvider.getCurrentDomainSafely();
        String profileSuffix = "rest-admin1";
        String enabledPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ENABLED;
        String orderPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_ORDER;
        String expressionPropertyName = DOMIBUS_SECURITY_PROFILE + "." + profileSuffix + "." + DOMIBUS_SECURITY_PROFILE_EXPRESSION;

        List<ChildPropertyMetadataRO> childrenMetadata = domibusPropertyResource.getChildrenPropertyMetadata(DOMIBUS_SECURITY_PROFILE);
        Assertions.assertFalse(childrenMetadata.isEmpty());

        ChildPropertiesCreateRO createRequest = new ChildPropertiesCreateRO();
        createRequest.setSuffix(profileSuffix);
        ChildPropertiesCreateRO.PropertyValueRO enabledProp = new ChildPropertiesCreateRO.PropertyValueRO();
        enabledProp.setName(DOMIBUS_SECURITY_PROFILE_ENABLED);
        enabledProp.setValue(Boolean.TRUE.toString());
        ChildPropertiesCreateRO.PropertyValueRO orderProp = new ChildPropertiesCreateRO.PropertyValueRO();
        orderProp.setName(DOMIBUS_SECURITY_PROFILE_ORDER);
        orderProp.setValue("19");
        createRequest.setProperties(List.of(enabledProp, orderProp));

        PropertyFilterRequestRO filterRequest = new PropertyFilterRequestRO();
        filterRequest.setName(DOMIBUS_SECURITY_PROFILE + "." + profileSuffix);
        filterRequest.setShowDomain(true);
        filterRequest.setPage(0);
        filterRequest.setPageSize(100);

        try {
            List<DomibusPropertyRO> created = domibusPropertyResource.createChildProperties(DOMIBUS_SECURITY_PROFILE, true, createRequest);
            Assertions.assertEquals(2, created.size());

            PropertyResponseRO defaultResponse = domibusPropertyResource.getProperties(filterRequest);
            Assertions.assertEquals(childrenMetadata.size(), defaultResponse.getCount());
            List<String> defaultNames = defaultResponse.getItems().stream()
                    .map(DomibusPropertyRO::getName)
                    .toList();
            Assertions.assertTrue(defaultNames.containsAll(List.of(enabledPropertyName, orderPropertyName, expressionPropertyName)));

            ResponseEntity<String> defaultCsv = domibusPropertyResource.getCsv(filterRequest);
            Assertions.assertNotNull(defaultCsv.getBody());
            Assertions.assertTrue(defaultCsv.getBody().contains(enabledPropertyName));

            DomibusPropertyRO unpopulatedExpression = domibusPropertyResource.getProperty(expressionPropertyName);
            Assertions.assertNull(unpopulatedExpression.getValue());

            domainContextProvider.setCurrentDomain(RED_DOMAIN);
            PropertyResponseRO redResponse = domibusPropertyResource.getProperties(filterRequest);
            Assertions.assertEquals(0, redResponse.getCount());
            Assertions.assertTrue(redResponse.getItems().isEmpty());

            ResponseEntity<String> redCsv = domibusPropertyResource.getCsv(filterRequest);
            Assertions.assertNotNull(redCsv.getBody());
            Assertions.assertFalse(redCsv.getBody().contains(enabledPropertyName));

            DomibusPropertyException getEx = Assertions.assertThrows(DomibusPropertyException.class,
                    () -> domibusPropertyResource.getProperty(enabledPropertyName));
            ResponseEntity<ErrorRO> getErrorResponse = domibusPropertyResource.handleDomibusPropertyException(getEx);
            Assertions.assertEquals(HttpStatus.BAD_REQUEST, getErrorResponse.getStatusCode());

            DomibusPropertyException setEx = Assertions.assertThrows(DomibusPropertyException.class,
                    () -> domibusPropertyResource.setProperty(enabledPropertyName, true, Boolean.FALSE.toString()));
            ResponseEntity<ErrorRO> setErrorResponse = domibusPropertyResource.handleDomibusPropertyException(setEx);
            Assertions.assertEquals(HttpStatus.BAD_REQUEST, setErrorResponse.getStatusCode());

            domainContextProvider.setCurrentDomain(defaultDomain);
            domibusPropertyResource.setProperty(expressionPropertyName, true, "default-expr");
            Assertions.assertEquals("default-expr", domibusPropertyResource.getProperty(expressionPropertyName).getValue());

            domibusPropertyResource.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);
            Assertions.assertEquals(0, domibusPropertyResource.getProperties(filterRequest).getCount());
            Assertions.assertThrows(DomibusPropertyException.class,
                    () -> domibusPropertyResource.getProperty(enabledPropertyName));
        } finally {
            domainContextProvider.setCurrentDomain(defaultDomain);
            domibusPropertyResource.deleteChildProperties(DOMIBUS_SECURITY_PROFILE, profileSuffix, true);
        }
    }
}

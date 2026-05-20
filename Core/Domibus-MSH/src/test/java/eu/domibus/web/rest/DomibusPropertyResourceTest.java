package eu.domibus.web.rest;

import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.property.DomibusProperty;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.core.property.DomibusPropertiesFilter;
import eu.domibus.core.property.DomibusPropertyMetadataMapper;
import eu.domibus.core.property.DomibusPropertyResourceHelper;
import eu.domibus.core.util.SecurityUtilImpl;
import eu.domibus.web.rest.error.ErrorHandlerService;
import eu.domibus.web.rest.ro.DomibusPropertyRO;
import eu.domibus.web.rest.ro.PropertyFilterRequestRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.ArrayList;
import java.util.List;

import static org.mockito.Mockito.when;

/**
 * @author Ion Perpegel
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
@Disabled("EDELIVERY-16641")
public class DomibusPropertyResourceTest {

    @InjectMocks
    DomibusPropertyResource domibusPropertyResource;

    @Mock
    private DomibusPropertyResourceHelper domibusPropertyResourceHelper;

    @Mock
    private ErrorHandlerService errorHandlerService;

    @Mock
    private DomainContextProvider domainContextProvider;

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    CsvServiceImpl csvService;

    @Mock
    SecurityUtilImpl securityUtil;

    @Mock
    DomibusPropertyMetadataMapper domibusPropertyMetadataMapper;

    @Test
    public void getProperty(@Mock DomibusProperty prop, @Mock DomibusPropertyRO convertedProp) {

        when(domibusPropertyResourceHelper.getProperty("propertyName")).thenReturn(prop);

        DomibusPropertyRO res = domibusPropertyResource.getProperty("propertyName");

        Assertions.assertEquals(convertedProp, res);
    }

    @Test
    public void getCsv(@Mock DomibusProperty prop, @Mock DomibusPropertyRO convertedProp,
            @Mock DomibusPropertiesFilter filter,
            @Mock PropertyFilterRequestRO request) {

        List<DomibusPropertyRO> convertedItems = new ArrayList<>();
        convertedItems.add(convertedProp);
        List<DomibusProperty> items = new ArrayList<>();
        items.add(prop);
        when(domibusPropertyResourceHelper.getAllProperties(filter)).thenReturn(items);

        ResponseEntity<String> res = domibusPropertyResource.getCsv(request);

        Assertions.assertEquals(HttpStatus.OK, res.getStatusCode());
    }
}

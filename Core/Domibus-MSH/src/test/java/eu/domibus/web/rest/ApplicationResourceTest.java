package eu.domibus.web.rest;

import eu.domibus.api.cache.DomibusLocalCacheService;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.multitenancy.DomibusTaskExecutor;
import eu.domibus.api.property.DomibusPropertyProvider;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.property.DomibusVersionService;
import eu.domibus.web.rest.ro.DomibusInfoRO;
import eu.domibus.web.rest.ro.SupportTeamInfoRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.when;

/**
 * @author Tiago Miguel, Catalin Enache
 * @since 3.3
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApplicationResourceTest {

    private static final String DOMIBUS_VERSION = "Domibus Unit Tests";
    private static final String DOMIBUS_CUSTOMIZED_NAME = "Domibus Customized Name";

    @InjectMocks
    ApplicationResource applicationResource;

    @Mock
    DomibusVersionService domibusVersionService;

    @Mock
    DomibusPropertyProvider domibusPropertyProvider;

    @Mock
    DomainService domainService;

    @Mock
    DomibusCoreMapper coreMapper;

    @Mock
    DomainContextProvider domainContextProvider;

    @Mock
    AuthUtils authUtils;

    @Mock
    DomibusTaskExecutor domainTaskExecutor;

    @Mock
    DomibusLocalCacheService domibusLocalCacheService;

    @Test
    public void testGetDomibusInfo() {

        when(domibusVersionService.getDisplayVersion()).thenReturn(DOMIBUS_VERSION);

        // When
        DomibusInfoRO domibusInfo = applicationResource.getDomibusInfo();

        // Then
        Assertions.assertNotNull(domibusInfo);
        Assertions.assertEquals(DOMIBUS_VERSION, domibusInfo.getVersion());
    }

    public void testDomibusName(String name) {

        when(domibusPropertyProvider.getProperty(DomainService.DEFAULT_DOMAIN, ApplicationResource.DOMIBUS_CUSTOM_NAME)).thenReturn(name);

        // When
        final String domibusName = applicationResource.getDomibusName();

        // Then
        Assertions.assertEquals(name, domibusName);
    }

    @Test
    public void testGetDomibusCustomName() {
        testDomibusName(DOMIBUS_CUSTOMIZED_NAME);
    }

    @Test
    public void testGetDomibusDefaultName() {
        testDomibusName("Domibus");
    }

    @Test
    public void testGetMultiTenancy() {

        when(domibusPropertyProvider.isMultiTenantAware()).thenReturn(true);

        // When
        final Boolean isMultiTenancy = applicationResource.getMultiTenancy();

        // Then
        Assertions.assertEquals(true, isMultiTenancy);
    }

    @Test
    public void testGetSupportTeamInfo() {
        final String supportTeamName = "The Avengers";
        final String supportTeamEmail = "ironman@avengers.com";
        when(domibusPropertyProvider.getProperty(ApplicationResource.SUPPORT_TEAM_NAME_KEY)).thenReturn(supportTeamName);
        when(domibusPropertyProvider.getProperty(ApplicationResource.SUPPORT_TEAM_EMAIL_KEY)).thenReturn(supportTeamEmail);

        //tested method
        SupportTeamInfoRO supportTeamInfoRO = applicationResource.getSupportTeamInfo();

        Assertions.assertNotNull(supportTeamInfoRO);
        Assertions.assertEquals(supportTeamName, supportTeamInfoRO.getName());
        Assertions.assertEquals(supportTeamEmail, supportTeamInfoRO.getEmail());
    }
}

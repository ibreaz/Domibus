package eu.domibus.web.rest;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.api.property.DomibusConfigurationService;
import eu.domibus.api.security.AuthUtils;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.core.multitenancy.DynamicDomainManagementService;
import eu.domibus.core.multitenancy.dao.DomainDao;
import eu.domibus.web.rest.ro.DomainRO;
import eu.domibus.web.security.DomibusUserDetailsImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatcher;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;
import org.apache.commons.collections4.CollectionUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
public class UserDomainResourceTest {

    @InjectMocks
    private UserDomainResource domainsResource;

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    private DomainService domainService;

    @Mock
    private DynamicDomainManagementService dynamicDomainManagementService;

    @Mock
    private DomainDao domainDao;

    @Mock
    private AuthUtils authUtils;

    @Mock
    private DomibusConfigurationService domibusConfigurationService;

    @Test
    public void testGetDomains_ActiveFlagWhenNoUserDetails() {
        // GIVEN
        when(authUtils.getUserDetails()).thenReturn(null);

        // WHEN
        domainsResource.getDomains();

        // THEN
        verify(authUtils).getUserDetails();
        verifyNoMoreInteractions(authUtils, coreMapper, domainService, dynamicDomainManagementService, domainDao, domibusConfigurationService);
    }


    @Test
    public void testGetDomains() {
        DomibusUserDetailsImpl userDetails = mock(DomibusUserDetailsImpl.class);
        final Domain red = new Domain("red", "Red");
        final Domain yellow = new Domain("yellow", "Yellow");
        final Domain blue = new Domain("blue", "Blue");
        List<DomainRO> domainROEntries = new ArrayList<>();
        // GIVEN
        when(authUtils.getUserDetails()).thenReturn(userDetails);
        when(userDetails.getAvailableDomainCodes()).thenReturn(new HashSet<>(Arrays.asList("red", "yellow", "blue")));
        when(domainService.getDomain("red")).thenReturn(red);
        when(domainService.getDomain("yellow")).thenReturn(yellow);
        when(domainService.getDomain("blue")).thenReturn(blue);
        // Custom matcher for unordered list
        when(coreMapper.domainListToDomainROList(argThat(new ArgumentMatcher<List<Domain>>() {
            @Override
            public boolean matches(List<Domain> domains) {
                return CollectionUtils.containsAll(domains, Arrays.asList(red, yellow, blue)) && domains.size() == 3;
            }
        }))).thenReturn(domainROEntries);

        // WHEN
        final List<DomainRO> result = domainsResource.getDomains();

        // THEN
        verify(authUtils).getUserDetails();
        verify(userDetails).getAvailableDomainCodes();
        verify(domainService).getDomain("red");
        verify(domainService).getDomain("yellow");
        verify(domainService).getDomain("blue");
        verify(coreMapper).domainListToDomainROList(anyList());
        verifyNoMoreInteractions(authUtils, coreMapper, domainService, dynamicDomainManagementService, domainDao, domibusConfigurationService);
        assertEquals(domainROEntries, result);
    }
}

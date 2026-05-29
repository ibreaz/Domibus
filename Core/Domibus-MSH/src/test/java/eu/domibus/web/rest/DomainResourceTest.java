package eu.domibus.web.rest;

import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.multitenancy.DomainService;
import eu.domibus.core.converter.DomibusCoreMapper;
import eu.domibus.web.rest.ro.DomainRO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class DomainResourceTest {

    @InjectMocks
    private DomainResource domainsResource;

    @Mock
    private DomibusCoreMapper coreMapper;

    @Mock
    private DomainService domainService;

    @Test
    public void testGetDomains_IgnoringActiveFlag() {
        List<Domain> domainEntries = new ArrayList<>();
        List<DomainRO> domainROEntries = new ArrayList<>();
        final Boolean activeFlag = null;

        when(domainService.getAllValidDomains()).thenReturn(domainEntries);
        when(coreMapper.domainListToDomainROList(domainEntries)).thenReturn(domainROEntries);

        List<DomainRO> result = domainsResource.getDomains(activeFlag);

        verify(domainService).getAllValidDomains();
        verify(coreMapper).domainListToDomainROList(domainEntries);
        assertEquals(domainROEntries, result);
        verifyNoMoreInteractions(domainService, coreMapper);
    }

    @Test
    public void testGetDomains_ActiveFlagWhenNoUserDetails() {
        List<Domain> emptyDomainList = new ArrayList<>();
        when(domainService.getDomains()).thenReturn(emptyDomainList);

        domainsResource.getDomains(true);

        verify(domainService).getDomains();
        verify(coreMapper).domainListToDomainROList(emptyDomainList);
        verifyNoMoreInteractions(domainService, coreMapper);
    }

}
